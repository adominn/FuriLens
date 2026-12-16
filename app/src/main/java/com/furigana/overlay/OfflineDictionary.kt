package com.furigana.overlay

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

data class DictEntry(
    val reading: String,
    val english: String
)

data class KanjiReadings(
    val onReadings: List<String>,
    val kunReadings: List<String>
) {
    val totalCount: Int get() = onReadings.size + kunReadings.size
}

data class JlptKanjiInfo(
    val kanji: String,
    val level: String,
    val strokes: Int,
    val reading: String,
    val english: String,
    val onReadings: List<String> = emptyList(),
    val kunReadings: List<String> = emptyList()
)

/**
 * Pure JVM-testable reading formatting & normalization helpers (no Android runtime dependencies).
 */
internal object KanjiReadingFormatter {
    fun splitReadingList(raw: String): List<String> {
        if (raw.isBlank()) return emptyList()
        return raw.split('、', ',')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    fun normalizeReadingForCompare(reading: String): String {
        val hira = FuriganaAligner.katakanaToHiragana(reading.trim())
        if (hira.isEmpty()) return ""
        val sb = StringBuilder(hira.length)
        for (ch in hira) {
            if (ch != '.' && ch != '-') {
                sb.append(ch)
            }
        }
        return sb.toString()
    }

    fun formatKanjiReadingsSummary(
        onReadings: List<String>,
        kunReadings: List<String>,
        primaryReading: String = "",
        showEvenIfOnlyPrimary: Boolean = false,
        maxOn: Int = 5,
        maxKun: Int = 6
    ): String {
        if (onReadings.isEmpty() && kunReadings.isEmpty()) return ""
        val normPrimary = normalizeReadingForCompare(primaryReading)
        if (!showEvenIfOnlyPrimary) {
            val total = onReadings.size + kunReadings.size
            val hasDifferentReading = (onReadings.asSequence() + kunReadings.asSequence())
                .any { normalizeReadingForCompare(it) != normPrimary }
            if (total < 2 && !hasDifferentReading) {
                return ""
            }
        }

        val parts = ArrayList<String>(2)
        if (onReadings.isNotEmpty()) {
            val shownOn = onReadings.take(maxOn).joinToString("、")
            val onSuffix = if (onReadings.size > maxOn) "…" else ""
            parts.add("On: $shownOn$onSuffix")
        }
        if (kunReadings.isNotEmpty()) {
            val shownKun = kunReadings.take(maxKun).joinToString("、")
            val kunSuffix = if (kunReadings.size > maxKun) "…" else ""
            parts.add("Kun: $shownKun$kunSuffix")
        }
        return parts.joinToString("  ·  ")
    }
}

/**
 * Low-memory, instant-startup offline Japanese dictionary backed by a pre-indexed
 * read-only SQLite asset (`furilens_dict.db` with WITHOUT ROWID B-trees) + hot LRU caches.
 *
 * Cuts heap RAM by ~80% compared to loading 450k+ rows into HashMaps so Android's
 * Low Memory Killer won't kill FuriLens during heavy 3D games like Gakumas.
 */
object OfflineDictionary {

    private const val TAG = "FuriLensDict"
    private const val ASSET_DB_NAME = "furilens_dict.db"
    private val LEGACY_LOCAL_DB_NAMES = listOf(
        "furilens_dict_v1.db",
        "furilens_dict_v2.db",
        "furilens_dict_v3.db"
    )
    private const val LOCAL_DB_NAME = "furilens_dict_v4.db"

    private val MISSING_ENTRY = DictEntry("", "")
    private val MISSING_KANJI_READINGS = KanjiReadings(emptyList(), emptyList())
    private const val MISSING_STR = ""

    @Volatile
    private var db: SQLiteDatabase? = null
    private val loadLock = Any()

    private val wordCache = LruCache<String, DictEntry>(2_048)
    private val wordSenseCache = LruCache<String, DictEntry>(2_048)
    private val nameCache = LruCache<String, DictEntry>(1_024)
    private val kanjiCache = LruCache<String, DictEntry>(1_024)
    private val kanjiReadingsCache = LruCache<String, KanjiReadings>(1_024)
    private val wordAltReadingsCache = LruCache<String, List<String>>(1_024)
    private val prefixCompoundsCache = LruCache<String, List<Triple<String, String, String>>>(1_024)
    private val jlptCache = LruCache<String, String>(2_048)
    private val jlptChartCache = LinkedHashMap<String, List<JlptKanjiInfo>>()

