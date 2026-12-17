package com.furigana.overlay

/**
 * Action pinned to the persistent bottom quick-button right beneath the floating "あ/EN" bubble.
 */
enum class BubbleBottomAction(val key: String, val label: String) {
    SCAN("scan", "SCAN"),
    PEEK("peek", "PEEK"),
    AUTO("auto", "AUTO"),
    EN("en", "EN"),
    REC("rec", "REC"),
    NONE("none", "Off");

    companion object {
        fun fromKey(key: String?): BubbleBottomAction =
            values().firstOrNull { it.key == key } ?: SCAN
    }
}

/**
 * Pure-Kotlin planner deciding which quick-action satellites appear around the radial bubble
 * given the customizable always-visible bottom quick button.
 *
 * Guarantees:
 * - The action pinned to the bottom button is never duplicated inside the radial menu.
 * - SCAN automatically moves into the radial menu whenever it is not pinned to the bottom,
 *   so manual scanning remains reachable in every configuration.
 */
object BubbleSlotPlanner {

    fun hasBottomButton(bottomAction: BubbleBottomAction): Boolean =
        bottomAction != BubbleBottomAction.NONE

    fun resolveSatellites(
        bottomAction: BubbleBottomAction,
        showAuto: Boolean,
        showPeek: Boolean,
        showEn: Boolean,
        showFolder: Boolean
    ): List<BubbleBottomAction> {
        val list = ArrayList<BubbleBottomAction>(5)
        if (bottomAction != BubbleBottomAction.SCAN) list.add(BubbleBottomAction.SCAN)
        if (showAuto && bottomAction != BubbleBottomAction.AUTO) list.add(BubbleBottomAction.AUTO)
        if (showPeek && bottomAction != BubbleBottomAction.PEEK) list.add(BubbleBottomAction.PEEK)
        if (showEn && bottomAction != BubbleBottomAction.EN) list.add(BubbleBottomAction.EN)
        if (showFolder && bottomAction != BubbleBottomAction.REC) list.add(BubbleBottomAction.REC)
        return list
    }
}
