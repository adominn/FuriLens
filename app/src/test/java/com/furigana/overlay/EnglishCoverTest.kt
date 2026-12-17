package com.furigana.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
        assertEquals("Pause", EnglishTranslator.lookupQuickTranslation("中断"))
        assertEquals("Archive", EnglishTranslator.lookupQuickTranslation("アーカイブ"))
        assertEquals("Outfits", EnglishTranslator.lookupQuickTranslation("衣装設定"))
        assertEquals("Ranking", EnglishTranslator.lookupQuickTranslation("ランキング"))
        assertEquals("Retire", EnglishTranslator.lookupQuickTranslation("×リタイア"))
        assertEquals("Achieve", EnglishTranslator.lookupQuickTranslation("◇アチーブ"))
        assertEquals("Help", EnglishTranslator.lookupQuickTranslation("へルプ"))
        assertEquals("Dance", EnglishTranslator.lookupQuickTranslation("ダンス"))
        assertNull(EnglishTranslator.lookupQuickTranslation("未知の文章です"))
    }

    @Test
    fun ocrNoiseCleanupStripsIconsAndFixesHeLookalike() {
        assertEquals("リタイア", EnglishCoverStability.cleanOcrNoiseForTranslation("×リタイア"))
        assertEquals("アチーブ", EnglishCoverStability.cleanOcrNoiseForTranslation("◇アチーブ"))
        assertEquals("ヘルプ", EnglishCoverStability.cleanOcrNoiseForTranslation("へルプ"))
        assertEquals("アーカイブ", EnglishCoverStability.cleanOcrNoiseForTranslation("| アーカイブ •"))
        assertTrue(EnglishCoverStability.isTrivialNoise("×"))
        assertTrue(EnglishCoverStability.isTrivialNoise("P"))
        assertFalse(EnglishCoverStability.isTrivialNoise("次"))
    }

    @Test
    fun fuzzyTranslatedSceneMatchingPreventsSingleFlickerRescan() {
        val prev = listOf(
            EnglishCoverStability.TranslatedBox("中断", "Pause", 120f, 800f),
            EnglishCoverStability.TranslatedBox("P手帳", "P-Note", 320f, 800f),
            EnglishCoverStability.TranslatedBox("ヘルプ", "Help", 520f, 800f),
            EnglishCoverStability.TranslatedBox("設定", "Settings", 720f, 800f)
        )
        // 3 of 4 match even if 1 box flickered slightly -> 75% >= 65% -> treated as same stable scene
        val minorFlicker = listOf(
            EnglishCoverStability.TranslatedBox("中断", "Pause", 124f, 802f),
            EnglishCoverStability.TranslatedBox("P手帳", "P-Note", 322f, 799f),
            EnglishCoverStability.TranslatedBox("ヘルプ", "Help", 518f, 801f),
            EnglishCoverStability.TranslatedBox("アーカイブ", "Archive", 720f, 800f)
        )
        assertTrue(EnglishCoverStability.isSameScene(prev, minorFlicker))

        // Completely new dialogue/lyrics -> false -> updates overlay immediately
        val changed = listOf(
            EnglishCoverStability.TranslatedBox("行く先が正しいかどうかも", "Whether the destination is right", 360f, 300f),
            EnglishCoverStability.TranslatedBox("何も知らない", "Knowing nothing", 360f, 400f)
        )
        assertFalse(EnglishCoverStability.isSameScene(prev, changed))
    }

    @Test
    fun dialogueChangeWithStaticHudIsNotTreatedAsSameScene() {
        val prev = listOf(
            EnglishCoverStability.TranslatedBox("ログ", "Log", 820f, 120f),
            EnglishCoverStability.TranslatedBox("早送り", "Fast Forward", 910f, 120f),
            EnglishCoverStability.TranslatedBox("スキップ", "Skip", 1000f, 120f),
            EnglishCoverStability.TranslatedBox("花海咲季", "Saki Hanami", 260f, 1760f),
            EnglishCoverStability.TranslatedBox("今日はレッスン頑張ろう！", "Let's do our best at practice today!", 540f, 1900f)
        )
        val nextLine = listOf(
            EnglishCoverStability.TranslatedBox("ログ", "Log", 820f, 120f),
            EnglishCoverStability.TranslatedBox("早送り", "Fast Forward", 910f, 120f),
            EnglishCoverStability.TranslatedBox("スキップ", "Skip", 1000f, 120f),
            EnglishCoverStability.TranslatedBox("花海咲季", "Saki Hanami", 260f, 1760f),
            EnglishCoverStability.TranslatedBox("次はボーカルの練習だよ！", "Next up is vocal practice!", 540f, 1900f)
        )
        assertFalse(EnglishCoverStability.isSameScene(prev, nextLine))
    }

    @Test
    fun typewriterDialogueExpansionIsDetectedAsChange() {
        val partial = listOf(
            EnglishCoverStability.TranslatedBox("スキップ", "Skip", 1000f, 120f),
            EnglishCoverStability.TranslatedBox("今日はレッスン", "Today is a lesson", 420f, 1900f)
        )
        val complete = listOf(
            EnglishCoverStability.TranslatedBox("スキップ", "Skip", 1000f, 120f),
            EnglishCoverStability.TranslatedBox("今日はレッスン頑張ろう！", "Let's do our best at practice today!", 450f, 1900f)
        )
        assertFalse(EnglishCoverStability.isSameScene(partial, complete))
    }

    @Test
    fun shortPunctuatedDialogueChangeWithStaticHudUpdates() {
        val prev = listOf(
            EnglishCoverStability.TranslatedBox("ログ", "Log", 820f, 120f),
            EnglishCoverStability.TranslatedBox("早送り", "Fast Forward", 910f, 120f),
            EnglishCoverStability.TranslatedBox("スキップ", "Skip", 1000f, 120f),
            EnglishCoverStability.TranslatedBox("はい！", "Yes!", 480f, 1900f)
        )
        val next = listOf(
            EnglishCoverStability.TranslatedBox("ログ", "Log", 820f, 120f),
            EnglishCoverStability.TranslatedBox("早送り", "Fast Forward", 910f, 120f),
            EnglishCoverStability.TranslatedBox("スキップ", "Skip", 1000f, 120f),
            EnglishCoverStability.TranslatedBox("いいえ！", "No!", 480f, 1900f)
        )
        assertFalse(EnglishCoverStability.isSameScene(prev, next))
    }

    @Test
    fun retainUnchangedIndicesDropsChangedDialogueBeforeNetworkTranslation() {
        val prev = listOf(
            EnglishCoverStability.TranslatedBox("ログ", "Log", 820f, 120f),
            EnglishCoverStability.TranslatedBox("スキップ", "Skip", 1000f, 120f),
            EnglishCoverStability.TranslatedBox("今日はレッスン頑張ろう！", "Let's do our best at practice today!", 540f, 1900f)
        )
        val detectedNow = listOf(
            EnglishCoverStability.DetectedBox("ログ", 822f, 121f),
            EnglishCoverStability.DetectedBox("スキップ", 998f, 119f),
            EnglishCoverStability.DetectedBox("次はボーカルの練習だよ！", 542f, 1902f)
        )
        val retainedIndices = EnglishCoverStability.findRetainedBlockIndices(prev, detectedNow)
        assertEquals(listOf(0, 1), retainedIndices)
    }

    @Test
    fun splitLineByHorizontalGapsSeparatesRowButtonsWithoutSplittingSentences() {
        // Simulates a single OCR line containing 3 spaced menu buttons on the same Y row:
        // [アーカイブ]    [衣装設定]    [ランキング]
        val charH = 26f
        val symBoxes = listOf(
            BoxRegion("ア", 40f, 900f, 62f, 926f),
            BoxRegion("ー", 63f, 900f, 84f, 926f),
            BoxRegion("カ", 85f, 900f, 108f, 926f),
            BoxRegion("イ", 109f, 900f, 130f, 926f),
            BoxRegion("ブ", 131f, 900f, 154f, 926f),
            // 96px gap (> 1.15 * 26) -> new button!
            BoxRegion("衣", 250f, 900f, 274f, 926f),
            BoxRegion("装", 275f, 900f, 299f, 926f),
            BoxRegion("設", 300f, 900f, 324f, 926f),
            BoxRegion("定", 325f, 900f, 349f, 926f),
            // 111px gap -> new button!
            BoxRegion("ラ", 460f, 900f, 482f, 926f),
            BoxRegion("ン", 483f, 900f, 505f, 926f),
            BoxRegion("キ", 506f, 900f, 528f, 926f),
            BoxRegion("ン", 529f, 900f, 551f, 926f),
            BoxRegion("グ", 552f, 900f, 574f, 926f)
        )

        val split = FuriganaEngine.splitLineByHorizontalGaps(symBoxes)
        assertEquals(listOf("アーカイブ", "衣装設定", "ランキング"), split.map { it.text })

        // mergeTextRegions must keep all 3 spaced buttons separate on that row
        val merged = FuriganaEngine.mergeTextRegions(split)
        assertEquals(listOf("アーカイブ", "衣装設定", "ランキング"), merged.map { it.text })

        // Continuous lyric line stays as 1 whole region
        val lyricSyms = "行く先が正しいかどうかも".mapIndexed { idx, ch ->
            val l = 100f + idx * (charH + 2f)
            BoxRegion(ch.toString(), l, 300f, l + charH, 326f)
        }
        val lyricSplit = FuriganaEngine.splitLineByHorizontalGaps(lyricSyms)
        assertEquals(listOf("行く先が正しいかどうかも"), lyricSplit.map { it.text })
    }

    @Test
    fun backgroundColorSamplerPicksMedianOpaqueBgAndHighContrastInk() {
        // Light cream card pixels with 2 dark text stroke outliers -> picks opaque cream + dark text
        val lightSamples = IntArray(24) { 0xFFFDFBF6.toInt() }.also {
            it[3] = 0xFF111111.toInt()
            it[17] = 0xFF222222.toInt()
        }
        val (lightBg, lightFg) = BackgroundColorSampler.sampleFromRgbPixels(lightSamples)
        assertEquals(0xFFFDFBF6.toInt(), lightBg)
        assertEquals(BackgroundColorSampler.DARK_TEXT_COLOR, lightFg)

        // Dark burgundy lyrics backdrop with bright highlight outliers -> picks opaque burgundy + white text
        val darkSamples = IntArray(24) { 0xFF3A181D.toInt() }.also {
            it[5] = 0xFFFFFFFF.toInt()
            it[19] = 0xFFE5E5E5.toInt()
        }
        val (darkBg, darkFg) = BackgroundColorSampler.sampleFromRgbPixels(darkSamples)
        assertEquals(0xFF3A181D.toInt(), darkBg)
        assertEquals(BackgroundColorSampler.LIGHT_TEXT_COLOR, darkFg)
    }

    @Test
    fun googleGtxJsonParserExtractsMultilineAndEscapedTranslations() {
        val sampleJson = """
            [
              [
                ["Whether the destination is right\n", "行く先が正しいかどうかも", null, null, 1],
                ["I didn't know \"anything\" now", "何も知らないんだ今", null, null, 1]
              ],
              null,
              "ja"
            ]
        """.trimIndent()
        val parsed = EnglishTranslator.parseGoogleGtxResponse(sampleJson)
        assertEquals(
            "Whether the destination is right\nI didn't know \"anything\" now",
            parsed
        )
        assertNull(EnglishTranslator.parseGoogleGtxResponse("{}"))
    }

    @Test
    fun gakumasCardOverridesAndLineHeightPreservedAcrossMultiLineMerge() {
        assertEquals("Interaction", EnglishTranslator.lookupQuickTranslation("ふれあい"))
        assertEquals("Happy Time", EnglishTranslator.lookupQuickTranslation("幸せな時間"))
        assertEquals("Eye Contact Basics", EnglishTranslator.lookupQuickTranslation("目線の基本"))

        // Multi-line dialogue box merges bounding box vertically (~105px tall total),
        // while sourceLineHeightPx stays at the single line's font height (~45px),
        // so English cover text renders sized to the original font, NOT gigantic 105px box height.
        val raw = listOf(
            BoxRegion("プロデュース", left = 100f, top = 200f, right = 420f, bottom = 245f),
            BoxRegion("完了です", left = 120f, top = 260f, right = 400f, bottom = 305f)
        )
        val merged = FuriganaEngine.mergeTextRegions(raw)
        assertEquals(1, merged.size)
        assertEquals(45f, merged[0].lineHeightPx, 0.1f)
    }

    @Test
    fun busy3dBackgroundFallsBackToSumiCharcoalAndCapitalizesTranslations() {
        val noisyScene = IntArray(24) { idx ->
            when (idx % 3) {
                0 -> 0xFFF3B79F.toInt() // character skin tone
                1 -> 0xFF3E6899.toInt() // sky blue
                else -> 0xFF282018.toInt() // dark jacket shadow
            }
        }
        val (bg, fg) = BackgroundColorSampler.sampleFromRgbPixels(noisyScene)
        assertEquals(BackgroundColorSampler.DEFAULT_BG_COLOR, bg)
        assertEquals(BackgroundColorSampler.LIGHT_TEXT_COLOR, fg)

        assertEquals("Nothing is certain", EnglishTranslator.normalizeEnglishCapitalization("nothing is certain"))
        assertEquals("Degenerate culture", EnglishTranslator.normalizeEnglishCapitalization("degenerate culture"))
        assertEquals("PLv 10", EnglishTranslator.normalizeEnglishCapitalization("PLv 10"))

        assertEquals("Gacha", EnglishTranslator.lookupQuickTranslation("ガシャ"))
        assertEquals("Gifts", EnglishTranslator.lookupQuickTranslation("プレゼント"))
        assertEquals("Bond Lv", EnglishTranslator.lookupQuickTranslation("親愛度"))
        assertEquals("Producing", EnglishTranslator.lookupQuickTranslation("プロデュース中"))
        assertEquals("Pass", EnglishTranslator.lookupQuickTranslation("パス"))
    }

    @Test
    fun naturalEnglishLocalizationFixesRoboticMtAndGamePatterns() {
        assertEquals("Week 6", EnglishTranslator.lookupQuickTranslation("6週目"))
        assertEquals("Day 3", EnglishTranslator.lookupQuickTranslation("3日目"))
        assertEquals("Ep. 12", EnglishTranslator.lookupQuickTranslation("第12話"))
        assertEquals("Road to Challenge Missions", EnglishTranslator.lookupQuickTranslation("チャレンジミッションへの道"))
        assertEquals("Campaign", EnglishTranslator.lookupQuickTranslation("キャンバーン"))
        assertTrue(EnglishCoverStability.isTrivialNoise("へ"))
        assertTrue(EnglishCoverStability.isTrivialNoise("の"))

        assertEquals(
            "Producing",
            EnglishLocalization.polishNaturalEnglish("Currently producing", "プロデュース中")
        )
        assertEquals(
            "Edit Profile Card",
            EnglishLocalization.polishNaturalEnglish("Edit your business card", "名刺編集")
        )
        assertEquals(
            "Whether the path ahead is right",
            EnglishLocalization.polishNaturalEnglish("It is also whether the path ahead is right", "行く先が正しいかどうかも")
        )
        assertEquals(
            "Nothing is certain",
            EnglishLocalization.polishNaturalEnglish("There is no certain thing", "確かなものは何もない")
        )
        assertEquals(
            "Win to claim rewards!",
            EnglishLocalization.polishNaturalEnglish("Win in order to claim rewards !", "報酬を獲得するために勝つ！")
        )
    }

    @Test
    fun englishOverlayLayoutAlignsLyricsColumnToSharedLeftRulerAndKeepsHudCentered() {
        val viewW = 1080f
        val viewH = 2340f
        val density = 3f
        val blocks = listOf(
            // Active bold lyric line (slightly larger & left-shifted by 6px)
            EnglishOverlayLayout.BlockSpec(left = 86f, top = 500f, right = 820f, bottom = 562f, sourceLineHeightPx = 62f),
            // Short lyric line (previously fell into centered HUD branch!)
            EnglishOverlayLayout.BlockSpec(left = 94f, top = 760f, right = 420f, bottom = 810f, sourceLineHeightPx = 50f),
            // Normal lyric line with slight OCR left jitter
            EnglishOverlayLayout.BlockSpec(left = 90f, top = 920f, right = 740f, bottom = 970f, sourceLineHeightPx = 50f),
            // Bottom multi-button HUD row (Share + Translate side-by-side) -> MUST stay centered HUD, not left column
            EnglishOverlayLayout.BlockSpec(left = 220f, top = 2050f, right = 480f, bottom = 2110f, sourceLineHeightPx = 46f),
            EnglishOverlayLayout.BlockSpec(left = 540f, top = 2050f, right = 840f, bottom = 2110f, sourceLineHeightPx = 46f)
        )

        val plans = EnglishOverlayLayout.planBlocks(blocks, viewW, viewH, density)
        assertEquals(5, plans.size)

        // All 3 lyrics lines belong to the exact same left-aligned column with sharedLeft = 86f and medianH = 50f
        assertTrue(plans[0].isLeftColumn)
        assertTrue(plans[1].isLeftColumn)
        assertTrue(plans[2].isLeftColumn)
        assertEquals(plans[0].columnId, plans[1].columnId)
        assertEquals(plans[0].columnId, plans[2].columnId)
        assertEquals(86f, plans[0].sharedLeftPx, 0.1f)
        assertEquals(86f, plans[1].sharedLeftPx, 0.1f)
        assertEquals(86f, plans[2].sharedLeftPx, 0.1f)
        assertEquals(50f, plans[0].columnMedianLineHPx, 0.1f)
        assertEquals(50f, plans[1].columnMedianLineHPx, 0.1f)

        // Bottom horizontal HUD buttons are NOT treated as left-column lyrics
        assertFalse(plans[3].isLeftColumn)
        assertFalse(plans[4].isLeftColumn)
    }
}
