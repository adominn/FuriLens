package com.furigana.overlay

/**
 * Pure-Kotlin Japanese -> English localization helper that reduces stiff/robotic MT phrasing:
 * 1. Repairs recurring Japanese OCR glitches before translation.
 * 2. Filters stray single-kana particle fragments ("へ" -> floating "Into").
 * 3. Resolves curated Japanese game & idol UI labels + dynamic patterns ("6週目" -> "Week 6").
 * 4. Polishes neural/offline English output into crisp, idiomatic, human-sounding text.
 */
object EnglishLocalization {

    private val UI_OVERRIDES: Map<String, String> = mapOf(
        "完了" to "Complete",
        "プロデュース完了" to "Produce Complete",
        "プロデュース" to "Produce",
        "プロデュース中" to "Producing",
        "次へ" to "Next",
        "閉じる" to "Close",
        "戻る" to "Back",
        "決定" to "Confirm",
        "確認" to "Confirm",
        "開始" to "Start",
        "終了" to "Finish",
        "キャンセル" to "Cancel",
        "残りターン" to "Turns Left",
        "ターン終了" to "End Turn",
        "獲得可能カード" to "Available Cards",
        "アビリティ" to "Abilities",
        "早送り" to "Fast Forward",
        "スキップ" to "Skip",
        "オート" to "Auto",
        "ログ" to "Log",
        "履歴" to "Log",
        "好調" to "Good Cond.",
        "絶好調" to "Peak Cond.",
        "好印象" to "Good Impr.",
        "集中" to "Focus",
        "体力" to "Stamina",
        "元気" to "Genki",
        "やる気" to "Motivation",
        "手札" to "Hand",
        "スキルカード" to "Skill Card",
        "準備運動" to "Warm-up",
        "愛嬌" to "Charm",
        "中断" to "Pause",
        "一時停止" to "Pause",
        "再開" to "Resume",
        "P手帳" to "P-Note",
        "Pの手帳" to "P-Note",
        "ヘルプ" to "Help",
        "設定" to "Settings",
        "アーカイブ" to "Archive",
        "アチーブ" to "Achieve",
        "アチーブメント" to "Achievements",
        "衣装設定" to "Outfits",
        "衣装" to "Outfits",
        "ランキング" to "Ranking",
        "リタイア" to "Retire",
        "ダンス" to "Dance",
        "ボーカル" to "Vocal",
        "ビジュアル" to "Visual",
        "レッスン" to "Lesson",
        "授業" to "Class",
        "相談" to "Consult",
        "おでかけ" to "Outing",
        "休む" to "Rest",
        "追い込みレッスン" to "Final Push",
        "追い込み" to "Final Push",
        "中間試験" to "Midterm Exam",
        "最終試験" to "Final Exam",
        "オーディション" to "Audition",
        "メモリー" to "Memories",
        "ガチャ" to "Gacha",
        "ガシャ" to "Gacha",
        "無料ガシャ" to "Free Gacha",
        "無料ガチャ" to "Free Gacha",
        "プレゼント" to "Gifts",
        "親愛度" to "Bond Lv",
        "お仕事" to "Work",
        "活動費" to "Funds",
        "コンテスト" to "Contest",
        "アイドル" to "Idol",
        "パス" to "Pass",
        "名刺編集" to "Edit Card",
        "名刺" to "Profile Card",
        "初星課題" to "Hatsuboshi Tasks",
        "キャンペーン" to "Campaign",
        "ミッション" to "Missions",
        "チャレンジミッション" to "Challenge Missions",
        "デイリーミッション" to "Daily Missions",
        "ショップ" to "Shop",
        "ホーム" to "Home",
        "コミュ" to "Comm",
        "ストーリー" to "Story",
        "プロフィール" to "Profile",
        "詳細" to "Details",
        "詳細確認" to "Details",
        "ふれあい" to "Interaction",
        "幸せな時間" to "Happy Time",
        "目線の基本" to "Eye Contact Basics",
        "スコア" to "Score",
        "パラメータ" to "Stats",
        "サポート" to "Support",
        "サポートカード" to "Support Card",
        "編成" to "Formation",
        "強化" to "Upgrade",
        "育成" to "Train",
        "育成完了" to "Training Complete",
        "特訓" to "Special Training",
        "才能開花" to "Limit Break",
        "解放" to "Unlock",
        "受け取る" to "Claim",
        "一括受取" to "Claim All",
        "達成" to "Cleared",
        "未達成" to "Incomplete",
        "獲得" to "Earned",
        "消費" to "Cost",
        "回復" to "Recover",
        "最大" to "Max",
        "残り時間" to "Time Left",
        "開催中" to "Live Now",
        "期間限定" to "Limited Time",
        "おすすめ" to "Recommended",
        "お知らせ" to "Notices",
        "ログインボーナス" to "Login Bonus",
        "ダウンロード中" to "Downloading...",
        "読み込み中" to "Loading...",
        "通信中" to "Connecting...",
        "変更" to "Change",
        "編集" to "Edit",
        "共有" to "Share",
        "翻訳" to "Translate",
        "メニュー" to "Menu",
        "検索" to "Search",
        "絞り込み" to "Filter",
        "並び替え" to "Sort"
    )

