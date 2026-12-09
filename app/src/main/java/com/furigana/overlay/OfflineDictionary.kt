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

data class JlptKanjiInfo(
    val kanji: String,
    val level: String,
    val strokes: Int,
    val reading: String,
    val english: String
)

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
    private const val OLD_LOCAL_DB_NAME = "furilens_dict_v1.db"
    private const val LOCAL_DB_NAME = "furilens_dict_v2.db"

    private val MISSING_ENTRY = DictEntry("", "")
    private const val MISSING_STR = ""

    @Volatile
    private var db: SQLiteDatabase? = null
    private val loadLock = Any()

    private val wordCache = LruCache<String, DictEntry>(2_048)
    private val nameCache = LruCache<String, DictEntry>(1_024)
    private val kanjiCache = LruCache<String, DictEntry>(1_024)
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
                val oldFile = File(appContext.filesDir, OLD_LOCAL_DB_NAME)
                if (oldFile.exists()) {
                    oldFile.delete()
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

    fun getJlptKanjiChart(level: String): List<JlptKanjiInfo> {
        synchronized(jlptChartCache) {
            jlptChartCache[level]?.let { return it }
        }
        val database = db ?: return emptyList()
        val list = try {
            database.rawQuery(
                """
                SELECT j.ch, j.strokes, COALESCE(k.reading, ''), COALESCE(k.english, '')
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
                            english = c.getString(3)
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
     * Looks up a word by [baseForm], then [surface] across JMdict -> JMnedict -> KANJIDIC2.
     */
    fun lookup(baseForm: String, surface: String, fallbackReading: String): DictEntry {
        lookupWordEntry(baseForm)?.let { return it }
        if (surface != baseForm) {
            lookupWordEntry(surface)?.let { return it }
        }

        lookupNameEntry(baseForm)?.let { return it }
        if (surface != baseForm) {
            lookupNameEntry(surface)?.let { return it }
        }

        if (baseForm.length == 1) {
            lookupKanjiEntry(baseForm)?.let { entry ->
                val r = fallbackReading.ifBlank { entry.reading }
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
