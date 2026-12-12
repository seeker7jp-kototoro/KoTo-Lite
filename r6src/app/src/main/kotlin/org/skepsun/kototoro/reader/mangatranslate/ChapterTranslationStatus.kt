package org.skepsun.kototoro.reader.mangatranslate

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Whether a chapter is translated, so the chapter list can say so at a glance.
 * Live state comes from the runner; finished chapters are remembered on the phone.
 */
object ChapterTranslationStatus {

    enum class State {
        RUNNING,
        DONE,
        PARTIAL,
    }

    data class Status(
        val state: State,
        val done: Int,
        val total: Int,
    ) {
        val progress: Float?
            get() = if (total > 0 && state != State.DONE) done.toFloat() / total else null
    }

    private val state = MutableStateFlow<Map<Long, Status>>(emptyMap())
    val flow: StateFlow<Map<Long, Status>> = state

    fun get(chapterId: Long): Status? = state.value[chapterId]

    fun isDone(chapterId: Long): Boolean = get(chapterId)?.state == State.DONE

    fun set(chapterId: Long, status: Status) {
        state.value = state.value + (chapterId to status)
    }

    fun clear(chapterId: Long) {
        state.value = state.value - chapterId
    }

    /** Fills in chapters that were translated in an earlier session. */
    fun prime(context: Context, chapterIds: Collection<Long>) {
        val known = state.value
        val missing = chapterIds.filter { it !in known }
        if (missing.isEmpty()) return
        val cache = TranslateCache(context.applicationContext)
        val found = missing.mapNotNull { id ->
            if (!cache.isChapterDone(id)) return@mapNotNull null
            val pages = cache.chapterPageCount(id)
            id to Status(State.DONE, pages, pages)
        }
        if (found.isNotEmpty()) {
            state.value = state.value + found.toMap()
        }
    }
}
