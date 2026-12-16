package com.furigana.overlay

import android.graphics.Bitmap
import android.graphics.RectF
import com.atilika.kuromoji.ipadic.Tokenizer
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.japanese.JapaneseTextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Offline Japanese OCR (ML Kit Japanese v2) + Morphological Furigana Engine (Kuromoji IPADIC).
 * Thread-safe singleton for Kuromoji dictionary reuse across the app lifecycle.
 */
object FuriganaEngine {

    @Volatile
    private var tokenizerInstance: Tokenizer? = null
    private val tokenizerLock = Any()

    @Volatile
    private var recognizerInstance: TextRecognizer? = null

    val isDictionaryLoaded: Boolean
        get() = tokenizerInstance != null

    /**
     * Loads the Kuromoji IPADIC dictionary off the main thread so the first scan is fast.
     */
    suspend fun warmUp(): Unit = withContext(Dispatchers.Default) {
        getTokenizer()
        getRecognizer()
    }

    private fun getTokenizer(): Tokenizer {
        tokenizerInstance?.let { return it }
        synchronized(tokenizerLock) {
            tokenizerInstance?.let { return it }
            return Tokenizer().also { tokenizerInstance = it }
        }
    }

    internal fun tokenizeSentence(sentence: String): List<com.atilika.kuromoji.ipadic.Token> {
        val clean = sentence.trim()
        if (clean.isEmpty()) return emptyList()
        return getTokenizer().tokenize(clean)
    }

    private fun getRecognizer(): TextRecognizer {
        recognizerInstance?.let { return it }
        synchronized(tokenizerLock) {
            recognizerInstance?.let { return it }
            val opts = JapaneseTextRecognizerOptions.Builder().build()
            return TextRecognition.getClient(opts).also { recognizerInstance = it }
        }
    }