    val isLoaded: Boolean
        get() = db?.isOpen == true

    suspend fun ensureLoaded(context: Context): Unit = withContext(Dispatchers.IO) {
        if (isLoaded) return@withContext
        val appContext = context.applicationContext
        synchronized(loadLock) {
            if (isLoaded) return@synchronized
            try {
                for (legacyName in LEGACY_LOCAL_DB_NAMES) {
                    val oldFile = File(appContext.filesDir, legacyName)
                    if (oldFile.exists()) {
                        oldFile.delete()
                    }
                }
                val outFile = File(appContext.filesDir, LOCAL_DB_NAME)
                if (!outFile.exists() || outFile.length() < 1_000_000L) {
                    val tmpFile = File(appContext.filesDir, "$LOCAL_DB_NAME.tmp")
                    appContext.assets.open(ASSET_DB_NAME).use { input ->
                        FileOutputStream(tmpFile).use { output ->
                            input.copyTo(output, bufferSize = 65_536)
                        }
                    }
                    if (outFile.exists()) outFile.delete()
                    tmpFile.renameTo(outFile)
                    Log.i(TAG, "Installed offline SQLite dictionary: ${outFile.length() / 1024} KB")
                }
                db = SQLiteDatabase.openDatabase(
                    outFile.absolutePath,
                    null,
                    SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
                )
                Log.i(TAG, "Opened read-only SQLite dictionary (instant low-RAM mode)")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to open SQLite dictionary", e)
            }
        }
    }

    private fun queryThreeCol(
        table: String,
        keyCol: String,
        key: String,
        cache: LruCache<String, DictEntry>
    ): DictEntry? {
        val cached = cache.get(key)
        if (cached != null) return if (cached === MISSING_ENTRY) null else cached

        val database = db ?: return null
        val found = try {
            database.rawQuery(
                "SELECT reading, english FROM $table WHERE $keyCol = ? LIMIT 1",
                arrayOf(key)
            ).use { c ->
                if (c.moveToFirst()) DictEntry(c.getString(0), c.getString(1)) else null
            }
        } catch (_: Exception) {
            null
        }
        cache.put(key, found ?: MISSING_ENTRY)
        return found
    }

    fun lookupWordEntry(word: String): DictEntry? = queryThreeCol("words", "word", word, wordCache)

    /**
     * Ultra-fast B-tree range scan on `words(word PRIMARY KEY)` returning up to [limit] common
     * longer compounds starting with [prefix] (e.g. `音` -> `音楽`, `音声`).
     */
    fun findPrefixCompounds(prefix: String, limit: Int = 2): List<Triple<String, String, String>> {
        val clean = prefix.trim()
        if (clean.isEmpty()) return emptyList()
        prefixCompoundsCache.get(clean)?.let { return it }

        val database = db ?: return emptyList()
        val found = try {
            val candidates = ArrayList<Triple<String, String, String>>(12)
            database.rawQuery(
                "SELECT word, reading, english FROM words WHERE word > ? AND word < ? LIMIT 18",
                arrayOf(clean, "$clean\uFFFF")
            ).use { c ->
                while (c.moveToNext()) {
                    val w = c.getString(0)
                    val r = c.getString(1)
                    val e = c.getString(2)
                    if (w.length > clean.length && w.length <= clean.length + 4 && e.isNotBlank()) {
                        candidates.add(Triple(w, r, e))
                    }
                }
            }
            candidates.sortedBy { it.first.length }.take(limit)
        } catch (_: Exception) {
            emptyList()
        }
        prefixCompoundsCache.put(clean, found)
        return found
    }

    fun lookupWordSense(word: String, reading: String): DictEntry? {
        val cleanReading = FuriganaAligner.katakanaToHiragana(reading.trim())
        if (word.isBlank() || cleanReading.isBlank()) return null
        val cacheKey = "$word\u0000$cleanReading"
        val cached = wordSenseCache.get(cacheKey)
        if (cached != null) return if (cached === MISSING_ENTRY) null else cached

        val database = db ?: return null
        val found = try {
            database.rawQuery(
                "SELECT english FROM word_senses WHERE word = ? AND reading = ? LIMIT 1",
                arrayOf(word, cleanReading)
            ).use { c ->
                if (c.moveToFirst()) DictEntry(cleanReading, c.getString(0)) else null
            }
        } catch (_: Exception) {
            null
        }
        wordSenseCache.put(cacheKey, found ?: MISSING_ENTRY)
        return found
    }

