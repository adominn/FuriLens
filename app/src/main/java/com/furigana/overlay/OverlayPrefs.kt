package com.furigana.overlay

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color

enum class OverlayTheme(
    val key: String,
    val label: String,
    val textColor: Int,
    val pillBgColor: Int,
    val pillBorderColor: Int,
    val previewAccentColor: Int,
    val forceTransparentPill: Boolean = false
) {
    CYAN(
        key = "cyan",
        label = "Cyan Night",
        textColor = Color.WHITE,
        pillBgColor = Color.argb(185, 12, 17, 29),
        pillBorderColor = Color.argb(95, 56, 189, 248),
        previewAccentColor = Color.parseColor("#38BDF8")
    ),
    SAKURA(
        key = "sakura",
        label = "Sakura",
        textColor = Color.parseColor("#FCE7F3"),
        pillBgColor = Color.argb(200, 29, 16, 27),
        pillBorderColor = Color.argb(135, 244, 114, 182),
        previewAccentColor = Color.parseColor("#F472B6")
    ),
    AMBER(
        key = "amber",
        label = "Warm Amber",
        textColor = Color.parseColor("#FEF3C7"),
        pillBgColor = Color.argb(200, 28, 22, 12),
        pillBorderColor = Color.argb(135, 251, 191, 36),
        previewAccentColor = Color.parseColor("#FBBF24")
    ),
    WHITE(
        key = "white",
        label = "Clean White",
        textColor = Color.WHITE,
        pillBgColor = Color.TRANSPARENT,
        pillBorderColor = Color.TRANSPARENT,
        previewAccentColor = Color.parseColor("#F3F5F8"),
        forceTransparentPill = true
    );

    companion object {
        fun fromKey(key: String?): OverlayTheme =
            values().firstOrNull { it.key == key } ?: CYAN
    }
}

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
    private const val KEY_BUBBLE_SHOW_SCAN = "bubble_show_scan"
    private const val KEY_BUBBLE_BOTTOM_ACTION = "bubble_bottom_action"
    private const val KEY_BUBBLE_SHOW_AUTO = "bubble_show_auto"
    private const val KEY_BUBBLE_SHOW_PEEK = "bubble_show_peek"
    private const val KEY_BUBBLE_SHOW_EN = "bubble_show_en"
    private const val KEY_BUBBLE_SHOW_FOLDER = "bubble_show_folder"
    private const val KEY_FOLDER_ASK_NAME = "folder_ask_name"
    private const val KEY_BUBBLE_COMPACT = "bubble_compact"
    private const val KEY_BUBBLE_SCALE = "bubble_scale"
    private const val KEY_QUIZ_STATUS = "quiz_status"
    private const val KEY_QUIZ_FOCUS = "quiz_focus"
    private const val KEY_QUIZ_MODE = "quiz_mode"
    private const val KEY_QUIZ_COUNT = "quiz_count"
    private const val KEY_QUIZ_PLAY_STYLE = "quiz_play_style"
    private const val KEY_QUIZ_TIME_SECONDS = "quiz_time_seconds"
    private const val KEY_QUIZ_JLPT_FILTER = "quiz_jlpt_filter"
    private const val KEY_QUIZ_GRADUATE_ENABLED = "quiz_graduate_enabled"
    private const val KEY_QUIZ_GRADUATE_THRESHOLD = "quiz_graduate_threshold"
    private const val KEY_QUIZ_SKIP_CORRECT = "quiz_skip_correct"
    private const val KEY_BUBBLE_EDGE_DOCK = "bubble_edge_dock"
    private const val KEY_EN_USE_ONLINE = "en_use_online"
    private const val KEY_EN_USE_GEMINI = "en_use_gemini"
    private const val KEY_GEMINI_API_KEY = "gemini_api_key"
    private const val KEY_APP_THEME = "app_theme"
    private const val KEY_OVERLAY_THEME = "overlay_theme"
    private const val KEY_WELCOME_SHOWN = "welcome_guide_shown"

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

    fun isShowScanPill(context: Context): Boolean =
        getBubbleBottomAction(context) == BubbleBottomAction.SCAN

    fun setShowScanPill(context: Context, show: Boolean) {
        setBubbleBottomAction(context, if (show) BubbleBottomAction.SCAN else BubbleBottomAction.NONE)
    }

    fun getBubbleBottomAction(context: Context): BubbleBottomAction {
        val p = prefs(context)
        if (p.contains(KEY_BUBBLE_BOTTOM_ACTION)) {
            return BubbleBottomAction.fromKey(
                p.getString(KEY_BUBBLE_BOTTOM_ACTION, BubbleBottomAction.SCAN.key)
            )
        }
        return if (p.getBoolean(KEY_BUBBLE_SHOW_SCAN, true)) {
            BubbleBottomAction.SCAN
        } else {
            BubbleBottomAction.NONE
        }
    }

    fun setBubbleBottomAction(context: Context, action: BubbleBottomAction) {
        prefs(context).edit()
            .putString(KEY_BUBBLE_BOTTOM_ACTION, action.key)
            .putBoolean(KEY_BUBBLE_SHOW_SCAN, action == BubbleBottomAction.SCAN)
            .apply()
    }

    fun isShowAutoBadge(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BUBBLE_SHOW_AUTO, true)

    fun setShowAutoBadge(context: Context, show: Boolean) {
        prefs(context).edit().putBoolean(KEY_BUBBLE_SHOW_AUTO, show).apply()
    }

    fun isShowPeekBadge(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BUBBLE_SHOW_PEEK, true)

    fun setShowPeekBadge(context: Context, show: Boolean) {
        prefs(context).edit().putBoolean(KEY_BUBBLE_SHOW_PEEK, show).apply()
    }

    fun isShowEnglishBadge(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BUBBLE_SHOW_EN, true)

    fun setShowEnglishBadge(context: Context, show: Boolean) {
        prefs(context).edit().putBoolean(KEY_BUBBLE_SHOW_EN, show).apply()
    }

    fun isShowFolderBadge(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BUBBLE_SHOW_FOLDER, true)

    fun setShowFolderBadge(context: Context, show: Boolean) {
        prefs(context).edit().putBoolean(KEY_BUBBLE_SHOW_FOLDER, show).apply()
    }

    fun isAskFolderNameOnRecord(context: Context): Boolean =
        prefs(context).getBoolean(KEY_FOLDER_ASK_NAME, true)

    fun setAskFolderNameOnRecord(context: Context, ask: Boolean) {
        prefs(context).edit().putBoolean(KEY_FOLDER_ASK_NAME, ask).apply()
    }

    fun isCompactBubbleEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BUBBLE_COMPACT, false)

    fun setCompactBubbleEnabled(context: Context, compact: Boolean) {
        prefs(context).edit().putBoolean(KEY_BUBBLE_COMPACT, compact).apply()
    }

    fun getBubbleScale(context: Context): Float {
        val p = prefs(context)
        if (p.contains(KEY_BUBBLE_SCALE)) {
            return p.getFloat(KEY_BUBBLE_SCALE, 0.85f).coerceIn(0.70f, 1.30f)
        }
        return if (isCompactBubbleEnabled(context)) 0.75f else 0.85f
    }

    fun setBubbleScale(context: Context, scale: Float) {
        prefs(context).edit().putFloat(KEY_BUBBLE_SCALE, scale.coerceIn(0.70f, 1.30f)).apply()
    }

    fun getQuizStatusFilter(context: Context): QuizStatusFilter {
        val raw = prefs(context).getString(KEY_QUIZ_STATUS, QuizStatusFilter.LEARNING.name)
        return QuizStatusFilter.values().firstOrNull { it.name == raw } ?: QuizStatusFilter.LEARNING
    }

    fun setQuizStatusFilter(context: Context, status: QuizStatusFilter) {
        prefs(context).edit().putString(KEY_QUIZ_STATUS, status.name).apply()
    }

    fun getQuizFocus(context: Context): QuizFocus {
        val raw = prefs(context).getString(KEY_QUIZ_FOCUS, QuizFocus.BALANCED.name)
        return QuizFocus.values().firstOrNull { it.name == raw } ?: QuizFocus.BALANCED
    }

    fun setQuizFocus(context: Context, focus: QuizFocus) {
        prefs(context).edit().putString(KEY_QUIZ_FOCUS, focus.name).apply()
    }

    fun getQuizPlayStyle(context: Context): QuizPlayStyle {
        val raw = prefs(context).getString(KEY_QUIZ_PLAY_STYLE, QuizPlayStyle.NORMAL.name)
        return QuizPlayStyle.values().firstOrNull { it.name == raw } ?: QuizPlayStyle.NORMAL
    }

    fun setQuizPlayStyle(context: Context, style: QuizPlayStyle) {
        prefs(context).edit().putString(KEY_QUIZ_PLAY_STYLE, style.name).apply()
    }

    fun getQuizTimeAttackSeconds(context: Context): Int =
        prefs(context).getInt(KEY_QUIZ_TIME_SECONDS, 60).coerceIn(15, 300)

    fun setQuizTimeAttackSeconds(context: Context, seconds: Int) {
        prefs(context).edit().putInt(KEY_QUIZ_TIME_SECONDS, seconds.coerceIn(15, 300)).apply()
    }

    fun getQuizMode(context: Context): QuizMode {
        val raw = prefs(context).getString(KEY_QUIZ_MODE, QuizMode.READING.name)
        return QuizMode.values().firstOrNull { it.name == raw } ?: QuizMode.READING
    }

    fun setQuizMode(context: Context, mode: QuizMode) {
        prefs(context).edit().putString(KEY_QUIZ_MODE, mode.name).apply()
    }

    fun getQuizCount(context: Context): Int =
        prefs(context).getInt(KEY_QUIZ_COUNT, 10)

    fun setQuizCount(context: Context, count: Int) {
        prefs(context).edit().putInt(KEY_QUIZ_COUNT, count).apply()
    }

    fun getQuizJlptFilter(context: Context): Set<String> =
        prefs(context).getStringSet(KEY_QUIZ_JLPT_FILTER, emptySet())?.toSet() ?: emptySet()

    fun setQuizJlptFilter(context: Context, levels: Set<String>) {
        prefs(context).edit().putStringSet(KEY_QUIZ_JLPT_FILTER, HashSet(levels)).apply()
    }

    fun isQuizGraduateEnabled(context: Context): Boolean {
        val p = prefs(context)
        if (!p.contains(KEY_QUIZ_GRADUATE_ENABLED)) {
            return p.getInt(KEY_QUIZ_GRADUATE_THRESHOLD, 3) > 0
        }
        return p.getBoolean(KEY_QUIZ_GRADUATE_ENABLED, true)
    }

    fun setQuizGraduateEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_QUIZ_GRADUATE_ENABLED, enabled).apply()
    }

    fun getQuizGraduateThreshold(context: Context): Int {
        val raw = prefs(context).getInt(KEY_QUIZ_GRADUATE_THRESHOLD, 3)
        return (if (raw <= 0) 3 else raw).coerceIn(1, 99)
    }

    fun setQuizGraduateThreshold(context: Context, threshold: Int) {
        prefs(context).edit().putInt(KEY_QUIZ_GRADUATE_THRESHOLD, threshold.coerceIn(1, 99)).apply()
    }

    fun getEffectiveQuizGraduateThreshold(context: Context): Int =
        if (isQuizGraduateEnabled(context)) getQuizGraduateThreshold(context) else 0

    fun isQuizSkipCorrectEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_QUIZ_SKIP_CORRECT, false)

    fun setQuizSkipCorrectEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_QUIZ_SKIP_CORRECT, enabled).apply()
    }

    fun isBubbleEdgeDockEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BUBBLE_EDGE_DOCK, false)

    fun setBubbleEdgeDockEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_BUBBLE_EDGE_DOCK, enabled).apply()
    }

    fun isEnUseOnlineEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EN_USE_ONLINE, true)

    fun setEnUseOnlineEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EN_USE_ONLINE, enabled).apply()
    }

    fun isEnUseGeminiEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_EN_USE_GEMINI, false)

    fun setEnUseGeminiEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_EN_USE_GEMINI, enabled).apply()
    }

    fun getGeminiApiKey(context: Context): String =
        prefs(context).getString(KEY_GEMINI_API_KEY, "") ?: ""

    fun setGeminiApiKey(context: Context, key: String) {
        prefs(context).edit().putString(KEY_GEMINI_API_KEY, key.trim()).apply()
    }

    fun getAppThemeMode(context: Context): String =
        prefs(context).getString(KEY_APP_THEME, "dark") ?: "dark"

    fun setAppThemeMode(context: Context, mode: String) {
        prefs(context).edit().putString(KEY_APP_THEME, mode).apply()
    }

    fun getOverlayTheme(context: Context): OverlayTheme =
        OverlayTheme.fromKey(prefs(context).getString(KEY_OVERLAY_THEME, OverlayTheme.CYAN.key))

    fun setOverlayTheme(context: Context, theme: OverlayTheme) {
        prefs(context).edit().putString(KEY_OVERLAY_THEME, theme.key).apply()
    }

    fun hasShownWelcomeGuide(context: Context): Boolean =
        prefs(context).getBoolean(KEY_WELCOME_SHOWN, false)

    fun setWelcomeGuideShown(context: Context, shown: Boolean) {
        prefs(context).edit().putBoolean(KEY_WELCOME_SHOWN, shown).apply()
    }
}
