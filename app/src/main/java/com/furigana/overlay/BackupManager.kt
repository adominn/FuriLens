package com.furigana.overlay

import com.furigana.overlay.SimpleJson.asBoolean
import com.furigana.overlay.SimpleJson.asInt
import com.furigana.overlay.SimpleJson.asLong
import com.furigana.overlay.SimpleJson.asString

data class BackupVocabItem(
    val word: String,
    val reading: String,
    val english: String,
    val seenCount: Int,
    val firstSeenAt: Long,
    val lastSeenAt: Long,
    val mastered: Boolean,
    val masteredAt: Long,
    val quizCorrectStreak: Int,
    val quizWrongCount: Int,
    val srsStage: Int,
    val nextReviewAt: Long,
    val exampleSentence: String
)

data class BackupFolderItem(
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val words: List<String>
)

data class BackupSnapshot(
    val version: Int = FORMAT_VERSION,
    val exportedAt: Long = System.currentTimeMillis(),
    val vocab: List<BackupVocabItem>,
    val customReadings: Map<String, String>,
    val quizHistory: List<QuizHistoryEntry>,
    val folders: List<BackupFolderItem> = emptyList()
) {
    companion object {
        const val FORMAT_TAG = "furilens_backup"
        const val FORMAT_VERSION = 2
    }
}

data class BackupRestoreStats(
    val vocabRestored: Int,
    val customReadingsRestored: Int,
    val historyRestored: Int,
    val foldersRestored: Int = 0
)

/**
 * Pure-Kotlin JSON Backup & Restore serializer for Android Storage Access Framework (SAF).
 * Preserves vocabulary, SRS stages, mined example sentences, custom readings, and quiz history.
 */
object BackupManager {

    fun serialize(snapshot: BackupSnapshot): String {
        val vocabList = snapshot.vocab.map { v ->
            linkedMapOf<String, Any?>(
                "word" to v.word,
                "reading" to v.reading,
                "english" to v.english,
                "seenCount" to v.seenCount,
                "firstSeenAt" to v.firstSeenAt,
                "lastSeenAt" to v.lastSeenAt,
                "mastered" to v.mastered,
                "masteredAt" to v.masteredAt,
                "quizCorrectStreak" to v.quizCorrectStreak,
                "quizWrongCount" to v.quizWrongCount,
                "srsStage" to v.srsStage,
                "nextReviewAt" to v.nextReviewAt,
                "exampleSentence" to v.exampleSentence
            )
        }
        val customList = snapshot.customReadings.entries.sortedBy { it.key }.map { (w, r) ->
            linkedMapOf<String, Any?>("word" to w, "reading" to r)
        }
        val historyList = snapshot.quizHistory.map { h ->
            linkedMapOf<String, Any?>(
                "completedAt" to h.completedAt,
                "pool" to h.pool,
                "jlptFilter" to h.jlptFilter,
                "mode" to h.mode,
                "score" to h.score,
                "total" to h.total,
                "bestStreak" to h.bestStreak,
                "wordsGraduated" to h.wordsGraduated
            )
        }
        val folderList = snapshot.folders.map { f ->
            linkedMapOf<String, Any?>(
                "name" to f.name,
                "createdAt" to f.createdAt,
                "updatedAt" to f.updatedAt,
                "words" to f.words
            )
        }
        val root = linkedMapOf<String, Any?>(
            "format" to BackupSnapshot.FORMAT_TAG,
            "version" to snapshot.version,
            "exportedAt" to snapshot.exportedAt,
            "vocab" to vocabList,
            "customReadings" to customList,
            "quizHistory" to historyList,
            "folders" to folderList
        )
        return SimpleJson.stringify(root)
    }

