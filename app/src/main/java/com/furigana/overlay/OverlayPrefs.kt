package com.furigana.overlay

import android.content.Context
import android.content.SharedPreferences

object OverlayPrefs {
    private const val PREF_NAME = "furilens_prefs"
    private const val KEY_FONT_SCALE = "font_scale"
    private const val KEY_AUTO_INTERVAL_MS = "auto_interval_ms"
    private const val KEY_PILL_BG = "pill_bg"
    private const val KEY_AUTO_DEFAULT = "auto_default"
    private const val KEY_SAVE_VOCAB = "save_vocab"
    private const val KEY_EVENT_DRIVEN_AUTO = "event_driven_auto"
    private const val KEY_COLOR_BOOST = "color_boost"
    private const val KEY_FOCUS_ZONE_ENABLED = "focus_zone_enabled"
    private const val KEY_ZONE_LEFT = "zone_left"
    private const val KEY_ZONE_TOP = "zone_top"
    private const val KEY_ZONE_RIGHT = "zone_right"
    private const val KEY_ZONE_BOTTOM = "zone_bottom"
    private const val KEY_APP_FILTER_ENABLED = "app_filter_enabled"
    private const val KEY_ALLOWED_APPS = "allowed_apps"
    private const val KEY_HIDE_MASTERED = "hide_mastered"
    private const val KEY_ENGLISH_OVERLAY_MODE = "english_overlay_mode"

    private fun prefs(context: Context): SharedPreferences =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun getFontScale(context: Context): Float =
        prefs(context).getFloat(KEY_FONT_SCALE, 1.0f).coerceIn(0.7f, 1.5f)

    fun setFontScale(context: Context, value: Float) {
        prefs(context).edit().putFloat(KEY_FONT_SCALE, value.coerceIn(0.7f, 1.5f)).apply()
    }

    fun getAutoIntervalMs(context: Context): Long =
        prefs(context).getLong(KEY_AUTO_INTERVAL_MS, 500L).coerceIn(300L, 2000L)

    fun setAutoIntervalMs(context: Context, ms: Long) {
        prefs(context).edit().putLong(KEY_AUTO_INTERVAL_MS, ms.coerceIn(300L, 2000L)).apply()
    }

    fun isPillBackgroundEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PILL_BG, true)

    fun setPillBackgroundEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_PILL_BG, enabled).apply()
    }

    fun isAutoStartEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_DEFAULT, true)

    fun setAutoStartEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_DEFAULT, enabled).apply()
    }

    fun isSaveVocabEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_SAVE_VOCAB, true)

    fun setSaveVocabEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_SAVE_VOCAB, enabled).apply()
    }

    /**
     * When true, Auto-Scan triggers only when the screen actually emits a changed frame
     * (event-driven via ImageReader listener) instead of polling on a fixed timer.
     */
    fun isEventDrivenAutoScan(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EVENT_DRIVEN_AUTO, true)

    fun setEventDrivenAutoScan(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EVENT_DRIVEN_AUTO, enabled).apply()
    }

    fun isColorHeaderBoostEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_COLOR_BOOST, true)

    fun setColorHeaderBoostEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_COLOR_BOOST, enabled).apply()
    }

    fun isFocusZoneEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FOCUS_ZONE_ENABLED, false)

    fun setFocusZoneEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_FOCUS_ZONE_ENABLED, enabled).apply()
    }

    /**
     * Returns normalized (left, top, right, bottom) fractions in [0..1].
     * Default covers lower 62% of screen (Gakumas dialogue box + skill cards).
     */
    fun getFocusZoneFractions(context: Context): FloatArray {
        val p = prefs(context)
        val l = p.getFloat(KEY_ZONE_LEFT, 0.02f).coerceIn(0f, 0.8f)
        val t = p.getFloat(KEY_ZONE_TOP, 0.38f).coerceIn(0f, 0.8f)
        val r = p.getFloat(KEY_ZONE_RIGHT, 0.98f).coerceIn(l + 0.15f, 1f)
        val b = p.getFloat(KEY_ZONE_BOTTOM, 0.98f).coerceIn(t + 0.15f, 1f)
        return floatArrayOf(l, t, r, b)
    }

    fun setFocusZoneFractions(context: Context, left: Float, top: Float, right: Float, bottom: Float) {
        val l = left.coerceIn(0f, 0.82f)
        val t = top.coerceIn(0f, 0.82f)
        val r = right.coerceIn(l + 0.15f, 1f)
        val b = bottom.coerceIn(t + 0.15f, 1f)
        prefs(context).edit()
            .putFloat(KEY_ZONE_LEFT, l)
            .putFloat(KEY_ZONE_TOP, t)
            .putFloat(KEY_ZONE_RIGHT, r)
            .putFloat(KEY_ZONE_BOTTOM, b)
            .apply()
    }

    fun isAppFilterEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_APP_FILTER_ENABLED, false)

    fun setAppFilterEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_APP_FILTER_ENABLED, enabled).apply()
    }

    fun getAllowedApps(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_ALLOWED_APPS, emptySet())?.toSet() ?: emptySet()

    fun setAllowedApps(context: Context, packages: Set<String>) {
        prefs(context).edit().putStringSet(KEY_ALLOWED_APPS, HashSet(packages)).apply()
    }

    fun isHideMasteredEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_HIDE_MASTERED, false)

    fun setHideMasteredEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HIDE_MASTERED, enabled).apply()
    }

    fun isEnglishOverlayMode(context: Context): Boolean =
        prefs(context).getBoolean(KEY_ENGLISH_OVERLAY_MODE, false)

    fun setEnglishOverlayMode(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_ENGLISH_OVERLAY_MODE, enabled).apply()
    }
}