    private val DANGLING_PARTICLES = setOf("へ", "の", "に", "を", "は", "が", "で", "と", "も", "や")

    private val REGEX_ATO_LEFT = Regex("^あと(\\d+)$")
    private val REGEX_ATO_DAYS = Regex("^あと(\\d+)日$")
    private val REGEX_ATO_HOURS = Regex("^あと(\\d+)時間$")
    private val REGEX_ATO_MINS = Regex("^あと(\\d+)分$")
    private val REGEX_NOKORI_TURN = Regex("^残り(\\d+)ターン$")
    private val REGEX_NOKORI_TIMES = Regex("^残り(\\d+)回$")
    private val REGEX_TURN_ONLY = Regex("^(\\d+)ターン$")
    private val REGEX_WEEK_NUM = Regex("^(\\d+)週目$")
    private val REGEX_DAY_NUM = Regex("^(\\d+)日目$")
    private val REGEX_EPISODE = Regex("^第(\\d+)話$")
    private val REGEX_ROAD_TO = Regex("^(.+?)への道$")
    private val REGEX_LEVEL = Regex("^(?:レベル|Lv\\.?)\\s*(\\d+)$", RegexOption.IGNORE_CASE)

    // Common OCR katakana/kanji misreads observed on idol games & lyrics screens
    private val OCR_REPAIRS: List<Pair<Regex, String>> = listOf(
        Regex("キャン\\s*[バパべぺ][ー一]?[ンン]?") to "キャンペーン",
        Regex("カルチ[ュユ][ァア]") to "カルチャー",
        Regex("カルチ[ァア]") to "カルチャー",
        Regex("フィクシ[ョヨ]ン") to "フィクション",
        Regex("テオロジ[ー一]") to "テオロジー",
        Regex("ガ\\s+シャ") to "ガシャ",
        Regex("ガ\\s+チャ") to "ガチャ",
        Regex("ミ\\s+ッション") to "ミッション",
        Regex("プロ\\s+デュース") to "プロデュース",
        Regex("スキ\\s+ルカード") to "スキルカード"
    )

    // Stiff literal JA->EN machine-translation phrases mapped to crisp natural English
    private val NATURAL_PHRASE_REPLACEMENTS: List<Pair<Regex, String>> = listOf(
        Regex("(?i)\\bcurrently producing\\b") to "Producing",
        Regex("(?i)\\bedit your business card\\b") to "Edit Profile Card",
        Regex("(?i)\\bbusiness card editing\\b") to "Edit Profile Card",
        Regex("(?i)\\baffinity level\\b") to "Bond Lv",
        Regex("(?i)\\bactivity fee\\b") to "Funds",
        Regex("(?i)\\bfirst star assignments?\\b") to "Hatsuboshi Tasks",
        Regex("(?i)\\bthere is no certain thing\\b") to "Nothing is certain",
        Regex("(?i)^it is also whether\\s+") to "Whether ",
        Regex("(?i)^it is whether\\s+") to "Whether ",
        Regex("(?i)\\bin order to\\s+") to "to ",
        Regex("(?i)\\bin the case of\\s+") to "when ",
        Regex("(?i)\\bthe logic of a person who\\b") to "the ways of one who",
        Regex("(?i)\\ba person who\\b") to "someone who",
        Regex("(?i)\\bfor the purpose of\\s+") to "for ",
        Regex("(?i)\\bat the present time\\b") to "right now",
        Regex("(?i)\\bwithout knowing anything\\b") to "knowing nothing",
        Regex("(?i)\\bon the fiction that\\b") to "in a fiction that",
        Regex("(?i)\\bon fiction that\\b") to "in a fiction that"
    )

    private val CLAUSE_CONTINUATION_ENDINGS = setOf('も', 'の', 'で', 'て', 'が', 'を', 'に', 'と', 'は', 'や', '、')

    private val SPACE_BEFORE_PUNCT = Regex("\\s+([,.;:!?])")
    private val MULTI_SPACES = Regex("\\s{2,}")
    private val SMALL_TITLE_WORDS = setOf("a", "an", "the", "of", "to", "in", "on", "at", "for", "by", "or", "and")

    /**
     * Repairs common Japanese OCR misreads prior to lookup or translation.
     */
    fun repairOcrJapanese(cleaned: String): String {
        if (cleaned.isBlank()) return ""
        var text = cleaned.trim()
        for ((pattern, replacement) in OCR_REPAIRS) {
            text = pattern.replace(text, replacement)
        }
        return text
    }

    /**
     * Returns true when a single Japanese particle/fragment was split off a label by OCR
     * (e.g. lone "へ" that MT turns into a stray "Into" pill).
     */
    fun isDanglingParticleNoise(cleaned: String): Boolean {
        val compact = cleaned.replace(Regex("\\s+"), "").trim()
        return compact in DANGLING_PARTICLES
    }

