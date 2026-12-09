package com.furigana.overlay

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * A persisted kanji vocabulary word discovered while playing.
 */
data class VocabEntry(
    val word: String,
    val reading: String,
    val english: String,
    val seenCount: Int,
    val firstSeenAt: Long,
    val lastSeenAt: Long,
    val mastered: Boolean
)

data class VocabStats(
    val total: Int,
    val learning: Int,
    val mastered: Int
)

data class DayActivity(
    val label: String,
    val count: Int,
    val isToday: Boolean
)

data class DashboardSummary(
    val totalWords: Int,
    val learningWords: Int,
    val masteredWords: Int,
    val totalEncounters: Int,
    val uniqueKanjiChars: Int,
    val seenToday: Int,
    val discoveredToday: Int,
    val weeklyActivity: List<DayActivity>,
    val focusWords: List<VocabEntry>,
    val jlptCounts: Map<String, Int> = emptyMap()
)

enum class VocabFilter { ALL, LEARNING, MASTERED }
enum class VocabSort { RECENT, MOST_SEEN }

/**
 * Lightweight local SQLite database storing every kanji word detected by FuriLens,
 * its hiragana reading, offline English definition, encounter stats, and learned status.
 */
class VocabDatabase private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_VOCAB (
                word TEXT PRIMARY KEY,
                reading TEXT NOT NULL,
                english TEXT NOT NULL,
                seen_count INTEGER NOT NULL DEFAULT 1,
                first_seen_at INTEGER NOT NULL,
                last_seen_at INTEGER NOT NULL,
                mastered INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_vocab_last_seen ON $TABLE_VOCAB(last_seen_at DESC)")
        db.execSQL("CREATE INDEX idx_vocab_seen_count ON $TABLE_VOCAB(seen_count DESC)")
        createCustomReadingsTable(db)
    }

    private fun createCustomReadingsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS $TABLE_CUSTOM_READINGS (
                word TEXT PRIMARY KEY,
                reading TEXT NOT NULL
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createCustomReadingsTable(db)
        }
    }

    /**
     * Inserts newly encountered words or increments seen_count & updates last_seen_at
     * inside a single fast SQLite transaction.
     */
    fun recordBatch(words: List<Triple<String, String, String>>, nowMs: Long = System.currentTimeMillis()) {
        if (words.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for ((word, reading, english) in words) {
                if (word.isBlank() || reading.isBlank()) continue
                val updated = db.rawQuery(
                    "SELECT seen_count, english FROM $TABLE_VOCAB WHERE word = ?",
                    arrayOf(word)
                ).use { c ->
                    if (c.moveToFirst()) {
                        val existingCount = c.getInt(0)
                        val existingEnglish = c.getString(1)
                        val cv = ContentValues().apply {
                            put("seen_count", existingCount + 1)
                            put("last_seen_at", nowMs)
                            if (existingEnglish.isBlank() && english.isNotBlank()) {
                                put("english", english)
                            }
                        }
                        db.update(TABLE_VOCAB, cv, "word = ?", arrayOf(word))
                        true
                    } else {
                        false
                    }
                }
                if (!updated) {
                    val cv = ContentValues().apply {
                        put("word", word)
                        put("reading", reading)
                        put("english", english)
                        put("seen_count", 1)
                        put("first_seen_at", nowMs)
                        put("last_seen_at", nowMs)
                        put("mastered", 0)
                    }
                    db.insertWithOnConflict(TABLE_VOCAB, null, cv, SQLiteDatabase.CONFLICT_IGNORE)
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun queryEntries(
        query: String = "",
        filter: VocabFilter = VocabFilter.ALL,
        sort: VocabSort = VocabSort.RECENT
    ): List<VocabEntry> {
        val db = readableDatabase
        val whereClauses = mutableListOf<String>()
        val args = mutableListOf<String>()

        when (filter) {
            VocabFilter.LEARNING -> whereClauses.add("mastered = 0")
            VocabFilter.MASTERED -> whereClauses.add("mastered = 1")
            VocabFilter.ALL -> {}
        }

        val trimmed = query.trim()
        val whereSql = if (whereClauses.isEmpty()) null else whereClauses.joinToString(" AND ")
        val orderSql = when (sort) {
            VocabSort.RECENT -> "last_seen_at DESC, seen_count DESC"
            VocabSort.MOST_SEEN -> "seen_count DESC, last_seen_at DESC"
        }

        val results = mutableListOf<VocabEntry>()
        db.query(
            TABLE_VOCAB,
            arrayOf("word", "reading", "english", "seen_count", "first_seen_at", "last_seen_at", "mastered"),
            whereSql,
            if (args.isEmpty()) null else args.toTypedArray(),
            null,
            null,
            orderSql
        ).use { c ->
            while (c.moveToNext()) {
                val entry = VocabEntry(
                    word = c.getString(0),
                    reading = c.getString(1),
                    english = c.getString(2),
                    seenCount = c.getInt(3),
                    firstSeenAt = c.getLong(4),
                    lastSeenAt = c.getLong(5),
                    mastered = c.getInt(6) != 0
                )
                if (trimmed.isEmpty() || RomajiConverter.matchesVocab(entry, trimmed)) {
                    results.add(entry)
                }
            }
        }
        return results
    }

    fun getStats(): VocabStats {
        val db = readableDatabase
        return db.rawQuery(
            "SELECT COUNT(*), SUM(CASE WHEN mastered = 1 THEN 1 ELSE 0 END) FROM $TABLE_VOCAB",
            null
        ).use { c ->
            if (c.moveToFirst()) {
                val total = c.getInt(0)
                val mastered = if (c.isNull(1)) 0 else c.getInt(1)
                VocabStats(total = total, learning = (total - mastered).coerceAtLeast(0), mastered = mastered)
            } else {
                VocabStats(0, 0, 0)
            }
        }
    }

    fun getDashboardSummary(): DashboardSummary {
        val db = readableDatabase
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val startOfTodayMs = cal.timeInMillis
        val dayMs = 24L * 60L * 60L * 1000L

        // Build 7 day buckets (6 days ago -> today)
        val dayFormatter = java.text.SimpleDateFormat("EEE", java.util.Locale.US)
        val bucketStarts = LongArray(7) { idx -> startOfTodayMs - (6 - idx) * dayMs }
        val bucketCounts = IntArray(7)

        var totalWords = 0
        var masteredWords = 0
        var totalEncounters = 0
        var seenToday = 0
        var discoveredToday = 0
        val uniqueKanji = HashSet<Char>()
        val jlptCounts = linkedMapOf("N5" to 0, "N4" to 0, "N3" to 0, "N2" to 0, "N1" to 0)

        db.query(
            TABLE_VOCAB,
            arrayOf("word", "seen_count", "first_seen_at", "last_seen_at", "mastered"),
            null, null, null, null, null
        ).use { c ->
            while (c.moveToNext()) {
                val word = c.getString(0)
                val seen = c.getInt(1)
                val firstSeen = c.getLong(2)
                val lastSeen = c.getLong(3)
                val mastered = c.getInt(4) != 0

                totalWords++
                if (mastered) masteredWords++
                totalEncounters += seen
                if (lastSeen >= startOfTodayMs) seenToday++
                if (firstSeen >= startOfTodayMs) discoveredToday++

                OfflineDictionary.lookupJlptLevel(word)?.let { lvl ->
                    jlptCounts[lvl] = (jlptCounts[lvl] ?: 0) + 1
                }

                for (ch in word) {
                    if (FuriganaAligner.isKanji(ch)) uniqueKanji.add(ch)
                }

                // Attribute word activity to its most recent seen day within the last 7 days
                if (lastSeen >= bucketStarts[0]) {
                    val idx = ((lastSeen - bucketStarts[0]) / dayMs).toInt().coerceIn(0, 6)
                    bucketCounts[idx]++
                }
            }
        }

        val weekly = (0 until 7).map { idx ->
            val label = dayFormatter.format(java.util.Date(bucketStarts[idx]))
            DayActivity(label = label, count = bucketCounts[idx], isToday = idx == 6)
        }

        // Top 5 high-frequency words still in "Learning" status (best next words to memorize!)
        val focusWords = mutableListOf<VocabEntry>()
        db.query(
            TABLE_VOCAB,
            arrayOf("word", "reading", "english", "seen_count", "first_seen_at", "last_seen_at", "mastered"),
            "mastered = 0",
            null,
            null,
            null,
            "seen_count DESC, last_seen_at DESC",
            "5"
        ).use { c ->
            while (c.moveToNext()) {
                focusWords.add(
                    VocabEntry(
                        word = c.getString(0),
                        reading = c.getString(1),
                        english = c.getString(2),
                        seenCount = c.getInt(3),
                        firstSeenAt = c.getLong(4),
                        lastSeenAt = c.getLong(5),
                        mastered = false
                    )
                )
            }
        }

        return DashboardSummary(
            totalWords = totalWords,
            learningWords = (totalWords - masteredWords).coerceAtLeast(0),
            masteredWords = masteredWords,
            totalEncounters = totalEncounters,
            uniqueKanjiChars = uniqueKanji.size,
            seenToday = seenToday,
            discoveredToday = discoveredToday,
            weeklyActivity = weekly,
            focusWords = focusWords,
            jlptCounts = jlptCounts
        )
    }

    fun setMastered(word: String, mastered: Boolean) {
        val cv = ContentValues().apply { put("mastered", if (mastered) 1 else 0) }
        writableDatabase.update(TABLE_VOCAB, cv, "word = ?", arrayOf(word))
        if (mastered) masteredWordsCache.add(word) else masteredWordsCache.remove(word)
    }

    fun markWordsMasteredBatch(words: Collection<String>) {
        if (words.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            val cv = ContentValues().apply { put("mastered", 1) }
            for (w in words) {
                db.update(TABLE_VOCAB, cv, "word = ?", arrayOf(w))
                masteredWordsCache.add(w)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun loadMasteredWordsIntoCache(): Set<String> {
        val set = HashSet<String>()
        readableDatabase.rawQuery(
            "SELECT word FROM $TABLE_VOCAB WHERE mastered = 1",
            null
        ).use { c ->
            while (c.moveToNext()) {
                set.add(c.getString(0))
            }
        }
        masteredWordsCache.clear()
        masteredWordsCache.addAll(set)
        return set
    }

    fun isWordMastered(word: String): Boolean {
        return readableDatabase.rawQuery(
            "SELECT mastered FROM $TABLE_VOCAB WHERE word = ?",
            arrayOf(word)
        ).use { c ->
            c.moveToFirst() && c.getInt(0) != 0
        }
    }

    fun deleteWord(word: String) {
        writableDatabase.delete(TABLE_VOCAB, "word = ?", arrayOf(word))
        masteredWordsCache.remove(word)
    }

    fun clearAll() {
        writableDatabase.delete(TABLE_VOCAB, null, null)
        masteredWordsCache.clear()
    }

    /**
     * Deletes 1-character unmastered OCR noise fragments (like stray 呼, 警, 未)
     * that are not real standalone dictionary words, while preserving learned words
     * and real 1-kanji words like 桜, 光, 銀.
     */
    fun deleteNoiseEntries(isKnownWord: (String) -> Boolean): Int {
        val db = writableDatabase
        val candidates = mutableListOf<String>()
        db.rawQuery(
            "SELECT word FROM $TABLE_VOCAB WHERE mastered = 0 AND length(word) = 1",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val w = c.getString(0)
                if (!isKnownWord(w)) {
                    candidates.add(w)
                }
            }
        }
        if (candidates.isEmpty()) return 0

        var deleted = 0
        db.beginTransaction()
        try {
            for (w in candidates) {
                deleted += db.delete(TABLE_VOCAB, "word = ?", arrayOf(w))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return deleted
    }

    /**
     * Loads all user-defined custom reading overrides into the fast in-memory cache.
     */
    fun loadCustomReadingsIntoCache(): Map<String, String> {
        val map = HashMap<String, String>()
        readableDatabase.query(TABLE_CUSTOM_READINGS, arrayOf("word", "reading"), null, null, null, null, null).use { c ->
            while (c.moveToNext()) {
                map[c.getString(0)] = c.getString(1)
            }
        }
        customReadingsCache.clear()
        customReadingsCache.putAll(map)
        return map
    }

    /**
     * Saves a custom reading override (e.g. 手毬 -> てまり) for future scans AND updates
     * the word's reading in vocab_entries if it already exists.
     */
    fun saveCustomReading(word: String, readingInput: String) {
        val cleanWord = word.trim()
        val cleanReading = FuriganaAligner.katakanaToHiragana(readingInput.trim())
        if (cleanWord.isEmpty() || cleanReading.isEmpty()) return

        val cv = ContentValues().apply {
            put("word", cleanWord)
            put("reading", cleanReading)
        }
        writableDatabase.insertWithOnConflict(TABLE_CUSTOM_READINGS, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        customReadingsCache[cleanWord] = cleanReading

        // Also update existing Word List row so the user sees the fix immediately
        val updateCv = ContentValues().apply { put("reading", cleanReading) }
        writableDatabase.update(TABLE_VOCAB, updateCv, "word = ?", arrayOf(cleanWord))
    }

    fun deleteCustomReading(word: String) {
        writableDatabase.delete(TABLE_CUSTOM_READINGS, "word = ?", arrayOf(word))
        customReadingsCache.remove(word)
    }

    fun buildCsvExport(): String {
        val entries = queryEntries(query = "", filter = VocabFilter.ALL, sort = VocabSort.MOST_SEEN)
        val sb = StringBuilder()
        sb.appendLine("Word,Reading,English,JLPT,SeenCount,Status")
        for (e in entries) {
            val jlpt = OfflineDictionary.lookupJlptLevel(e.word) ?: ""
            val status = if (e.mastered) "Learned" else "Learning"
            sb.append(csvEscape(e.word)).append(',')
            sb.append(csvEscape(e.reading)).append(',')
            sb.append(csvEscape(e.english)).append(',')
            sb.append(csvEscape(jlpt)).append(',')
            sb.append(e.seenCount).append(',')
            sb.appendLine(status)
        }
        return sb.toString()
    }

    private fun csvEscape(s: String): String {
        return if (s.contains(',') || s.contains('"') || s.contains('\n')) {
            "\"" + s.replace("\"", "\"\"") + "\""
        } else {
            s
        }
    }

    /**
     * Backfills any previously saved entries that have an empty English gloss
     * (and updates their reading to the canonical dictionary reading).
     */
    fun backfillMissingDefinitions(lookupFn: (word: String, fallbackReading: String) -> DictEntry): Int {
        val db = writableDatabase
        val toUpdate = mutableListOf<Pair<String, String>>()
        db.rawQuery(
            "SELECT word, reading FROM $TABLE_VOCAB WHERE english = '' OR english IS NULL",
            null
        ).use { c ->
            while (c.moveToNext()) {
                toUpdate.add(c.getString(0) to c.getString(1))
            }
        }
        if (toUpdate.isEmpty()) return 0

        var updatedCount = 0
        db.beginTransaction()
        try {
            for ((word, oldReading) in toUpdate) {
                val entry = lookupFn(word, oldReading)
                if (entry.english.isNotBlank()) {
                    val cv = ContentValues().apply {
                        put("english", entry.english)
                        if (entry.reading.isNotBlank()) {
                            put("reading", entry.reading)
                        }
                    }
                    db.update(TABLE_VOCAB, cv, "word = ?", arrayOf(word))
                    updatedCount++
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return updatedCount
    }

    companion object {
        private const val DB_NAME = "furilens_vocab.db"
        private const val DB_VERSION = 2
        private const val TABLE_VOCAB = "vocab_entries"
        private const val TABLE_CUSTOM_READINGS = "custom_readings"

        private val customReadingsCache = java.util.concurrent.ConcurrentHashMap<String, String>()
        private val masteredWordsCache: MutableSet<String> =
            java.util.concurrent.ConcurrentHashMap.newKeySet()

        fun getCachedCustomReading(word: String): String? = customReadingsCache[word]

        fun isWordMasteredCached(word: String): Boolean = masteredWordsCache.contains(word)

        @Volatile
        private var instance: VocabDatabase? = null

        fun getInstance(context: Context): VocabDatabase {
            return instance ?: synchronized(this) {
                instance ?: VocabDatabase(context).also { instance = it }
            }
        }
    }
}
