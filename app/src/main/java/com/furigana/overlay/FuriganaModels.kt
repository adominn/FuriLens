package com.furigana.overlay

import android.graphics.RectF

/**
 * Pure Kotlin span representing a kanji segment inside a tokenized Japanese word.
 */
data class KanjiSpan(
    val startIndex: Int,
    val endExclusive: Int,
    val kanji: String,
    val reading: String
)

/**
 * A positioned furigana annotation in full-screen pixel coordinates,
 * along with the measured vertical clearance to neighboring OCR text lines
 * so rendering never covers adjacent lines of dialogue.
 */
data class FuriganaItem(
    val kanji: String,
    val reading: String,
    val bounds: RectF,
    val isVertical: Boolean,
    val clearanceAbove: Float = Float.MAX_VALUE,
    val clearanceBelow: Float = Float.MAX_VALUE,
    val lineId: Int = 0,
    val baseWord: String = kanji,
    val fullReading: String = reading,
    val isMastered: Boolean = false,
    val sourceSentence: String = ""
)

/**
 * Normalized Japanese kanji word detected during an OCR scan, ready for dictionary lookup & DB logging.
 */
data class DetectedWord(
    val baseForm: String,
    val surface: String,
    val surfaceReading: String,
    val sourceSentence: String = ""
)

data class BoxRegion(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val lineHeightPx: Float = (bottom - top).coerceAtLeast(0f)
) {
    val width: Float get() = (right - left).coerceAtLeast(0f)
    val height: Float get() = (bottom - top).coerceAtLeast(0f)
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
}

data class TextBlockRegion(
    val text: String,
    val bounds: RectF,
    val sourceLineHeightPx: Float = 0f
)

data class TranslatedBlock(
    val originalText: String,
    val translatedText: String,
    val bounds: RectF,
    val bgColor: Int = 0xFF0E1422.toInt(),
    val textColor: Int = 0xFFF8FAFC.toInt(),
    val sourceLineHeightPx: Float = 0f
)

data class ScanResult(
    val furiganaItems: List<FuriganaItem>,
    val detectedWords: List<DetectedWord>,
    val textBlocks: List<TextBlockRegion> = emptyList()
)