    fun lookupNameEntry(word: String): DictEntry? = queryThreeCol("names", "word", word, nameCache)

    fun lookupKanjiEntry(ch: String): DictEntry? = queryThreeCol("kanji", "ch", ch, kanjiCache)

    fun lookupWordReading(word: String): String? = lookupWordEntry(word)?.reading

    fun lookupNameReading(word: String): String? = lookupNameEntry(word)?.reading

    fun lookupKanjiReading(ch: Char): String? = lookupKanjiEntry(ch.toString())?.reading

    fun isKnownWordOrName(word: String): Boolean =
        lookupWordEntry(word) != null || lookupNameEntry(word) != null

    fun lookupJlptLevel(word: String): String? {
        val cached = jlptCache.get(word)
        if (cached != null) return cached.ifEmpty { null }

        val database = db ?: return null
        val found = try {
            val fromWords = database.rawQuery(
                "SELECT level FROM jlpt WHERE word = ? LIMIT 1",
                arrayOf(word)
            ).use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
            if (fromWords != null || word.length != 1) {
                fromWords
            } else {
                database.rawQuery(
                    "SELECT level FROM jlpt_kanji WHERE ch = ? LIMIT 1",
                    arrayOf(word)
                ).use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }
        } catch (_: Exception) {
            null
        }
        jlptCache.put(word, found ?: MISSING_STR)
        return found
    }

    fun splitReadingList(raw: String): List<String> =
        KanjiReadingFormatter.splitReadingList(raw)

    fun normalizeReadingForCompare(reading: String): String =
        KanjiReadingFormatter.normalizeReadingForCompare(reading)

