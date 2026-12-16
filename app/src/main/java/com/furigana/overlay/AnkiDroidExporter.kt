package com.furigana.overlay

import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import androidx.core.content.ContextCompat

sealed class AnkiExportResult {
    data class ExportedToAnki(val deckName: String) : AnkiExportResult()
    data class CopiedTsvFallback(val message: String) : AnkiExportResult()
}

/**
 * 1-Tap AnkiDroid card exporter (Slice 2).
 * Uses AnkiDroid's public ContentProvider (`com.ichi2.anki.flashcards`) to add a card
 * directly to the "FuriLens" deck, falling back cleanly to an Anki-ready TSV clipboard copy
 * if AnkiDroid is not installed or permission has not been granted.
 */
object AnkiDroidExporter {

    private const val TAG = "FuriLensAnki"
    const val ANKI_PACKAGE = "com.ichi2.anki"
    const val ANKI_PERMISSION = "com.ichi2.anki.permission.READ_WRITE_DATABASE"
    const val TARGET_DECK_NAME = "FuriLens"

    private const val AUTHORITY = "com.ichi2.anki.flashcards"
    private fun uriDecks(): Uri = Uri.parse("content://$AUTHORITY/decks")
    private fun uriModels(): Uri = Uri.parse("content://$AUTHORITY/models")
    private fun uriNotes(): Uri = Uri.parse("content://$AUTHORITY/notes")

    data class AnkiCardPayload(
        val frontHtml: String,
        val backHtml: String,
        val tags: String,
        val tsvLine: String
    )

    fun buildPayload(
        word: String,
        reading: String,
        english: String,
        exampleSentence: String = "",
        jlptLevel: String? = null
    ): AnkiCardPayload {
        val cleanWord = word.trim()
        val cleanReading = reading.trim()
        val cleanEng = english.trim().ifBlank { "(No English gloss)" }
        val cleanSentence = exampleSentence.trim()
        val cleanJlpt = jlptLevel?.trim().orEmpty()

        val front = buildString {
            append(escapeHtml(cleanWord))
            if (cleanSentence.isNotEmpty()) {
                val highlighted = escapeHtml(cleanSentence)
                    .replace(escapeHtml(cleanWord), "<b>${escapeHtml(cleanWord)}</b>")
                append("<br><small>")
                append(highlighted)
                append("</small>")
            }
        }

        val back = buildString {
            if (cleanReading.isNotEmpty()) {
                append("<b>").append(escapeHtml(cleanReading)).append("</b>")
                if (cleanJlpt.isNotEmpty()) {
                    append(" [").append(escapeHtml(cleanJlpt)).append("]")
                }
                append("<br>")
            }
            append(escapeHtml(cleanEng))
        }

        val tags = buildString {
            append("FuriLens")
            if (cleanJlpt.isNotEmpty()) append(' ').append(cleanJlpt)
        }

        val tsvBack = buildString {
            if (cleanReading.isNotEmpty()) append(cleanReading).append(" — ")
            append(cleanEng)
            if (cleanSentence.isNotEmpty()) append(" | ").append(cleanSentence)
        }.replace('\t', ' ').replace('\n', ' ')

        val tsvLine = "${cleanWord.replace('\t', ' ')}\t$tsvBack\t$tags"
        return AnkiCardPayload(frontHtml = front, backHtml = back, tags = tags, tsvLine = tsvLine)
    }

    fun isAnkiDroidInstalled(context: Context): Boolean {
        return try {
            context.packageManager.getPackageInfo(ANKI_PACKAGE, 0)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun hasAnkiPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, ANKI_PERMISSION) == PackageManager.PERMISSION_GRANTED

    fun exportCard(
        context: Context,
        word: String,
        reading: String,
        english: String,
        exampleSentence: String = "",
        jlptLevel: String? = null
    ): AnkiExportResult {
        val payload = buildPayload(word, reading, english, exampleSentence, jlptLevel)

        if (!isAnkiDroidInstalled(context)) {
            copyToClipboard(context, payload.tsvLine)
            return AnkiExportResult.CopiedTsvFallback("AnkiDroid not installed — copied TSV card to clipboard")
        }

        if (!hasAnkiPermission(context)) {
            copyToClipboard(context, payload.tsvLine)
            return AnkiExportResult.CopiedTsvFallback("Grant AnkiDroid permission — copied card to clipboard")
        }

        return try {
            val resolver = context.contentResolver
            val deckId = findOrCreateDeckId(resolver, TARGET_DECK_NAME)
            val modelId = findBasicModelId(resolver)
            if (deckId == null || modelId == null) {
                copyToClipboard(context, payload.tsvLine)
                return AnkiExportResult.CopiedTsvFallback("AnkiDroid deck unavailable — copied card to clipboard")
            }

            // AnkiDroid stores note fields joined by ASCII unit separator 0x1F
            val fieldsJoined = "${payload.frontHtml}\u001F${payload.backHtml}"
            val noteValues = ContentValues().apply {
                put("mid", modelId)
                put("flds", fieldsJoined)
                put("tags", payload.tags)
            }
            val insertedNoteUri = resolver.insert(uriNotes(), noteValues)
            if (insertedNoteUri == null) {
                copyToClipboard(context, payload.tsvLine)
                return AnkiExportResult.CopiedTsvFallback("AnkiDroid rejected note — copied card to clipboard")
            }

            // Move created card(s) to target FuriLens deck when possible
            try {
                val cardsUri = Uri.withAppendedPath(insertedNoteUri, "cards")
                val moveCv = ContentValues().apply { put("deck_id", deckId) }
                resolver.update(cardsUri, moveCv, null, null)
            } catch (_: Exception) {
                // Card still exists in default deck if card-deck update is restricted
            }

            AnkiExportResult.ExportedToAnki(TARGET_DECK_NAME)
        } catch (e: Exception) {
            Log.w(TAG, "AnkiDroid export fallback: ${e.message}")
            copyToClipboard(context, payload.tsvLine)
            AnkiExportResult.CopiedTsvFallback("Copied Anki TSV card to clipboard")
        }
    }

    private fun findOrCreateDeckId(resolver: android.content.ContentResolver, deckName: String): Long? {
        resolver.query(uriDecks(), arrayOf("deck_id", "deck_name"), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val name = c.getString(1)
                if (name.equals(deckName, ignoreCase = true)) return id
            }
        }
        val cv = ContentValues().apply { put("deck_name", deckName) }
        val uri = resolver.insert(uriDecks(), cv) ?: return 1L
        return uri.lastPathSegment?.toLongOrNull() ?: 1L
    }

    private fun findBasicModelId(resolver: android.content.ContentResolver): Long? {
        var firstId: Long? = null
        resolver.query(uriModels(), arrayOf("_id", "name", "field_names"), null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val name = c.getString(1) ?: ""
                val fields = (c.getString(2) ?: "").split("\u001F")
                if (firstId == null) firstId = id
                if (name.equals("Basic", ignoreCase = true) && fields.size == 2) {
                    return id
                }
            }
        }
        return firstId
    }

    private fun copyToClipboard(context: Context, text: String) {
        try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("FuriLens Anki Card", text))
        } catch (_: Exception) {}
    }

    private fun escapeHtml(text: String): String =
        text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
}
