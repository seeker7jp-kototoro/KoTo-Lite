package org.skepsun.kototoro.reader.mangatranslate

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.skepsun.kototoro.parsers.model.ContentPage
import org.skepsun.kototoro.reader.domain.PageLoader
import org.skepsun.kototoro.reader.ui.pager.ReaderPage
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/**
 * Owns the translated page state, the disk cache and the look-ahead. One page is translated at
 * a time per slot, two slots at most, so a long chapter never floods the endpoints.
 */
@HiltViewModel
class TranslateViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val pageLoader: PageLoader,
) : ViewModel() {

    private val engine = PageTranslationEngine(MlKitOcrEngine())
    private val cache = TranslateCache(context)
    private val jobs = ConcurrentHashMap<Long, Job>()
    private val semaphore = Semaphore(2)

    @Volatile
    private var autoPaused = false

    fun stateFor(pageId: Long): StateFlow<TranslateState> = TranslateStore.flow(pageId)

    /** Show a page that is already translated on disk without any network. */
    fun hydrate(page: ContentPage) {
        if (!TranslateSettings.isEnabled(context)) return
        if (TranslateStore.mutable(page.id).value is TranslateState.Done) return
        val overlay = TranslateSettings.isOverlayBackground(context)
        val key = cache.key(page.id, overlay)
        val hit = cache.read(key) ?: return
        TranslateStore.set(page.id, TranslateState.Done(hit.first, hit.second))
        TranslateStore.record("cache hit page=${page.id}")
    }

    fun isEnabled(): Boolean = TranslateSettings.isEnabled(context)

    fun isAuto(): Boolean = TranslateSettings.isAuto(context)

    fun request(page: ContentPage, force: Boolean = false) {
        if (!TranslateSettings.isEnabled(context)) return
        val state = TranslateStore.mutable(page.id)
        val current = state.value
        if (!force && (current is TranslateState.Loading || current is TranslateState.Done)) return
        if (jobs[page.id]?.isActive == true) return
        state.value = TranslateState.Loading
        TranslateStore.record("request page=${page.id} force=$force")
        val job = viewModelScope.launch {
            try {
                semaphore.withPermit {
                    val overlay = TranslateSettings.isOverlayBackground(context)
                    val key = cache.key(page.id, overlay)
                    if (!force) {
                        val hit = cache.read(key)
                        if (hit != null) {
                            state.value = TranslateState.Done(hit.first, hit.second)
                            TranslateStore.record("cache hit page=${page.id}")
                            return@withPermit
                        }
                    }
                    val bitmap = loadBitmap(page)
                        ?: throw IllegalStateException("page image is not available")
                    val blocks = try {
                        engine.translate(
                            bitmap,
                            TranslateSettings.SOURCE_LANGUAGE,
                            TranslateSettings.TARGET_LANGUAGE,
                        )
                    } catch (e: Throwable) {
                        bitmap.recycle()
                        throw e
                    }
                    if (blocks.isEmpty()) {
                        bitmap.recycle()
                        throw IllegalStateException("no text found on this page")
                    }
                    val rendered = TranslateRenderer.render(bitmap, blocks, overlay)
                    if (rendered !== bitmap) bitmap.recycle()
                    val uri = cache.write(key, blocks, rendered)
                    rendered.recycle()
                    state.value = TranslateState.Done(blocks, uri)
                    TranslateStore.record("done page=${page.id} blocks=${blocks.size}")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                state.value = TranslateState.Failed(e.message ?: "translation failed")
                TranslateStore.record("failed page=${page.id}: ${e.message ?: e::class.java.simpleName}")
            } finally {
                jobs.remove(page.id)
            }
        }
        jobs[page.id] = job
    }

    /** Tool button: hide every translation when something is shown, otherwise translate again. */
    fun toggle(page: ContentPage?) {
        if (page == null || !TranslateSettings.isEnabled(context)) return
        if (stateFor(page.id).value is TranslateState.Done) {
            autoPaused = true
            jobs.values.forEach { it.cancel() }
            jobs.clear()
            for ((id, flow) in TranslateStore.all()) {
                if (flow is TranslateState.Done || flow is TranslateState.Failed) {
                    TranslateStore.set(id, TranslateState.Idle)
                }
            }
        } else {
            autoPaused = false
            request(page, force = false)
        }
    }

    fun retranslate(page: ContentPage?) {
        if (page == null || !TranslateSettings.isEnabled(context)) return
        request(page, force = true)
    }

    /** Called as pages become visible: keeps the next pages ready before he swipes to them. */
    fun prefetchNext(pages: List<ReaderPage>, current: ContentPage) {
        if (autoPaused || !TranslateSettings.isEnabled(context)) return
        val count = TranslateSettings.prefetchCount(context)
        if (count <= 0 || pages.isEmpty()) return
        val index = pages.indexOfFirst { it.id == current.id }
        if (index < 0) return
        val chapterId = pages[index].chapterId
        var queued = 0
        for (i in index + 1 until pages.size) {
            val page = pages[i]
            if (page.chapterId != chapterId) break
            if (page.isChapterBreak) continue
            request(page.toContentPage())
            queued++
            if (queued >= count) break
        }
    }

    fun retranslateChapter(pages: List<ReaderPage>, current: ContentPage) {
        if (!TranslateSettings.isEnabled(context) || pages.isEmpty()) return
        autoPaused = false
        val chapterId = pages.firstOrNull { it.id == current.id }?.chapterId ?: return
        for (page in pages) {
            if (page.chapterId != chapterId) continue
            if (page.isChapterBreak) continue
            request(page.toContentPage(), force = true)
        }
    }

    fun clearCache() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
        TranslateStore.reset()
        viewModelScope.launch(Dispatchers.IO) { cache.clear() }
    }

    fun cacheSizeBytes(): Long = cache.sizeBytes()

    private suspend fun loadBitmap(page: ContentPage): Bitmap? = withContext(Dispatchers.IO) {
        val uri = runCatching { pageLoader.loadPage(page, force = false) }.getOrNull() ?: return@withContext null
        var bitmap = decode(uri)
        if (bitmap == null) {
            val converted = runCatching { pageLoader.convertBimap(uri) }.getOrNull()
            if (converted != null && converted != uri) bitmap = decode(converted)
        }
        bitmap
    }

    private fun decode(uri: Uri): Bitmap? = runCatching {
        if (uri.scheme == "file") {
            BitmapFactory.decodeFile(uri.path)
        } else {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        }
    }.getOrNull()
}
