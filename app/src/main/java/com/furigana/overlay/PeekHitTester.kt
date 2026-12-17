package com.furigana.overlay

/**
 * Pure-Kotlin hit tester for Tap-to-Peek mode.
 * Works immediately from raw OCR kanji bounds (even before furigana pills finish laying out)
 * and uses generous touch slop so tapping near a kanji never accidentally misses and leaks to the game.
 */
object PeekHitTester {

    data class Candidate(
        val index: Int,
        val kanjiLeft: Float,
        val kanjiTop: Float,
        val kanjiRight: Float,
        val kanjiBottom: Float,
        val pillLeft: Float = Float.NaN,
        val pillTop: Float = Float.NaN,
        val pillRight: Float = Float.NaN,
        val pillBottom: Float = Float.NaN
    ) {
        val hasPill: Boolean
            get() = !pillLeft.isNaN() && !pillTop.isNaN() && !pillRight.isNaN() && !pillBottom.isNaN()

        val centerX: Float get() = (kanjiLeft + kanjiRight) * 0.5f
        val centerY: Float get() = (kanjiTop + kanjiBottom) * 0.5f
    }

    fun isPointInRect(
        x: Float,
        y: Float,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        padPx: Float = 0f
    ): Boolean = x in (left - padPx)..(right + padPx) && y in (top - padPx)..(bottom + padPx)

    /**
     * Returns the [Candidate.index] of the best kanji target for a tap at ([x], [y]), or null if
     * the tap fell in empty space outside all targets (+ [slopPx]).
     *
     * Exact direct hits inside a kanji or its furigana pill take priority over slop-only hits;
     * ties are broken by shortest squared distance to the kanji center.
     */
    fun findBestTargetIndex(
        x: Float,
        y: Float,
        candidates: List<Candidate>,
        slopPx: Float
    ): Int? {
        var bestDirectIdx: Int? = null
        var bestDirectDist = Float.MAX_VALUE
        var bestSlopIdx: Int? = null
        var bestSlopDist = Float.MAX_VALUE

        for (c in candidates) {
            val directKanji = isPointInRect(x, y, c.kanjiLeft, c.kanjiTop, c.kanjiRight, c.kanjiBottom, 0f)
            val directPill = c.hasPill && isPointInRect(x, y, c.pillLeft, c.pillTop, c.pillRight, c.pillBottom, 0f)
            val dx = x - c.centerX
            val dy = y - c.centerY
            val dist = dx * dx + dy * dy

            if (directKanji || directPill) {
                if (dist < bestDirectDist) {
                    bestDirectDist = dist
                    bestDirectIdx = c.index
                }
                continue
            }

            val slopKanji = isPointInRect(x, y, c.kanjiLeft, c.kanjiTop, c.kanjiRight, c.kanjiBottom, slopPx)
            val slopPill = c.hasPill && isPointInRect(x, y, c.pillLeft, c.pillTop, c.pillRight, c.pillBottom, slopPx)
            if (slopKanji || slopPill) {
                if (dist < bestSlopDist) {
                    bestSlopDist = dist
                    bestSlopIdx = c.index
                }
            }
        }
        return bestDirectIdx ?: bestSlopIdx
    }
}