    /**
     * Runs offline Japanese OCR on [bitmap] and maps every detected kanji span
     * to its hiragana furigana and exact screen-space bounding rectangle.
     *
     * @param scaleX Factor to convert bitmap X coordinates to display screen X coordinates.
     * @param scaleY Factor to convert bitmap Y coordinates to display screen Y coordinates.
     */
    suspend fun analyzeBitmap(
        bitmap: Bitmap,
        scaleX: Float,
        scaleY: Float,
        excludeRects: List<RectF> = emptyList(),
        offsetX: Float = 0f,
        offsetY: Float = 0f,
        ignoreTopPx: Float = 0f
    ): ScanResult = withContext(Dispatchers.Default) {
        val visionText = recognizeText(bitmap)
        val tokenizer = getTokenizer()

        // Filter out any OCR lines that belong to our own currently drawn furigana pills
        // and compute TIGHT symbol-level bounding boxes (not padded line.boundingBox)
        // so inter-line gap clearance reflects real ink whitespace!
        val validLines = mutableListOf<Pair<Text.Line, List<Text.Symbol>>>()
        val allLineBoxes = mutableListOf<RectF>()
        val rawLineRegions = mutableListOf<BoxRegion>()
        for (block in visionText.textBlocks) {
            for (line in block.lines) {
                val lineSymbols = mutableListOf<Text.Symbol>()
                for (element in line.elements) {
                    for (symbol in element.symbols) {
                        if (symbol.text.isNotEmpty() && !symbol.text[0].isWhitespace()) {
                            lineSymbols.add(symbol)
                        }
                    }
                }
                val tightBox = computeUnionRect(lineSymbols, 0, lineSymbols.size, scaleX, scaleY, offsetX, offsetY)
                    ?: line.boundingBox?.let { b ->
                        RectF(
                            b.left * scaleX + offsetX,
                            b.top * scaleY + offsetY,
                            b.right * scaleX + offsetX,
                            b.bottom * scaleY + offsetY
                        )
                    }

                if (tightBox != null) {
                    if (ignoreTopPx > 0f &&
                        (tightBox.bottom <= ignoreTopPx || tightBox.top < ignoreTopPx * 0.85f)
                    ) {
                        continue
                    }
                    if (isOwnOverlayArtifact(tightBox, excludeRects)) {
                        continue
                    }
                    // Check character thickness (shorter side), NOT height alone — tall vertical
                    // Japanese columns like 脆弱性 / 謳って / 虚像 can easily exceed 500px in height!
                    val thickness = minOf(tightBox.width(), tightBox.height())
                    if (thickness < 8f || thickness > 360f) {
                        continue
                    }
                    allLineBoxes.add(tightBox)
                    val lineTxt = line.text.trim()
                    if (lineTxt.isNotEmpty()) {
                        val isVerticalLine = detectVerticalLine(line, lineSymbols)
                        if (!isVerticalLine && lineSymbols.isNotEmpty()) {
                            val symBoxes = ArrayList<BoxRegion>(lineSymbols.size)
                            for (sym in lineSymbols) {
                                val sb = sym.boundingBox ?: continue
                                val st = sym.text
                                if (st.isEmpty() || st[0].isWhitespace()) continue
                                symBoxes.add(
                                    BoxRegion(
                                        text = st,
                                        left = sb.left * scaleX + offsetX,
                                        top = sb.top * scaleY + offsetY,
                                        right = sb.right * scaleX + offsetX,
                                        bottom = sb.bottom * scaleY + offsetY
                                    )
                                )
                            }
                            val splitSegments = splitLineByHorizontalGaps(symBoxes)
                            if (splitSegments.isNotEmpty()) {
                                rawLineRegions.addAll(splitSegments)
                            } else {
                                rawLineRegions.add(
                                    BoxRegion(
                                        text = lineTxt,
                                        left = tightBox.left,
                                        top = tightBox.top,
                                        right = tightBox.right,
                                        bottom = tightBox.bottom
                                    )
                                )
                            }
                        } else {
                            rawLineRegions.add(
                                BoxRegion(
                                    text = lineTxt,
                                    left = tightBox.left,
                                    top = tightBox.top,
                                    right = tightBox.right,
                                    bottom = tightBox.bottom
                                )
                            )
                        }
                    }
                }
                validLines.add(Pair(line, lineSymbols))
            }
        }

        val blockRegions = mergeTextRegions(rawLineRegions).map { r ->
            TextBlockRegion(
                text = r.text,
                bounds = RectF(r.left, r.top, r.right, r.bottom),
                sourceLineHeightPx = r.lineHeightPx
            )
        }

        val items = mutableListOf<FuriganaItem>()
        val words = LinkedHashMap<String, DetectedWord>()
        for ((lineIdx, pair) in validLines.withIndex()) {
            extractLineFurigana(
                pair.first,
                lineIdx,
                tokenizer,
                scaleX,
                scaleY,
                offsetX,
                offsetY,
                allLineBoxes,
                items,
                words
            )
        }
        ScanResult(items, words.values.toList(), blockRegions)
    }

    internal fun containsJapanese(text: String): Boolean {
        for (ch in text) {
            if (FuriganaAligner.isKanji(ch) || ch in '\u3040'..'\u309F' || ch in '\u30A0'..'\u30FF') {
                return true
            }
        }
        return false
    }

    private val NUMERIC_OR_VALUE_REGEX = Regex("^[0-9０-９.,/%+:〜\\-]+$")