    /**
     * Resolves exact game UI labels and structured Japanese patterns directly into natural English.
     */
    fun lookupLocalizedUi(cleaned: String): String? {
        val repaired = repairOcrJapanese(cleaned)
        val compact = repaired.replace(Regex("\\s+"), "").trim()
        if (compact.isEmpty()) return null

        UI_OVERRIDES[compact]?.let { return it }

        REGEX_ATO_LEFT.matchEntire(compact)?.let { return "${it.groupValues[1]} left" }
        REGEX_ATO_DAYS.matchEntire(compact)?.let { return "${it.groupValues[1]}d left" }
        REGEX_ATO_HOURS.matchEntire(compact)?.let { return "${it.groupValues[1]}h left" }
        REGEX_ATO_MINS.matchEntire(compact)?.let { return "${it.groupValues[1]}m left" }
        REGEX_NOKORI_TURN.matchEntire(compact)?.let { return "${it.groupValues[1]} turns left" }
        REGEX_NOKORI_TIMES.matchEntire(compact)?.let { return "${it.groupValues[1]} left" }
        REGEX_TURN_ONLY.matchEntire(compact)?.let { return "${it.groupValues[1]} turn(s)" }
        REGEX_WEEK_NUM.matchEntire(compact)?.let { return "Week ${it.groupValues[1]}" }
        REGEX_DAY_NUM.matchEntire(compact)?.let { return "Day ${it.groupValues[1]}" }
        REGEX_EPISODE.matchEntire(compact)?.let { return "Ep. ${it.groupValues[1]}" }
        REGEX_LEVEL.matchEntire(compact)?.let { return "Lv. ${it.groupValues[1]}" }

        REGEX_ROAD_TO.matchEntire(compact)?.let { m ->
            val target = m.groupValues[1]
            val localizedTarget = UI_OVERRIDES[target]
            if (localizedTarget != null) {
                return "Road to $localizedTarget"
            }
        }
        return null
    }

    /**
     * Checks whether a Japanese line looks like an incomplete clause whose meaning flows
     * into the next line (useful for keeping lyric/dialogue translations connected).
     */
    fun endsWithOpenClause(japaneseLine: String): Boolean {
        val t = japaneseLine.trim()
        if (t.length < 4) return false
        val last = t.last()
        if (last in CLAUSE_CONTINUATION_ENDINGS) return true
        return t.endsWith("けど") || t.endsWith("から") || t.endsWith("ながら") || t.endsWith("のに")
    }

    /**
     * Polishes raw neural/offline English output into cleaner, more human-sounding English.
     */
    fun polishNaturalEnglish(rawEnglish: String, originalJapanese: String = ""): String {
        var text = rawEnglish
            .replace('\n', ' ')
            .replace("“", "\"")
            .replace("”", "\"")
            .replace("’", "'")
            .replace(MULTI_SPACES, " ")
            .trim()
        if (text.isEmpty()) return ""

        // Strip wrapping quotes that MT sometimes adds around short game badges
        if (text.length >= 2 && text.startsWith('"') && text.endsWith('"') &&
            !originalJapanese.contains('「') && !originalJapanese.contains('"')
        ) {
            text = text.substring(1, text.length - 1).trim()
        }

        for ((pattern, replacement) in NATURAL_PHRASE_REPLACEMENTS) {
            text = pattern.replace(text, replacement)
        }

        text = SPACE_BEFORE_PUNCT.replace(text, "$1")
        text = MULTI_SPACES.replace(text, " ").trim()

        // Short UI button labels read better in crisp Title Case without trailing period
        val jpCompactLen = originalJapanese.replace(Regex("\\s+"), "").length
        val words = text.split(' ').filter { it.isNotEmpty() }
        val isShortUiLabel = jpCompactLen in 1..8 &&
            words.size in 1..3 &&
            !text.contains('?') && !text.contains('!') && !text.contains(',')
        if (isShortUiLabel) {
            text = text.removeSuffix(".").trim()
            return words.mapIndexed { idx, w ->
                val cleanW = w.removeSuffix(".")
                if (cleanW.any { it.isUpperCase() } && cleanW.length > 1 && cleanW == cleanW.uppercase()) {
                    cleanW // Preserve acronyms like SSS, EN, HP, Lv
                } else if (idx > 0 && cleanW.lowercase() in SMALL_TITLE_WORDS) {
                    cleanW.lowercase()
                } else {
                    cleanW.replaceFirstChar { if (it.isLowerCase()) it.uppercaseChar() else it }
                }
            }.joinToString(" ")
        }

        return capitalizeFirstLetter(text)
    }

    internal fun capitalizeFirstLetter(text: String): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ""
        val sb = StringBuilder(trimmed)
        for (i in sb.indices) {
            val ch = sb[i]
            if (ch in 'a'..'z') {
                sb.setCharAt(i, ch.uppercaseChar())
                break
            } else if (ch in 'A'..'Z' || ch.isDigit()) {
                break
            }
        }
        return sb.toString()
    }
}
