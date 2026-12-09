package com.furigana.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EnglishCoverTest {

    @Test
    fun mergeTextRegionsCombinesStackedHeaderAndSameLineSplit() {
        val raw = listOf(
            // Stacked two-line header: プロデュース + 完了
            BoxRegion("プロデュース", left = 600f, top = 120f, right = 880f, bottom = 165f),
            BoxRegion("完了", left = 700f, top = 172f, right = 780f, bottom = 212f),
            // Same-line split: あと + 120
            BoxRegion("あと", left = 840f, top = 310f, right = 890f, bottom = 338f),
            BoxRegion("120", left = 896f, top = 310f, right = 945f, bottom = 338f),
            // Separate pure-ASCII HUD label that should be discarded
            BoxRegion("PLv", left = 580f, top = 260f, right = 630f, bottom = 285f),
            // Distant bottom button that should remain separate
            BoxRegion("次へ", left = 460f, top = 1980f, right = 580f, bottom = 2025f)
        )

        val merged = FuriganaEngine.mergeTextRegions(raw)
        assertEquals(3, merged.size)

        assertEquals("プロデュース完了", merged[0].text)
        assertEquals(600f, merged[0].left, 0.1f)
        assertEquals(120f, merged[0].top, 0.1f)
        assertEquals(880f, merged[0].right, 0.1f)
        assertEquals(212f, merged[0].bottom, 0.1f)

        assertEquals("あと120", merged[1].text)
        assertEquals(840f, merged[1].left, 0.1f)
        assertEquals(945f, merged[1].right, 0.1f)

        assertEquals("次へ", merged[2].text)
    }

    @Test
    fun quickUiTranslationOverridesProduceCleanCompactLabels() {
        assertEquals("Produce Complete", EnglishTranslator.lookupQuickTranslation("プロデュース完了"))
        assertEquals("Produce Complete", EnglishTranslator.lookupQuickTranslation("プロデュース\n 完了"))
        assertEquals("Complete", EnglishTranslator.lookupQuickTranslation("完了"))
        assertEquals("Next", EnglishTranslator.lookupQuickTranslation("次へ"))
        assertEquals("120 left", EnglishTranslator.lookupQuickTranslation("あと 120"))
        assertEquals("5 turns left", EnglishTranslator.lookupQuickTranslation("残り5ターン"))
        assertNull(EnglishTranslator.lookupQuickTranslation("未知の文章です"))
    }
}