    /**
     * Splits a single horizontal OCR line into distinct parts whenever there is a large
     * horizontal gap (e.g., separate buttons on the same bottom bar: [アーカイブ] [衣装設定] [ランキング]),
     * while keeping continuous lyric or dialogue lines whole.
     */
    internal fun splitLineByHorizontalGaps(symbols: List<BoxRegion>): List<BoxRegion> {
        val clean = symbols
            .filter { it.text.isNotBlank() && it.width > 0f && it.height > 0f }
            .sortedBy { it.left }
        if (clean.isEmpty()) return emptyList()

        val heights = clean.map { it.height }.sorted()
        val charH = heights[heights.size / 2].coerceAtLeast(8f)
        val gapThreshold = charH * 1.15f

        val segments = ArrayList<BoxRegion>()
        var curText = StringBuilder(clean[0].text)
        var curLeft = clean[0].left
        var curTop = clean[0].top
        var curRight = clean[0].right
        var curBottom = clean[0].bottom

        for (i in 1 until clean.size) {
            val s = clean[i]
            val gap = s.left - curRight
            if (gap > gapThreshold) {
                segments.add(BoxRegion(curText.toString(), curLeft, curTop, curRight, curBottom))
                curText = StringBuilder(s.text)
                curLeft = s.left
                curTop = s.top
                curRight = s.right
                curBottom = s.bottom
            } else {
                curText.append(s.text)
                curLeft = minOf(curLeft, s.left)
                curTop = minOf(curTop, s.top)
                curRight = maxOf(curRight, s.right)
                curBottom = maxOf(curBottom, s.bottom)
            }
        }
        segments.add(BoxRegion(curText.toString(), curLeft, curTop, curRight, curBottom))
        return segments
    }

    /**
     * Merges adjacent OCR line/block fragments belonging to the same UI label or dialogue box
     * (e.g. stacked headers like プロデュース + 完了, or same-line splits like あと + 120),
     * then drops regions containing no Japanese text.
     */
    internal fun mergeTextRegions(regions: List<BoxRegion>): List<BoxRegion> {
        if (regions.isEmpty()) return emptyList()
        val working = regions
            .filter { it.text.isNotBlank() && it.width > 0f && it.height > 0f }
            .sortedWith(compareBy<BoxRegion> { it.top }.thenBy { it.left })
            .toMutableList()

        var changed = true
        while (changed && working.size > 1) {
            changed = false
            var i = 0
            while (i < working.size) {
                var j = i + 1
                while (j < working.size) {
                    val merged = tryMergePair(working[i], working[j])
                    if (merged != null) {
                        working[i] = merged
                        working.removeAt(j)
                        changed = true
                    } else {
                        j++
                    }
                }
                i++
            }
        }

        return working
            .filter { containsJapanese(it.text) }
            .sortedWith(compareBy<BoxRegion> { it.top }.thenBy { it.left })
    }

    private fun tryMergePair(a: BoxRegion, b: BoxRegion): BoxRegion? {
        val vOverlap = minOf(a.bottom, b.bottom) - maxOf(a.top, b.top)
        val minH = minOf(a.height, b.height).coerceAtLeast(1f)
        val maxH = maxOf(a.height, b.height).coerceAtLeast(1f)
        val hGap = if (a.left <= b.left) b.left - a.right else a.left - b.right

        // 1. Same-line horizontal merge (e.g. あと + 120) — keep distant row buttons separate
        if (vOverlap >= minH * 0.5f && hGap <= maxH * 0.55f && hGap >= -maxH * 0.35f && (minH / maxH) >= 0.72f) {
            val aHasJp = containsJapanese(a.text)
            val bHasJp = containsJapanese(b.text)
            val bothJp = aHasJp && bHasJp
            val oneJpOneNumeric = (aHasJp && NUMERIC_OR_VALUE_REGEX.matches(b.text.trim())) ||
                (bHasJp && NUMERIC_OR_VALUE_REGEX.matches(a.text.trim()))
            if (bothJp || oneJpOneNumeric) {
                val (first, second) = if (a.left <= b.left) a to b else b to a
                return BoxRegion(
                    text = first.text + second.text,
                    left = minOf(a.left, b.left),
                    top = minOf(a.top, b.top),
                    right = maxOf(a.right, b.right),
                    bottom = maxOf(a.bottom, b.bottom),
                    lineHeightPx = maxOf(a.lineHeightPx, b.lineHeightPx)
                )
            }
        }

        // 2. Multi-line vertical merge (e.g. プロデュース + 完了, or wrapped dialogue lines)
        val aIsVerticalCol = a.height > a.width * 2.2f
        val bIsVerticalCol = b.height > b.width * 2.2f
        if (!aIsVerticalCol && !bIsVerticalCol && containsJapanese(a.text) && containsJapanese(b.text)) {
            val hOverlap = minOf(a.right, b.right) - maxOf(a.left, b.left)
            val minW = minOf(a.width, b.width).coerceAtLeast(1f)
            val vGap = if (a.centerY <= b.centerY) b.top - a.bottom else a.top - b.bottom
            if (hOverlap >= minW * 0.35f && vGap <= minH * 0.65f && vGap >= -minH * 0.4f && (minH / maxH) >= 0.68f) {
                val (upper, lower) = if (a.top <= b.top) a to b else b to a
                return BoxRegion(
                    text = upper.text + lower.text,
                    left = minOf(a.left, b.left),
                    top = minOf(a.top, b.top),
                    right = maxOf(a.right, b.right),
                    bottom = maxOf(a.bottom, b.bottom),
                    lineHeightPx = (a.lineHeightPx + b.lineHeightPx) * 0.5f
                )
            }
        }

        return null
    }

