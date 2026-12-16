package com.furigana.overlay

import android.content.Context
import android.util.Log
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Collections
import kotlin.coroutines.resume

/**
 * On-device offline Japanese -> English neural translator backed by ML Kit Translate.
 * Downloads the ~30 MB Japanese translation model once, then translates game dialogue
 * and UI blocks completely offline with an LRU cache + curated game UI overrides.
 */
object EnglishTranslator {

    private const val TAG = "FuriLensEnTrans"

    private val UI_OVERRIDES: Map<String, String> = mapOf(
        "完了" to "Complete",
        "プロデュース完了" to "Produce Complete",
        "プロデュース" to "Produce",
        "次へ" to "Next",
        "閉じる" to "Close",
        "戻る" to "Back",
        "決定" to "Confirm",
        "開始" to "Start",
        "残りターン" to "Turns Left",
        "獲得可能カード" to "Available Cards",
        "アビリティ" to "Abilities",
        "早送り" to "Fast Forward",
        "スキップ" to "Skip",
        "ログ" to "Log",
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
        "オーディション" to "Audition",
        "メモリー" to "Memories",
        "ガチャ" to "Gacha",
        "ガシャ" to "Gacha",
        "無料ガシャ" to "Free Gacha",
        "プレゼント" to "Gifts",
        "親愛度" to "Bond Lv",
        "お仕事" to "Work",
        "活動費" to "Funds",
        "コンテスト" to "Contest",
        "アイドル" to "Idol",
        "プロデュース中" to "Producing",
        "パス" to "Pass",
        "名刺編集" to "Edit Card",
        "初星課題" to "Hatsuboshi Tasks",
        "キャンペーン" to "Campaign",
        "ミッション" to "Missions",
        "チャレンジミッション" to "Challenge Missions",
        "ショップ" to "Shop",
        "ホーム" to "Home",
        "コミュ" to "Comm",
        "プロフィール" to "Profile",
        "詳細" to "Details",
        "ふれあい" to "Interaction",
        "幸せな時間" to "Happy Time",
        "目線の基本" to "Eye Contact Basics",
        "ターン終了" to "End Turn",
        "スコア" to "Score",
        "パラメータ" to "Stats",
        "サポート" to "Support",
        "確認" to "Confirm",
        "変更" to "Change",
        "編集" to "Edit",
        "共有" to "Share",
        "翻訳" to "Translate",
        "メニュー" to "Menu"
    )

    private val REGEX_ATO_LEFT = Regex("^あと(\\d+)$")
    private val REGEX_NOKORI_TURN = Regex("^残り(\\d+)ターン$")
    private val REGEX_TURN_ONLY = Regex("^(\\d+)ターン$")

    private val downloadMutex = Mutex()
    private val translationCache: MutableMap<String, String> = Collections.synchronizedMap(
        object : LinkedHashMap<String, String>(512, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
                size > 512
        }
    )

    fun clearCache() {
        translationCache.clear()
    }

    fun lookupQuickTranslation(japaneseText: String): String? {
        val cleaned = EnglishCoverStability.cleanOcrNoiseForTranslation(japaneseText)
        val compact = cleaned.replace(Regex("\\s+"), "").trim()
        if (compact.isEmpty()) return null

        UI_OVERRIDES[compact]?.let { return it }

        REGEX_ATO_LEFT.matchEntire(compact)?.let { m ->
            return "${m.groupValues[1]} left"
        }
        REGEX_NOKORI_TURN.matchEntire(compact)?.let { m ->
            return "${m.groupValues[1]} turns left"
        }
        REGEX_TURN_ONLY.matchEntire(compact)?.let { m ->
            return "${m.groupValues[1]} turn(s)"
        }
        return null
    }

    @Volatile
    private var translatorInstance: Translator? = null

    @Volatile
    var isModelDownloaded: Boolean = false
        private set

    @Volatile
    var isDownloading: Boolean = false
        private set

    private fun getTranslator(): Translator {
        translatorInstance?.let { return it }
        synchronized(this) {
            translatorInstance?.let { return it }
            val opts = TranslatorOptions.Builder()
                .setSourceLanguage(TranslateLanguage.JAPANESE)
                .setTargetLanguage(TranslateLanguage.ENGLISH)
                .build()
            return Translation.getClient(opts).also { translatorInstance = it }
        }
    }

    /**
     * Checks whether the offline Japanese model is already downloaded on device.
     */
    suspend fun checkModelStatus(): Boolean = withContext(Dispatchers.IO) {
        val model = TranslateRemoteModel.Builder(TranslateLanguage.JAPANESE).build()
        val downloaded = suspendCancellableCoroutine<Boolean> { cont ->
            RemoteModelManager.getInstance()
                .isModelDownloaded(model)
                .addOnSuccessListener { ok -> if (cont.isActive) cont.resume(ok) }
                .addOnFailureListener { if (cont.isActive) cont.resume(false) }
        }
        isModelDownloaded = downloaded
        downloaded
    }

