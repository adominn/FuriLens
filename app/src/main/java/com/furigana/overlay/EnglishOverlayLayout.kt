package com.furigana.overlay

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure-Kotlin layout planner for Full-English Cover blocks.
 * Ensures left-aligned reading columns (song lyrics, dialogue lists, menus) snap to a single
 * shared vertical left ruler and uniform font height, while multi-button HUD rows stay centered.
 */
object EnglishOverlayLayout {

    data class BlockSpec(
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val sourceLineHeightPx: Float
    ) {
        val width: Float get() = (right - left).coerceAtLeast(0f)
        val height: Float get() = (bottom - top).coerceAtLeast(0f)
        val centerX: Float get() = (left + right) * 0.5f
        val centerY: Float get() = (top + bottom) * 0.5f
        val effectiveLineHeight: Float get() = if (sourceLineHeightPx > 0f) sourceLineHeightPx else height
    }

    data class BlockPlan(
        val isLeftColumn: Boolean,
        val columnId: Int,
        val sharedLeftPx: Float,
        val columnMedianLineHPx: Float,
        val rowLeftLimitPx: Float,
        val rowRightLimitPx: Float,
        val nextLineTopBelowPx: Float
    )

    fun planBlocks(
        blocks: List<BlockSpec>,
        viewW: Float,
        viewH: Float,
        density: Float
    ): List<BlockPlan> {
        val n = blocks.size
        if (n == 0) return emptyList()

        val margin = 4f * density
        val rowGutter = 4f * density
        val colLeftTol = 28f * density

        val hasRowSibling = BooleanArray(n)
        val rowLeftLimit = FloatArray(n) { margin }
        val rowRightLimit = FloatArray(n) { viewW - margin }

        for (i in 0 until n) {
            val orig = blocks[i]
            for (j in 0 until n) {
                if (i == j) continue
                val other = blocks[j]
                val rowTol = max(orig.height, other.height) * 0.65f
                if (abs(other.centerY - orig.centerY) < rowTol) {
                    hasRowSibling[i] = true
                    if (other.centerX < orig.centerX) {
                        rowLeftLimit[i] = max(rowLeftLimit[i], other.right + rowGutter)
                    } else if (other.centerX > orig.centerX) {
                        rowRightLimit[i] = min(rowRightLimit[i], other.left - rowGutter)
                    }
                }
            }
        }

        // Determine left-column candidates:
        // Any standalone row (no horizontal sibling) anchored in the left 34% of the screen,
        // OR any block that aligns within colLeftTol with another block vertically.
        val isLeftCol = BooleanArray(n)
        val colId = IntArray(n) { -1 }
        val sharedLeft = FloatArray(n) { blocks[it].left }
        val colMedianH = FloatArray(n) { blocks[it].effectiveLineHeight }

        var nextColId = 0
        for (i in 0 until n) {
            if (colId[i] != -1) continue
            val bi = blocks[i]
            val hi = bi.effectiveLineHeight
            val members = mutableListOf(i)

            for (j in i + 1 until n) {
                if (colId[j] != -1) continue
                val bj = blocks[j]
                val hj = bj.effectiveLineHeight
                val sameRow = abs(bj.centerY - bi.centerY) < max(bi.height, bj.height) * 0.65f
                if (sameRow) continue
                val sameLeft = abs(bj.left - bi.left) <= colLeftTol
                val ratioH = min(hi, hj) / max(hi, hj).coerceAtLeast(1f)
                if (sameLeft && ratioH >= 0.52f && !hasRowSibling[i] && !hasRowSibling[j]) {
                    members.add(j)
                }
            }

            val standaloneLeftLine = members.size == 1 &&
                !hasRowSibling[i] &&
                bi.left <= viewW * 0.34f &&
                (bi.width >= viewW * 0.14f || bi.left <= viewW * 0.22f)

            if (members.size >= 2 || standaloneLeftLine) {
                val cid = nextColId++
                val minLeft = members.minOf { blocks[it].left }
                val sortedHeights = members.map { blocks[it].effectiveLineHeight }.sorted()
                val medianH = sortedHeights[sortedHeights.size / 2]
                for (m in members) {
                    isLeftCol[m] = true
                    colId[m] = cid
                    sharedLeft[m] = minLeft
                    colMedianH[m] = medianH
                }
            }
        }

        return List(n) { i ->
            val bi = blocks[i]
            var nextBelow = viewH - margin
            for (j in 0 until n) {
                if (i == j) continue
                val bj = blocks[j]
                if (bj.top >= bi.bottom - 2f) {
                    val xOverlap = bj.right > sharedLeft[i] && bj.left < rowRightLimit[i]
                    if (xOverlap && bj.top < nextBelow) {
                        nextBelow = bj.top
                    }
                }
            }
            BlockPlan(
                isLeftColumn = isLeftCol[i],
                columnId = colId[i],
                sharedLeftPx = sharedLeft[i],
                columnMedianLineHPx = colMedianH[i],
                rowLeftLimitPx = rowLeftLimit[i],
                rowRightLimitPx = rowRightLimit[i],
                nextLineTopBelowPx = nextBelow
            )
        }
    }
}