    fun lookupKanjiReadings(ch: String): KanjiReadings? {
        if (ch.length != 1) return null
        val cached = kanjiReadingsCache.get(ch)
        if (cached != null) return if (cached === MISSING_KANJI_READINGS) null else cached

        val database = db ?: return null
        val found = try {
            database.rawQuery(
                "SELECT COALESCE(on_readings, ''), COALESCE(kun_readings, '') FROM kanji WHERE ch = ? LIMIT 1",
                arrayOf(ch)
            ).use { c ->
                if (c.moveToFirst()) {
                    val onList = splitReadingList(c.getString(0))
                    val kunList = splitReadingList(c.getString(1))
                    if (onList.isEmpty() && kunList.isEmpty()) null else KanjiReadings(onList, kunList)
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
        kanjiReadingsCache.put(ch, found ?: MISSING_KANJI_READINGS)
        return found
    }

    fun lookupAlternateWordReadings(word: String, primaryReading: String): List<String> {
        if (word.isBlank()) return emptyList()
        val allReadings = wordAltReadingsCache.get(word) ?: run {
            val database = db ?: return emptyList()
            val queried = try {
                database.rawQuery(
                    "SELECT reading FROM word_senses WHERE word = ?",
                    arrayOf(word)
                ).use { c ->
                    val list = ArrayList<String>(4)
                    while (c.moveToNext()) {
                        val r = FuriganaAligner.katakanaToHiragana(c.getString(0).trim())
                        if (r.isNotEmpty() && r !in list) {
                            list.add(r)
                        }
                    }
                    list
                }
            } catch (_: Exception) {
                emptyList()
            }
            wordAltReadingsCache.put(word, queried)
            queried
        }

        val normPrimary = normalizeReadingForCompare(primaryReading)
        return allReadings
            .filter { normalizeReadingForCompare(it) != normPrimary }
            .distinct()
            .take(4)
    }

    fun formatKanjiReadingsSummary(
        onReadings: List<String>,
        kunReadings: List<String>,
        primaryReading: String = "",
        showEvenIfOnlyPrimary: Boolean = false,
        maxOn: Int = 5,
        maxKun: Int = 6
    ): String = KanjiReadingFormatter.formatKanjiReadingsSummary(
        onReadings = onReadings,
        kunReadings = kunReadings,
        primaryReading = primaryReading,
        showEvenIfOnlyPrimary = showEvenIfOnlyPrimary,
        maxOn = maxOn,
        maxKun = maxKun
    )

    fun formatOtherReadingsLine(word: String, primaryReading: String, maxKun: Int = 6): String {
        if (word.isBlank()) return ""
        if (word.length == 1 && FuriganaAligner.isKanji(word[0])) {
            val kr = lookupKanjiReadings(word) ?: return ""
            return formatKanjiReadingsSummary(
                onReadings = kr.onReadings,
                kunReadings = kr.kunReadings,
                primaryReading = primaryReading,
                showEvenIfOnlyPrimary = false,
                maxKun = maxKun
            )
        }
        val alts = lookupAlternateWordReadings(word, primaryReading)
        return if (alts.isNotEmpty()) "Also: ${alts.joinToString("、")}" else ""
    }

    fun getJlptKanjiChart(level: String): List<JlptKanjiInfo> {
        synchronized(jlptChartCache) {
            jlptChartCache[level]?.let { return it }
        }
        val database = db ?: return emptyList()
        val list = try {
            database.rawQuery(
                """
                SELECT j.ch, j.strokes, COALESCE(k.reading, ''), COALESCE(k.english, ''),
                       COALESCE(k.on_readings, ''), COALESCE(k.kun_readings, '')
                FROM jlpt_kanji j
                LEFT JOIN kanji k ON k.ch = j.ch
                WHERE j.level = ?
                ORDER BY j.sort_order ASC
                """.trimIndent(),
                arrayOf(level)
            ).use { c ->
                val result = ArrayList<JlptKanjiInfo>(c.count.coerceAtLeast(16))
                while (c.moveToNext()) {
                    result.add(
                        JlptKanjiInfo(
                            kanji = c.getString(0),
                            level = level,
                            strokes = c.getInt(1),
                            reading = c.getString(2),
                            english = c.getString(3),
                            onReadings = splitReadingList(c.getString(4)),
                            kunReadings = splitReadingList(c.getString(5))
                        )
                    )
                }
                result
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to query JLPT kanji chart for $level", e)
            emptyList()
        }
        if (list.isNotEmpty()) {
            synchronized(jlptChartCache) {
                jlptChartCache[level] = list
            }
        }
        return list
    }

    /**
     * Looks up a word by [baseForm], then [surface] across reading-specific word senses ->
     * JMdict default -> JMnedict -> KANJIDIC2, preserving contextual readings when provided.
     */
    fun lookup(baseForm: String, surface: String, fallbackReading: String): DictEntry {
        val cleanFallback = FuriganaAligner.katakanaToHiragana(fallbackReading.trim())

        if (cleanFallback.isNotEmpty()) {
            lookupWordSense(baseForm, cleanFallback)?.let { return it }
            if (surface != baseForm) {
                lookupWordSense(surface, cleanFallback)?.let { return it }
            }
        }

        lookupWordEntry(baseForm)?.let { entry ->
            if (cleanFallback.isNotEmpty() && cleanFallback != entry.reading && baseForm.length == 1) {
                lookupKanjiEntry(baseForm)?.let { kEntry ->
                    return DictEntry(cleanFallback, kEntry.english)
                }
            }
            val r = cleanFallback.ifEmpty { entry.reading }
            return DictEntry(r, entry.english)
        }
        if (surface != baseForm) {
            lookupWordEntry(surface)?.let { entry ->
                if (cleanFallback.isNotEmpty() && cleanFallback != entry.reading && surface.length == 1) {
                    lookupKanjiEntry(surface)?.let { kEntry ->
                        return DictEntry(cleanFallback, kEntry.english)
                    }
                }
                val r = cleanFallback.ifEmpty { entry.reading }
                return DictEntry(r, entry.english)
            }
        }

        lookupNameEntry(baseForm)?.let { entry ->
            val r = cleanFallback.ifEmpty { entry.reading }
            return DictEntry(r, entry.english)
        }
        if (surface != baseForm) {
            lookupNameEntry(surface)?.let { entry ->
                val r = cleanFallback.ifEmpty { entry.reading }
                return DictEntry(r, entry.english)
            }
        }

        if (baseForm.length == 1) {
            lookupKanjiEntry(baseForm)?.let { entry ->
                val r = cleanFallback.ifBlank { entry.reading }
                return DictEntry(r, entry.english)
            }
        }

        val parts = mutableListOf<String>()
        val seenChars = HashSet<Char>()
        for (ch in baseForm) {
            if (FuriganaAligner.isKanji(ch) && seenChars.add(ch)) {
                lookupKanjiEntry(ch.toString())?.let { kEntry ->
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

        return DictEntry(fallbackReading, "")
    }
}