    /**
     * Ensures the on-device JA->EN translation model is downloaded (allows Wi-Fi or mobile data).
     * Returns true if ready to translate offline.
     */
    suspend fun ensureModelDownloaded(): Boolean = withContext(Dispatchers.IO) {
        if (isModelDownloaded) return@withContext true
        downloadMutex.withLock {
            if (isModelDownloaded) return@withLock true
            if (checkModelStatus()) return@withLock true

            isDownloading = true
            try {
                val translator = getTranslator()
                val conditions = DownloadConditions.Builder().build()
                val ok = suspendCancellableCoroutine<Boolean> { cont ->
                    translator.downloadModelIfNeeded(conditions)
                        .addOnSuccessListener {
                            Log.i(TAG, "Offline JA->EN translation model ready")
                            if (cont.isActive) cont.resume(true)
                        }
                        .addOnFailureListener { e ->
                            Log.e(TAG, "Failed to download JA->EN model", e)
                            if (cont.isActive) cont.resume(false)
                        }
                }
                isModelDownloaded = ok
                ok
            } finally {
                isDownloading = false
            }
        }
    }

    /**
     * Parses a Google `translate_a/single?client=gtx` JSON array response into translated plain text.
     * Pure-Kotlin implementation works identically on Android and pure JVM unit tests.
     */
    internal fun parseGoogleGtxResponse(jsonBody: String): String? {
        val len = jsonBody.length
        var i = 0

        fun skipWs() {
            while (i < len && jsonBody[i].isWhitespace()) i++
        }

        fun readJsonString(): String? {
            skipWs()
            if (i >= len || jsonBody[i] != '"') return null
            i++
            val sb = StringBuilder()
            while (i < len) {
                val c = jsonBody[i++]
                if (c == '"') return sb.toString()
                if (c == '\\' && i < len) {
                    when (val esc = jsonBody[i++]) {
                        '"' -> sb.append('"')
                        '\\' -> sb.append('\\')
                        '/' -> sb.append('/')
                        'b' -> sb.append('\b')
                        'f' -> sb.append('\u000C')
                        'n' -> sb.append('\n')
                        'r' -> sb.append('\r')
                        't' -> sb.append('\t')
                        'u' -> if (i + 4 <= len) {
                            val code = jsonBody.substring(i, i + 4).toIntOrNull(16)
                            if (code != null) sb.append(code.toChar())
                            i += 4
                        }
                        else -> sb.append(esc)
                    }
                } else {
                    sb.append(c)
                }
            }
            return null
        }

        fun skipBalancedValue() {
            skipWs()
            if (i >= len) return
            when (jsonBody[i]) {
                '"' -> readJsonString()
                '[', '{' -> {
                    var depth = 0
                    while (i < len) {
                        val c = jsonBody[i]
                        if (c == '"') {
                            readJsonString()
                        } else {
                            if (c == '[' || c == '{') depth++
                            else if (c == ']' || c == '}') {
                                depth--
                                i++
                                if (depth <= 0) break
                                continue
                            }
                            i++
                        }
                    }
                }
                else -> {
                    while (i < len && jsonBody[i] !in charArrayOf(',', ']', '}')) i++
                }
            }
        }

        skipWs()
        if (i >= len || jsonBody[i] != '[') return null
        i++ // enter root array
        skipWs()
        if (i >= len || jsonBody[i] != '[') return null
        i++ // enter segments array (root[0])

        val out = StringBuilder()
        while (i < len) {
            skipWs()
            if (i >= len) break
            if (jsonBody[i] == ']') break
            if (jsonBody[i] == ',') {
                i++
                continue
            }
            if (jsonBody[i] != '[') {
                skipBalancedValue()
                continue
            }
            i++ // enter segment [translatedText, ...]
            val chunk = readJsonString()
            if (chunk != null) out.append(chunk)
            // Skip remaining elements inside this segment array until its closing ']'
            while (i < len) {
                skipWs()
                if (i >= len) break
                if (jsonBody[i] == ']') {
                    i++
                    break
                }
                if (jsonBody[i] == ',') {
                    i++
                    continue
                }
                skipBalancedValue()
            }
        }
        val result = out.toString().trim()
        return if (result.isBlank()) null else result
    }