    private fun isOwnOverlayArtifact(box: RectF, excludeRects: List<RectF>): Boolean {
        if (excludeRects.isEmpty()) return false
        val boxArea = (box.width() * box.height()).coerceAtLeast(1f)
        for (pill in excludeRects) {
            // Inflate pill slightly to account for OCR padding around dark rounded backdrop
            val padX = 6f
            val padY = 6f
            val left = maxOf(box.left, pill.left - padX)
            val top = maxOf(box.top, pill.top - padY)
            val right = minOf(box.right, pill.right + padX)
            val bottom = minOf(box.bottom, pill.bottom + padY)
            if (right > left && bottom > top) {
                val interArea = (right - left) * (bottom - top)
                if (interArea / boxArea >= 0.35f) return true
            }
        }
        return false
    }

    private suspend fun recognizeText(bitmap: Bitmap): Text {
        val recognizer = getRecognizer()
        val image = InputImage.fromBitmap(bitmap, 0)
        return suspendCancellableCoroutine { cont ->
            recognizer.process(image)
                .addOnSuccessListener { result ->
                    if (cont.isActive) cont.resume(result)
                }
                .addOnFailureListener { ex ->
                    if (cont.isActive) cont.resumeWithException(ex)
                }
        }
    }

    private fun extractLineFurigana(
        line: Text.Line,
        lineId: Int,
        tokenizer: Tokenizer,
        scaleX: Float,
        scaleY: Float,
        offsetX: Float,
        offsetY: Float,
        allLineBoxes: List<RectF>,
        out: MutableList<FuriganaItem>,
        outWords: MutableMap<String, DetectedWord>
    ) {
        // Flatten ML Kit symbols (character-level boxes) preserving exact string index mapping
        val symbols = mutableListOf<Text.Symbol>()
        val textBuilder = StringBuilder()

        for (element in line.elements) {
            for (symbol in element.symbols) {
                val t = symbol.text
                if (t.isNotEmpty() && !t[0].isWhitespace()) {
                    for (ch in t) {
                        symbols.add(symbol)
                        textBuilder.append(ch)
                    }
                }
            }
        }

        val joined = textBuilder.toString()
        if (joined.isEmpty() || !FuriganaAligner.containsKanji(joined)) return

        val isVertical = detectVerticalLine(line, symbols)
        val rawTokens = tokenizer.tokenize(joined)

        val morphTokens = mutableListOf<MorphToken>()
        var cursor = 0
        for (token in rawTokens) {
            val surface = token.surface
            if (surface.isEmpty()) continue
            val tokenStart = joined.indexOf(surface, cursor)
            if (tokenStart < 0) continue
            cursor = tokenStart + surface.length
            morphTokens.add(MorphToken(surface, token.reading, token.baseForm, tokenStart))
        }

        val mergedTokens = CompoundMerger.mergeTokens(
            tokens = morphTokens,
            dictReadingLookup = { OfflineDictionary.lookupWordReading(it) },
            kanjiReadingLookup = { OfflineDictionary.lookupKanjiReading(it) },
            nameReadingLookup = { OfflineDictionary.lookupNameReading(it) },
            customReadingLookup = { VocabDatabase.getCachedCustomReading(it) }
        )

        val minedSentence = joined.trim().take(80)
        for (tok in mergedTokens) {
            val spans = FuriganaAligner.alignToken(tok.surface, tok.reading)
            if (spans.isNotEmpty()) {
                if (!outWords.containsKey(tok.baseForm)) {
                    outWords[tok.baseForm] = DetectedWord(tok.baseForm, tok.surface, tok.reading, minedSentence)
                }
            }

            for (span in spans) {
                val absStart = tok.startOffset + span.startIndex
                val absEnd = (tok.startOffset + span.endExclusive).coerceAtMost(symbols.size)
                if (absStart >= absEnd) continue

                val unionRect = computeUnionRect(symbols, absStart, absEnd, scaleX, scaleY, offsetX, offsetY)
                    ?: continue

                // Ignore tiny icon/HUD noise (< 8px), while keeping small UI kanji like 時 in 開始時
                if (unionRect.width() < 8f || unionRect.height() < 8f) continue

                val (clearanceAbove, clearanceBelow) = computeVerticalClearance(unionRect, allLineBoxes)

                out.add(
                    FuriganaItem(
                        kanji = span.kanji,
                        reading = span.reading,
                        bounds = unionRect,
                        isVertical = isVertical,
                        clearanceAbove = clearanceAbove,
                        clearanceBelow = clearanceBelow,
                        lineId = lineId,
                        baseWord = tok.baseForm,
                        fullReading = tok.reading,
                        sourceSentence = minedSentence
                    )
                )
            }
        }
    }

