package org.skepsun.kototoro.reader.mangatranslate

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Preferences for the English to Arabic page translator. Kept in their own file so the keys
 * can never collide with the translation preferences the manga-only fork stripped.
 */
enum class TranslateEngine {
    FAST,
    AI,
    HYBRID,
}

object TranslateSettings {

    private const val FILE = "manga_translate"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_AUTO = "auto"
    private const val KEY_PREFETCH = "prefetch"
    private const val KEY_OVERLAY = "overlay"
    private const val KEY_ENGINE = "engine"
    private const val KEY_AI_PROVIDER = "ai_provider"
    private const val KEY_AI_KEY = "ai_key"
    private const val KEY_AI_MODEL = "ai_model"
    private const val KEY_AI_ENDPOINT = "ai_endpoint"
    private const val KEY_PENDING_CHAPTERS = "pending_chapters"

    const val DEFAULT_GEMINI_MODEL = "gemini-3.5-flash-lite"
    const val DEFAULT_OPENAI_MODEL = "gpt-4o-mini"
    const val DEFAULT_OPENAI_ENDPOINT = "https://api.openai.com/v1/chat/completions"

    const val SOURCE_LANGUAGE = "en"
    const val TARGET_LANGUAGE = "ar"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val enabledState = MutableStateFlow(false)
    val enabledFlow: StateFlow<Boolean> = enabledState

    private const val KEY_REBUILD_DONE = "translate_marks_rebuilt_v1"
    private const val KEY_CURRENT_MANGA = "translate_current_manga"
    private const val KEY_EXCLUDED_MANGA = "translate_excluded_manga"
    private const val KEY_FONT = "translate_font"
    private const val KEY_SIZE = "translate_size"

    fun init(context: Context): SharedPreferences {
        prefs?.let { return it }
        synchronized(this) {
            prefs?.let { return it }
            val p = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            enabledState.value = p.getBoolean(KEY_ENABLED, false)
            p.registerOnSharedPreferenceChangeListener { sp, key ->
                if (key == KEY_ENABLED) {
                    enabledState.value = sp.getBoolean(KEY_ENABLED, false)
                }
            }
            prefs = p
            return p
        }
    }

    /** The global switch, without looking at the title. */
    fun isEnabledGlobally(context: Context): Boolean = init(context).getBoolean(KEY_ENABLED, false)

    /** Translation on, and this title is not excluded from it. */
    fun isEnabled(context: Context): Boolean = isEnabledGlobally(context) && !isMangaExcluded(context)

    /** The title the reader last opened, so the per-title switch knows what it refers to. */
    fun currentMangaId(context: Context): Long = init(context).getLong(KEY_CURRENT_MANGA, 0L)

    fun setCurrentMangaId(context: Context, mangaId: Long) {
        init(context).edit().putLong(KEY_CURRENT_MANGA, mangaId).apply()
    }

    fun isMangaExcluded(context: Context): Boolean {
        val id = currentMangaId(context)
        if (id == 0L) return false
        return isMangaExcluded(context, id)
    }

    fun isMangaExcluded(context: Context, mangaId: Long): Boolean =
        init(context).getStringSet(KEY_EXCLUDED_MANGA, emptySet())?.contains(mangaId.toString()) == true

    fun setMangaExcluded(context: Context, mangaId: Long, excluded: Boolean) {
        val prefs = init(context)
        val current = prefs.getStringSet(KEY_EXCLUDED_MANGA, emptySet())?.toMutableSet() ?: mutableSetOf()
        if (excluded) current.add(mangaId.toString()) else current.remove(mangaId.toString())
        prefs.edit().putStringSet(KEY_EXCLUDED_MANGA, current).apply()
    }

    enum class Font { SYSTEM, ALMARAI, AMIRI, NOTO_NASKH, SCHEHERAZADE, USER }

    enum class Size(val scale: Float) {
        SMALL(0.85f),
        NORMAL(1f),
        LARGE(1.15f),
    }

    fun font(context: Context): Font = runCatching {
        Font.valueOf(init(context).getString(KEY_FONT, Font.SYSTEM.name) ?: Font.SYSTEM.name)
    }.getOrDefault(Font.SYSTEM)

    fun setFont(context: Context, font: Font) {
        init(context).edit().putString(KEY_FONT, font.name).apply()
    }

    fun size(context: Context): Size = runCatching {
        Size.valueOf(init(context).getString(KEY_SIZE, Size.NORMAL.name) ?: Size.NORMAL.name)
    }.getOrDefault(Size.NORMAL)

    fun setSize(context: Context, size: Size) {
        init(context).edit().putString(KEY_SIZE, size.name).apply()
    }

    /** The typeface for the chosen font, loaded once per process. */
    fun typeface(context: Context): android.graphics.Typeface {
        val chosen = font(context)
        cachedTypeface?.let { if (cachedFont == chosen) return it }
        val loaded = when (chosen) {
            Font.SYSTEM -> android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
            Font.ALMARAI -> loadTypeface(context, "fonts/almarai_bold.ttf")
            Font.AMIRI -> loadTypeface(context, "fonts/amiri_bold.ttf")
            Font.NOTO_NASKH -> loadTypeface(context, "fonts/noto_naskh_bold.ttf")
            Font.SCHEHERAZADE -> loadTypeface(context, "fonts/scheherazade_bold.ttf")
            Font.USER -> userFontFile(context).takeIf { it.isFile }?.let { file ->
                runCatching { android.graphics.Typeface.createFromFile(file) }.getOrNull()
            } ?: android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
        }
        cachedFont = chosen
        cachedTypeface = loaded
        return loaded
    }

