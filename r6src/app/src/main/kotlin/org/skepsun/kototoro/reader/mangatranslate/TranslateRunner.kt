package org.skepsun.kototoro.reader.mangatranslate

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.skepsun.kototoro.parsers.model.ContentPage
import org.skepsun.kototoro.reader.domain.PageLoader
import org.skepsun.kototoro.reader.ui.pager.ReaderPage
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/**
 * Runs the page translations. It lives outside any view model and outside any composable, so a
 * page is translated whenever the reader shows it, whichever renderer draws it.
 */
object TranslateRunner {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val engine = PageTranslationEngine(MlKitOcrEngine())
    private val jobs = ConcurrentHashMap<Long, Job>()
    private val semaphore = Semaphore(2)

    @Volatile
    private var cache: TranslateCache? = null

    @Volatile
    var autoPaused: Boolean = false

    private fun cache(context: Context): TranslateCache {
        cache?.let { return it }
        synchronized(this) {
            cache?.let { return it }
            return TranslateCache(context.applicationContext).also { cache = it }
        }
    }

    fun isEnabled(context: Context): Boolean = TranslateSettings.isEnabled(context)

    /** The translated page if it is already on the disk, without any network. */
    fun hydrate(context: Context, pageId: Long): TranslateState {
        val current = TranslateStore.mutable(pageId).value
        if (current is TranslateState.Done) return current
        if (!TranslateSettings.isEnabled(context)) return current
        val overlay = TranslateSettings.isOverlayBackground(context)
        val hit = cache(context).read(cache(context).key(pageId, overlay)) ?: return current
        val done = TranslateState.Done(hit.first, hit.second)
        TranslateStore.set(pageId, done)
        TranslateStore.record("cache hit page=$pageId")
        return done
    }

    /** The uri the reader should draw for this page, translated when we have it. */
    fun translatedUri(context: Context, pageId: Long): Uri? {
        if (autoPaused) return null
        return (hydrate(context, pageId) as? TranslateState.Done)?.imageUri
    }

    fun submit(context: Context, loader: PageLoader, page: ContentPage, force: Boolean = false) {
        if (!TranslateSettings.isEnabled(context)) return
        if (autoPaused && !force) return
        val state = TranslateStore.mutable(page.id)
        val current = state.value
        if (!force && (current is TranslateState.Loading || current is TranslateState.Done)) return
        if (jobs[page.id]?.isActive == true) return
        state.value = TranslateState.Loading
        TranslateStore.record("request page=${page.id} force=$force")
        val store = cache(context)
        val job = scope.launch {
            try {
                semaphore.withPermit {
                    val overlay = TranslateSettings.isOverlayBackground(context)
                    val key = store.key(page.id, overlay)
                    if (!force) {
                        val hit = store.read(key)
                        if (hit != null) {
                            state.value = TranslateState.Done(hit.first, hit.second)
                            TranslateStore.record("cache hit page=${page.id}")
                            return@withPermit
                        }
                    }
                    val bitmap = loadBitmap(context, loader, page)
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
                    val (rendered, report) = TranslateRenderer.render(bitmap, blocks, overlay)
                    TranslateStore.record(
                        "render page=${page.id} ${report.pageWidth}x${report.pageHeight} " +
                            "drawn=${report.drawn}/${report.total} " +
                            "size=${report.lastTextSize.roundToInt()} " +
                            "rect=${report.lastLeft},${report.lastTop},${report.lastRight},${report.lastBottom}",
                    )
                    if (rendered !== bitmap) bitmap.recycle()
                    val uri = store.write(key, blocks, rendered)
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

    /** Translates the pages after the current one, so they are ready before he reaches them. */
    fun prefetch(context: Context, loader: PageLoader, pages: List<ReaderPage>, current: ContentPage) {
        if (!TranslateSettings.isEnabled(context)) return
        val count = TranslateSettings.prefetchCount(context)
        if (count <= 0) return
        val index = pages.indexOfFirst { it.id == current.id }
        if (index < 0) return
        var added = 0
        var i = index + 1
        while (i < pages.size && added < count) {
            val next = pages[i]
            if (!next.isChapterBreak) {
                submit(context, loader, next.toContentPage())
                added++
            }
            i++
        }
    }

    fun cancelAll() {
        jobs.values.forEach { it.cancel() }
        jobs.clear()
    }

    fun clear(context: Context) {
        cancelAll()
        TranslateStore.reset()
        scope.launch(Dispatchers.IO) { cache(context).clear() }
    }

    fun cacheSize(context: Context): Long = cache(context).sizeBytes()

    private suspend fun loadBitmap(context: Context, loader: PageLoader, page: ContentPage): Bitmap? =
        withContext(Dispatchers.IO) {
            val uri = runCatching { loader.loadPage(page, force = false) }.getOrNull()
                ?: return@withContext null
            var bitmap = decode(context, uri)
            if (bitmap == null) {
                val converted = runCatching { loader.convertBimap(uri) }.getOrNull()
                if (converted != null && converted != uri) bitmap = decode(context, converted)
            }
            bitmap
        }

    private fun decode(context: Context, uri: Uri): Bitmap? = runCatching {
        if (uri.scheme == "file") {
            BitmapFactory.decodeFile(uri.path)
        } else {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream)
            }
        }
    }.getOrNull()
}