    /**
     * Measures exact pixel distance from [target] to the nearest other OCR text line directly
     * above and directly below it (horizontally overlapping within a generous margin).
     */
    private fun computeVerticalClearance(
        target: RectF,
        allLineBoxes: List<RectF>
    ): Pair<Float, Float> {
        var minAbove = Float.MAX_VALUE
        var minBelow = Float.MAX_VALUE
        val xMargin = target.height() * 1.2f

        for (box in allLineBoxes) {
            // Skip lines that don't overlap horizontally near this kanji
            if (box.right < target.left - xMargin || box.left > target.right + xMargin) continue
            // Skip the kanji's own line (vertical centers nearly match)
            if (kotlin.math.abs(box.centerY() - target.centerY()) < target.height() * 0.6f) continue

            if (box.bottom <= target.top + target.height() * 0.25f) {
                val gap = (target.top - box.bottom).coerceAtLeast(0f)
                if (gap < minAbove) minAbove = gap
            } else if (box.top >= target.bottom - target.height() * 0.25f) {
                val gap = (box.top - target.bottom).coerceAtLeast(0f)
                if (gap < minBelow) minBelow = gap
            }
        }
        return Pair(minAbove, minBelow)
    }

    private fun detectVerticalLine(line: Text.Line, symbols: List<Text.Symbol>): Boolean {
        if (symbols.size >= 2) {
            val first = symbols.first().boundingBox
            val last = symbols.last().boundingBox
            if (first != null && last != null) {
                val dx = kotlin.math.abs(last.centerX() - first.centerX())
                val dy = kotlin.math.abs(last.centerY() - first.centerY())
                if (dy > dx * 1.4f) return true
            }
        }
        val box = line.boundingBox ?: return false
        return symbols.size >= 3 && box.height() > box.width() * 1.6f
    }

    private fun computeUnionRect(
        symbols: List<Text.Symbol>,
        start: Int,
        endExclusive: Int,
        scaleX: Float,
        scaleY: Float,
        offsetX: Float = 0f,
        offsetY: Float = 0f
    ): RectF? {
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        var found = false

        for (i in start until endExclusive) {
            val b = symbols[i].boundingBox ?: continue
            if (b.left < left) left = b.left.toFloat()
            if (b.top < top) top = b.top.toFloat()
            if (b.right > right) right = b.right.toFloat()
            if (b.bottom > bottom) bottom = b.bottom.toFloat()
            found = true
        }
        if (!found) return null
        return RectF(
            left * scaleX + offsetX,
            top * scaleY + offsetY,
            right * scaleX + offsetX,
            bottom * scaleY + offsetY
        )
    }
}