    /**
     * Ensures translated labels/sentences start with a clean capital letter while preserving
     * acronyms or intentional casing later in the string.
     */
    internal fun normalizeEnglishCapitalization(text: String): String {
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

    /**
     * Translates all blocks on screen together with a 3-tier cascade:
     * 0. Strips OCR noise & resolves instant game UI overrides + per-engine LRU cache hits.
     * 1. Optional BYOK Gemini 2.0 Flash batch JSON translation.
     * 2. Free Online Neural Translate (Google `gtx` endpoint, ON by default, zero API key needed).
     * 3. Offline ML Kit Translate automatic fallback if offline/error/disabled.
     */
    suspend fun translateBatch(blocks: List<String>, context: Context): List<String> {
        if (blocks.isEmpty()) return emptyList()

        val cleanedList = blocks.map { EnglishCoverStability.cleanOcrNoiseForTranslation(it) }
        val results = MutableList(blocks.size) { "" }
        val pendingIndices = mutableListOf<Int>()

        val useGemini = OverlayPrefs.isEnUseGeminiEnabled(context) &&
            OverlayPrefs.getGeminiApiKey(context).isNotBlank()
        val useOnline = OverlayPrefs.isEnUseOnlineEnabled(context)
        val cachePrefix = when {
            useGemini -> "gem:"
            useOnline -> "gtx:"
            else -> "mlk:"
        }

        for (i in cleanedList.indices) {
            val clean = cleanedList[i]
            if (EnglishCoverStability.isTrivialNoise(clean)) {
                results[i] = ""
                continue
            }
            val quick = lookupQuickTranslation(clean)
            if (quick != null) {
                results[i] = quick
                continue
            }
            val cached = translationCache["$cachePrefix$clean"]
            if (cached != null) {
                results[i] = cached
                continue
            }
            pendingIndices.add(i)
        }

        if (pendingIndices.isEmpty()) return results

        if (useGemini) {
            val apiKey = OverlayPrefs.getGeminiApiKey(context)
            val queries = pendingIndices.map { cleanedList[it] }
            val geminiResults = translateWithGeminiBatch(queries, apiKey)
            if (geminiResults != null && geminiResults.size == pendingIndices.size) {
                var allFilled = true
                for (j in pendingIndices.indices) {
                    val idx = pendingIndices[j]
                    val tr = normalizeEnglishCapitalization(geminiResults[j])
                    if (tr.isNotBlank()) {
                        translationCache["gem:${cleanedList[idx]}"] = tr
                        results[idx] = tr
                    } else {
                        allFilled = false
                    }
                }
                if (allFilled) return results
            }
        }

        val stillPendingAfterGemini = pendingIndices.filter { results[it].isBlank() }
        if (stillPendingAfterGemini.isNotEmpty() && useOnline) {
            val queries = stillPendingAfterGemini.map { cleanedList[it] }
            val onlineResults = translateWithOnlineGoogleBatch(queries)
            if (onlineResults != null && onlineResults.size == stillPendingAfterGemini.size) {
                for (j in stillPendingAfterGemini.indices) {
                    val idx = stillPendingAfterGemini[j]
                    val tr = normalizeEnglishCapitalization(onlineResults[j])
                    if (tr.isNotBlank()) {
                        translationCache["gtx:${cleanedList[idx]}"] = tr
                        results[idx] = tr
                    }
                }
            }
        }

        for (idx in pendingIndices) {
            if (results[idx].isBlank()) {
                results[idx] = translateToEnglish(cleanedList[idx])
            }
        }
        return results
    }

    private suspend fun translateWithOnlineGoogleBatch(texts: List<String>): List<String>? {
        if (texts.isEmpty()) return emptyList()
        if (texts.size == 1) {
            val single = translateSingleWithOnlineGoogle(texts[0]) ?: return null
            return listOf(single)
        }

        val joined = texts.joinToString("\n") { it.replace('\n', ' ').trim() }
        val combined = translateSingleWithOnlineGoogle(joined)
        if (combined != null) {
            val splitLines = combined.split('\n').map { it.trim() }
            if (splitLines.size == texts.size && splitLines.all { it.isNotBlank() }) {
                return splitLines
            }
        }

        // Fallback if Google altered newline breaks: parallel 1-to-1 queries (bounded to 4 concurrent)
        val sem = Semaphore(4)
        val singles = coroutineScope {
            texts.map { query ->
                async(Dispatchers.IO) {
                    sem.withPermit { translateSingleWithOnlineGoogle(query) }
                }
            }.awaitAll()
        }
        if (singles.any { it.isNullOrBlank() }) return null
        return singles.map { it!! }
    }

    private suspend fun translateSingleWithOnlineGoogle(text: String): String? =
        withContext(Dispatchers.IO) {
            val clean = text.trim()
            if (clean.isEmpty()) return@withContext ""
            var conn: HttpURLConnection? = null
            try {
                val encoded = URLEncoder.encode(clean, "UTF-8")
                val usePost = encoded.length > 1400
                val url = if (usePost) {
                    URL("https://translate.googleapis.com/translate_a/single?client=gtx&sl=ja&tl=en&dt=t")
                } else {
                    URL("https://translate.googleapis.com/translate_a/single?client=gtx&sl=ja&tl=en&dt=t&q=$encoded")
                }
                conn = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = if (usePost) "POST" else "GET"
                    connectTimeout = 3500
                    readTimeout = 5000
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Android 14; Mobile)")
                    if (usePost) {
                        doOutput = true
                        setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8")
                    }
                }
                if (usePost) {
                    OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use {
                        it.write("q=$encoded")
                    }
                }
                if (conn.responseCode !in 200..299) {
                    Log.w(TAG, "Online GTX HTTP ${conn.responseCode}")
                    return@withContext null
                }
                val resp = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                parseGoogleGtxResponse(resp)
            } catch (e: Exception) {
                Log.w(TAG, "Online GTX fallback to offline ML Kit: ${e.message}")
                null
            } finally {
                conn?.disconnect()
            }
        }

    private suspend fun translateWithGeminiBatch(
        texts: List<String>,
        apiKey: String
    ): List<String>? = withContext(Dispatchers.IO) {
        if (texts.isEmpty()) return@withContext emptyList()
        var conn: HttpURLConnection? = null
        try {
            val endpoint = URL(
                "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.0-flash:generateContent?key=$apiKey"
            )
            conn = (endpoint.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 4500
                readTimeout = 7000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }

            val inputArray = JSONArray()
            texts.forEach { inputArray.put(it) }
            val prompt =
                "Translate each Japanese string in this JSON array into concise, natural English for a Japanese idol game/lyrics overlay. " +
                    "Return ONLY a JSON array of translated English strings with the exact same length (${texts.size}).\n" +
                    inputArray.toString()

            val body = JSONObject().apply {
                put("contents", JSONArray().put(
                    JSONObject().put("parts", JSONArray().put(JSONObject().put("text", prompt)))
                ))
                put("generationConfig", JSONObject().apply {
                    put("temperature", 0.2)
                    put("responseMimeType", "application/json")
                })
            }

            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
            if (conn.responseCode !in 200..299) {
                Log.w(TAG, "Gemini HTTP ${conn.responseCode}")
                return@withContext null
            }

            val respText = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val root = JSONObject(respText)
            val rawCandidate = root.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
                ?.trim()
                ?: return@withContext null

            val jsonText = rawCandidate
                .removePrefix("```json")
                .removePrefix("```")
                .removeSuffix("```")
                .trim()
            val arr = JSONArray(jsonText)
            if (arr.length() != texts.size) return@withContext null

            List(arr.length()) { i -> arr.optString(i, "").replace(Regex("\\s+"), " ").trim() }
        } catch (e: Exception) {
            Log.w(TAG, "Gemini batch fallback to offline ML Kit: ${e.message}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    /**
     * Translates a Japanese text block to English using the offline ML Kit model
     * (with an instant LRU cache and a graceful JMdict fallback if the model is still downloading).
     */
    suspend fun translateToEnglish(japaneseText: String): String {
        val clean = EnglishCoverStability.cleanOcrNoiseForTranslation(japaneseText)
        if (EnglishCoverStability.isTrivialNoise(clean)) return ""

        lookupQuickTranslation(clean)?.let { return it }

        val mlkKey = "mlk:$clean"
        translationCache[mlkKey]?.let { return it }

        if (!isModelDownloaded) {
            // Try fast status check first; if not yet downloaded, use dictionary gloss fallback
            if (!checkModelStatus()) {
                return fallbackGloss(clean)
            }
        }

        val translator = getTranslator()
        val translated = suspendCancellableCoroutine<String?> { cont ->
            translator.translate(clean)
                .addOnSuccessListener { result ->
                    if (cont.isActive) cont.resume(result?.trim())
                }
                .addOnFailureListener { e ->
                    Log.w(TAG, "Translation failed for block: ${e.message}")
                    if (cont.isActive) cont.resume(null)
                }
        }

        val cleanedTranslated = translated
            ?.replace(Regex("\\s+"), " ")
            ?.trim(' ', '"', '\'', '|', '｜')
            .orEmpty()
        val finalStr = normalizeEnglishCapitalization(cleanedTranslated).ifBlank { fallbackGloss(clean) }
        if (cleanedTranslated.isNotBlank()) {
            translationCache[mlkKey] = finalStr
        }
        return finalStr
    }

    /**
     * Lightweight offline fallback if user enables EN mode before downloading the neural model.
     */
    private fun fallbackGloss(text: String): String {
        val exact = OfflineDictionary.lookupWordEntry(text)?.english
            ?: OfflineDictionary.lookupNameEntry(text)?.english
        if (!exact.isNullOrBlank()) {
            return exact.substringBefore(';').trim()
        }
        return "(Downloading offline EN model...)"
    }
}
