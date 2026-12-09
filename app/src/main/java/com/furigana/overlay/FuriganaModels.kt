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
    val fullReading: String = reading
)

/**
 * Normalized Japanese kanji word detected during an OCR scan, ready for dictionary lookup & DB logging.
 */
data class DetectedWord(
    val baseForm: String,
    val surface: String,
    val surfaceReading: String
)

data class TextBlockRegion(
    val text: String,
    val bounds: RectF
)

data class TranslatedBlock(
    val originalText: String,
    val translatedText: String,
    val bounds: RectF
)

data class ScanResult(
    val furiganaItems: List<FuriganaItem>,
    val detectedWords: List<DetectedWord>,
    val textBlocks: List<TextBlockRegion> = emptyList()
)