    /** Where a font he picked from his own storage is kept, in the app's own folder. */
    fun userFontFile(context: Context): java.io.File = java.io.File(context.filesDir, "translate_font.ttf")

    fun hasUserFont(context: Context): Boolean = userFontFile(context).isFile

    fun clearUserFont(context: Context) {
        runCatching { userFontFile(context).delete() }
        if (font(context) == Font.USER) setFont(context, Font.SYSTEM)
        cachedTypeface = null
        cachedFont = null
    }

    /** Forgets the cached typeface so the next render picks up a new choice. */
    fun invalidateTypeface() {
        cachedTypeface = null
        cachedFont = null
    }

    private fun loadTypeface(context: Context, path: String): android.graphics.Typeface = runCatching {
        android.graphics.Typeface.createFromAsset(context.assets, path)
    }.getOrElse {
        android.graphics.Typeface.create("sans-serif", android.graphics.Typeface.NORMAL)
    }

    @Volatile
    private var cachedTypeface: android.graphics.Typeface? = null

    @Volatile
    private var cachedFont: Font? = null

    /** Whether the one-off rebuild of chapter marks from the stored pages already ran. */
    fun isRebuildDone(context: Context): Boolean =
        init(context).getBoolean(KEY_REBUILD_DONE, false)

    fun setRebuildDone(context: Context) {
        init(context).edit().putBoolean(KEY_REBUILD_DONE, true).apply()
    }

    fun setEnabled(context: Context, value: Boolean) {
        init(context).edit().putBoolean(KEY_ENABLED, value).apply()
        enabledState.value = value
    }

    fun isAuto(context: Context): Boolean = init(context).getBoolean(KEY_AUTO, true)

    fun setAuto(context: Context, value: Boolean) {
        init(context).edit().putBoolean(KEY_AUTO, value).apply()
    }

    fun prefetchCount(context: Context): Int = init(context).getInt(KEY_PREFETCH, 2).coerceIn(0, 4)

    fun setPrefetchCount(context: Context, value: Int) {
        init(context).edit().putInt(KEY_PREFETCH, value.coerceIn(0, 4)).apply()
    }

    fun isOverlayBackground(context: Context): Boolean = init(context).getBoolean(KEY_OVERLAY, true)

    /** Fast keyless translation, the AI engine alone, or fast first and AI on top when it lands. */
    fun engine(context: Context): TranslateEngine {
        val raw = init(context).getString(KEY_ENGINE, TranslateEngine.HYBRID.name) ?: TranslateEngine.HYBRID.name
        return runCatching { TranslateEngine.valueOf(raw) }.getOrDefault(TranslateEngine.HYBRID)
    }

    fun setEngine(context: Context, engine: TranslateEngine) {
        init(context).edit().putString(KEY_ENGINE, engine.name).apply()
    }

    fun aiProvider(context: Context): AiProvider {
        val raw = init(context).getString(KEY_AI_PROVIDER, AiProvider.GEMINI.name) ?: AiProvider.GEMINI.name
        return runCatching { AiProvider.valueOf(raw) }.getOrDefault(AiProvider.GEMINI)
    }

    fun setAiProvider(context: Context, provider: AiProvider) {
        init(context).edit().putString(KEY_AI_PROVIDER, provider.name).apply()
    }

    /** The key the user typed. It lives in this app's own private preferences and nowhere else. */
    fun aiKey(context: Context): String = init(context).getString(KEY_AI_KEY, "").orEmpty()

    fun setAiKey(context: Context, key: String) {
        init(context).edit().putString(KEY_AI_KEY, key.trim()).apply()
    }

    fun aiModel(context: Context): String {
        val stored = init(context).getString(KEY_AI_MODEL, "").orEmpty()
        if (stored.isNotBlank()) return stored
        return if (aiProvider(context) == AiProvider.GEMINI) DEFAULT_GEMINI_MODEL else DEFAULT_OPENAI_MODEL
    }

    fun setAiModel(context: Context, model: String) {
        init(context).edit().putString(KEY_AI_MODEL, model.trim()).apply()
    }

    fun aiEndpoint(context: Context): String {
        val stored = init(context).getString(KEY_AI_ENDPOINT, "").orEmpty()
        return stored.ifBlank { DEFAULT_OPENAI_ENDPOINT }
    }

    fun setAiEndpoint(context: Context, endpoint: String) {
        init(context).edit().putString(KEY_AI_ENDPOINT, endpoint.trim()).apply()
    }

    fun hasAiKey(context: Context): Boolean = aiKey(context).isNotBlank()

    /** Chapters whose translation was started and not finished, so a killed job can resume. */
    fun pendingChapters(context: Context): Set<Long> =
        init(context).getStringSet(KEY_PENDING_CHAPTERS, emptySet())
            ?.mapNotNull { it.toLongOrNull() }
            ?.toSet()
            ?: emptySet()

    fun addPendingChapter(context: Context, chapterId: Long) {
        val current = pendingChapters(context).toMutableSet()
        if (current.add(chapterId)) {
            init(context).edit().putStringSet(KEY_PENDING_CHAPTERS, current.map { it.toString() }.toSet()).apply()
        }
    }

    fun removePendingChapter(context: Context, chapterId: Long) {
        val current = pendingChapters(context).toMutableSet()
        if (current.remove(chapterId)) {
            init(context).edit().putStringSet(KEY_PENDING_CHAPTERS, current.map { it.toString() }.toSet()).apply()
        }
    }

    fun setOverlayBackground(context: Context, value: Boolean) {
        init(context).edit().putBoolean(KEY_OVERLAY, value).apply()
    }
}
