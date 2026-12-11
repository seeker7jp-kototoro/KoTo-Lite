package org.skepsun.kototoro.reader.mangatranslate

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Preferences for the English to Arabic page translator. Kept in their own file so the keys
 * can never collide with the translation preferences the manga-only fork stripped.
 */
object TranslateSettings {

    private const val FILE = "manga_translate"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_AUTO = "auto"
    private const val KEY_PREFETCH = "prefetch"
    private const val KEY_OVERLAY = "overlay"

    const val SOURCE_LANGUAGE = "en"
    const val TARGET_LANGUAGE = "ar"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val enabledState = MutableStateFlow(false)
    val enabledFlow: StateFlow<Boolean> = enabledState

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

    fun isEnabled(context: Context): Boolean = init(context).getBoolean(KEY_ENABLED, false)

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

    fun setOverlayBackground(context: Context, value: Boolean) {
        init(context).edit().putBoolean(KEY_OVERLAY, value).apply()
    }
}
