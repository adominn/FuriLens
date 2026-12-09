package com.furigana.overlay

import android.util.Log
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.common.model.RemoteModelManager
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.TranslateRemoteModel
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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
        "愛嬌" to "Charm"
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

    fun lookupQuickTranslation(japaneseText: String): String? {
        val compact = japaneseText.replace(Regex("\\s+"), "").trim()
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
     * Translates a Japanese text block to English using the offline ML Kit model
     * (with an instant LRU cache and a graceful JMdict fallback if the model is still downloading).
     */
    suspend fun translateToEnglish(japaneseText: String): String {
        val clean = japaneseText.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return ""

        lookupQuickTranslation(clean)?.let { return it }

        translationCache[clean]?.let { return it }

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

        val finalStr = translated?.takeIf { it.isNotBlank() } ?: fallbackGloss(clean)
        if (translated != null && translated.isNotBlank()) {
            translationCache[clean] = finalStr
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
