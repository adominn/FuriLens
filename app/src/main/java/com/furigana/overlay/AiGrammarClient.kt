package com.furigana.overlay

import com.furigana.overlay.SimpleJson.asString
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections

data class GrammarExplanation(
    val naturalEnglish: String,
    val nuance: String,
    val grammarNote: String
)

/**
 * Optional BYOK Gemini `✨ Explain` client for in-context Peek popup grammar/nuance breakdown (Slice 4).
 * Uses `SimpleJson` so response parsing is 100% JVM unit-testable with zero extra dependencies.
 */
object AiGrammarClient {

    private val explanationCache: MutableMap<String, GrammarExplanation> = Collections.synchronizedMap(
        object : LinkedHashMap<String, GrammarExplanation>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, GrammarExplanation>?): Boolean =
                size > 64
        }
    )

    internal fun parseExplanationJson(rawText: String): GrammarExplanation? {
        val cleaned = rawText.trim()
            .removePrefix("```json")
            .removePrefix("```JSON")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val obj = SimpleJson.parseObject(cleaned) ?: return null
        val naturalEn = obj["natural_en"].asString().ifBlank { obj["naturalEnglish"].asString() }.trim()
        val nuance = obj["nuance"].asString().trim()
        val grammar = obj["grammar"].asString().ifBlank { obj["grammarNote"].asString() }.trim()
        if (naturalEn.isBlank() && nuance.isBlank() && grammar.isBlank()) return null
        return GrammarExplanation(
            naturalEnglish = naturalEn,
            nuance = nuance,
            grammarNote = grammar
        )
    }

    suspend fun explainInContext(
        sentence: String,
        targetWord: String,
        targetReading: String,
        apiKey: String
    ): Result<GrammarExplanation> = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("NO_API_KEY"))
        }
        val cleanSentence = sentence.trim().ifBlank { targetWord.trim() }
        val cacheKey = "$cleanSentence|$targetWord"
        explanationCache[cacheKey]?.let { return@withContext Result.success(it) }

        val prompt = buildString {
            append("You are a Japanese tutor helping a player read a Japanese game/lyrics line.\n")
            append("Line: ").append(cleanSentence).append('\n')
            append("Focused word: ").append(targetWord)
            if (targetReading.isNotBlank()) append(" (").append(targetReading).append(')')
            append('\n')
            append("Return ONLY a concise JSON object with 3 short strings (max 18 words each, natural human English):\n")
            append("{\"natural_en\": \"natural idiomatic English translation of the line\", ")
            append("\"nuance\": \"tone/nuance in this scene\", ")
            append("\"grammar\": \"short key grammar or conjugation note for the focused word\"}")
        }

        val body = SimpleJson.stringify(
            linkedMapOf(
                "contents" to listOf(
                    linkedMapOf(
                        "role" to "user",
                        "parts" to listOf(linkedMapOf("text" to prompt))
                    )
                ),
                "generationConfig" to linkedMapOf(
                    "temperature" to 0.2,
                    "responseMimeType" to "application/json"
                )
            )
        )

        val models = listOf("gemini-3.5-flash-lite", "gemini-flash-lite-latest")
        var lastError: Exception = IllegalStateException("No Gemini model available")
        for (model in models) {
            var conn: HttpURLConnection? = null
            try {
                val endpoint = URL(
                    "https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent"
                )
                conn = (endpoint.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 5000
                    readTimeout = 10000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    setRequestProperty("x-goog-api-key", cleanKey)
                }

                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body) }
                val code = conn.responseCode
                if (code == 404) {
                    lastError = IllegalStateException("Gemini HTTP 404 ($model)")
                    continue
                }
                if (code !in 200..299) {
                    return@withContext Result.failure(IllegalStateException("Gemini HTTP $code"))
                }

                val respText = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val root = SimpleJson.parseObject(respText)
                    ?: return@withContext Result.failure(IllegalStateException("Malformed API response"))
                val candidates = root["candidates"] as? List<*>
                val firstCand = candidates?.firstOrNull() as? Map<*, *>
                val content = firstCand?.get("content") as? Map<*, *>
                val parts = content?.get("parts") as? List<*>
                var rawCandidate = ""
                if (parts != null) {
                    for (p in parts) {
                        val pm = p as? Map<*, *> ?: continue
                        if (pm["thought"] == true) continue
                        val txt = pm["text"].asString().trim()
                        if (txt.isNotEmpty()) rawCandidate = txt
                    }
                }

                val parsed = parseExplanationJson(rawCandidate)
                    ?: return@withContext Result.failure(IllegalStateException("Could not parse explanation JSON"))
                explanationCache[cacheKey] = parsed
                return@withContext Result.success(parsed)
            } catch (e: Exception) {
                lastError = e
                return@withContext Result.failure(e)
            } finally {
                conn?.disconnect()
            }
        }
        Result.failure(lastError)
    }
}