    @Suppress("UNCHECKED_CAST")
    fun deserialize(json: String): BackupSnapshot? {
        val root = SimpleJson.parseObject(json) ?: return null
        val format = root["format"].asString()
        if (format != BackupSnapshot.FORMAT_TAG) return null

        val version = root["version"].asInt(1)
        val exportedAt = root["exportedAt"].asLong(0L)

        val rawVocab = root["vocab"] as? List<*> ?: emptyList<Any?>()
        val vocab = rawVocab.mapNotNull { item ->
            val m = item as? Map<String, Any?> ?: return@mapNotNull null
            val word = m["word"].asString().trim()
            val reading = m["reading"].asString().trim()
            if (word.isEmpty() || reading.isEmpty()) return@mapNotNull null
            BackupVocabItem(
                word = word,
                reading = reading,
                english = m["english"].asString(),
                seenCount = m["seenCount"].asInt(1).coerceAtLeast(1),
                firstSeenAt = m["firstSeenAt"].asLong(0L),
                lastSeenAt = m["lastSeenAt"].asLong(0L),
                mastered = m["mastered"].asBoolean(false),
                masteredAt = m["masteredAt"].asLong(0L),
                quizCorrectStreak = m["quizCorrectStreak"].asInt(0).coerceAtLeast(0),
                quizWrongCount = m["quizWrongCount"].asInt(0).coerceAtLeast(0),
                srsStage = m["srsStage"].asInt(0).coerceIn(0, SrsScheduler.MAX_STAGE),
                nextReviewAt = m["nextReviewAt"].asLong(0L).coerceAtLeast(0L),
                exampleSentence = m["exampleSentence"].asString()
            )
        }

        val customReadings = LinkedHashMap<String, String>()
        when (val rawCustom = root["customReadings"]) {
            is List<*> -> {
                for (item in rawCustom) {
                    val m = item as? Map<String, Any?> ?: continue
                    val w = m["word"].asString().trim()
                    val r = m["reading"].asString().trim()
                    if (w.isNotEmpty() && r.isNotEmpty()) customReadings[w] = r
                }
            }
            is Map<*, *> -> {
                for ((k, v) in rawCustom) {
                    val w = k.toString().trim()
                    val r = v.asString().trim()
                    if (w.isNotEmpty() && r.isNotEmpty()) customReadings[w] = r
                }
            }
        }

        val rawHistory = root["quizHistory"] as? List<*> ?: emptyList<Any?>()
        val history = rawHistory.mapNotNull { item ->
            val m = item as? Map<String, Any?> ?: return@mapNotNull null
            val total = m["total"].asInt(0)
            if (total <= 0) return@mapNotNull null
            QuizHistoryEntry(
                id = 0L,
                completedAt = m["completedAt"].asLong(0L),
                pool = m["pool"].asString("Learning"),
                jlptFilter = m["jlptFilter"].asString("All"),
                mode = m["mode"].asString("Reading"),
                score = m["score"].asInt(0).coerceIn(0, total),
                total = total,
                bestStreak = m["bestStreak"].asInt(0).coerceAtLeast(0),
                wordsGraduated = m["wordsGraduated"].asInt(0).coerceAtLeast(0)
            )
        }

        val rawFolders = root["folders"] as? List<*> ?: emptyList<Any?>()
        val folders = rawFolders.mapNotNull { item ->
            val m = item as? Map<String, Any?> ?: return@mapNotNull null
            val name = m["name"].asString().trim()
            if (name.isEmpty()) return@mapNotNull null
            val words = (m["words"] as? List<*> ?: emptyList<Any?>())
                .map { it.asString().trim() }
                .filter { it.isNotEmpty() }
                .distinct()
            BackupFolderItem(
                name = name,
                createdAt = m["createdAt"].asLong(0L),
                updatedAt = m["updatedAt"].asLong(0L),
                words = words
            )
        }

        return BackupSnapshot(
            version = version,
            exportedAt = exportedAt,
            vocab = vocab,
            customReadings = customReadings,
            quizHistory = history,
            folders = folders
        )
    }
}
