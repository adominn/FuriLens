package com.furigana.overlay

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader

data class DictEntry(
    val reading: String,
    val english: String
)

/**
 * Fast, 100% offline Japanese dictionary stack backed by bundled TSV assets:
 * 1. JMdict (~227k kanji words -> reading + English gloss)
 * 2. JMnedict (~400k+ Japanese proper names -> surname/given/place readings)
 * 3. KANJIDIC2 (~10k single kanji fallback meanings & readings)
 * 4. JLPT N5-N1 level tags
 */
object OfflineDictionary {

    private const val TAG = "FuriLensDict"

    @Volatile
    private var wordMap: HashMap<String, DictEntry>? = null

    @Volatile
    private var nameMap: HashMap<String, DictEntry>? = null

    @Volatile
    private var kanjiMap: HashMap<String, DictEntry>? = null

    @Volatile
    private var jlptMap: HashMap<String, String>? = null

    private val loadLock = Any()

    val isLoaded: Boolean
        get() = !wordMap.isNullOrEmpty() && !kanjiMap.isNullOrEmpty()

    suspend fun ensureLoaded(context: Context): Unit = withContext(Dispatchers.IO) {
        if (isLoaded && !nameMap.isNullOrEmpty() && !jlptMap.isNullOrEmpty()) return@withContext
        val appContext = context.applicationContext
        synchronized(loadLock) {
            if (wordMap.isNullOrEmpty()) {
                wordMap = loadAssetTsv(appContext, "jmdict_compact.tsv", initialCapacity = 260_000)
                Log.i(TAG, "Loaded JMdict words: ${wordMap?.size ?: 0}")
            }
            if (kanjiMap.isNullOrEmpty()) {
                kanjiMap = loadAssetTsv(appContext, "kanjidic_compact.tsv", initialCapacity = 14_000)
                Log.i(TAG, "Loaded KANJIDIC2 entries: ${kanjiMap?.size ?: 0}")
            }
            if (nameMap.isNullOrEmpty()) {
                nameMap = loadAssetTsv(appContext, "jmnedict_compact.tsv", initialCapacity = 300_000)
                Log.i(TAG, "Loaded JMnedict names: ${nameMap?.size ?: 0}")
            }
            if (jlptMap.isNullOrEmpty()) {
                jlptMap = loadAssetTwoColTsv(appContext, "jlpt_levels.tsv", initialCapacity = 12_000)
                Log.i(TAG, "Loaded JLPT tags: ${jlptMap?.size ?: 0}")
            }
        }
    }

    internal fun parseTsvStream(input: InputStream, initialCapacity: Int): HashMap<String, DictEntry> {
        val map = HashMap<String, DictEntry>(initialCapacity)
        BufferedReader(InputStreamReader(input, Charsets.UTF_8), 65_536).use { reader ->
            var line = reader.readLine()
            while (line != null) {
                val tab1 = line.indexOf('\t')
                if (tab1 > 0) {
                    val tab2 = line.indexOf('\t', tab1 + 1)
                    if (tab2 > tab1) {
                        val key = line.substring(0, tab1)
                        val reading = line.substring(tab1 + 1, tab2)
                        val english = line.substring(tab2 + 1)
                        map[key] = DictEntry(reading, english)
                    }
                }
                line = reader.readLine()
            }
        }
        return map
    }

    internal fun parseTwoColTsvStream(input: InputStream, initialCapacity: Int): HashMap<String, String> {
        val map = HashMap<String, String>(initialCapacity)
        BufferedReader(InputStreamReader(input, Charsets.UTF_8), 32_768).use { reader ->
            var line = reader.readLine()
            while (line != null) {
                val tab = line.indexOf('\t')
                if (tab > 0 && tab + 1 < line.length) {
                    map[line.substring(0, tab)] = line.substring(tab + 1)
                }
                line = reader.readLine()
            }
        }
        return map
    }

    private fun loadAssetTsv(
        context: Context,
        assetName: String,
        initialCapacity: Int
    ): HashMap<String, DictEntry> {
        return try {
            context.assets.open(assetName).use { stream ->
                parseTsvStream(stream, initialCapacity)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load dictionary asset $assetName", e)
            HashMap()
        }
    }

    private fun loadAssetTwoColTsv(
        context: Context,
        assetName: String,
        initialCapacity: Int
    ): HashMap<String, String> {
        return try {
            context.assets.open(assetName).use { stream ->
                parseTwoColTsvStream(stream, initialCapacity)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load 2-col asset $assetName", e)
            HashMap()
        }
    }

    fun lookupWordReading(word: String): String? = wordMap?.get(word)?.reading

    fun lookupNameReading(word: String): String? = nameMap?.get(word)?.reading

    fun lookupKanjiReading(ch: Char): String? = kanjiMap?.get(ch.toString())?.reading

    fun lookupJlptLevel(word: String): String? = jlptMap?.get(word)

    /**
     * Looks up a word by [baseForm], then [surface] across JMdict -> JMnedict -> KANJIDIC2.
     */
    fun lookup(baseForm: String, surface: String, fallbackReading: String): DictEntry {
        val words = wordMap
        val names = nameMap
        val kanjis = kanjiMap

        if (words != null) {
            words[baseForm]?.let { return it }
            if (surface != baseForm) {
                words[surface]?.let { return it }
            }
        }

        if (names != null) {
            names[baseForm]?.let { return it }
            if (surface != baseForm) {
                names[surface]?.let { return it }
            }
        }

        // Single-kanji or compound kanji breakdown fallback via KANJIDIC2
        if (kanjis != null) {
            if (baseForm.length == 1) {
                kanjis[baseForm]?.let { entry ->
                    val r = fallbackReading.ifBlank { entry.reading }
                    return DictEntry(r, entry.english)
                }
            }

            val parts = mutableListOf<String>()
            val seenChars = HashSet<Char>()
            for (ch in baseForm) {
                if (FuriganaAligner.isKanji(ch) && seenChars.add(ch)) {
                    kanjis[ch.toString()]?.let { kEntry ->
                        val firstMeaning = kEntry.english.substringBefore(';').trim()
                        if (firstMeaning.isNotEmpty()) {
                            parts.add("$ch:$firstMeaning")
                        }
                    }
                }
            }
            if (parts.isNotEmpty()) {
                return DictEntry(fallbackReading, parts.joinToString(" · "))
            }
        }

        return DictEntry(fallbackReading, "")
    }
}
