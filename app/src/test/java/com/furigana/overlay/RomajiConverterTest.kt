package com.furigana.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RomajiConverterTest {

    @Test
    fun convertsStandardRomajiToHiragana() {
        assertEquals("がくえん", RomajiConverter.romajiToHiragana("gakuen"))
        assertEquals("きもち", RomajiConverter.romajiToHiragana("kimochi"))
        assertEquals("にゅうがく", RomajiConverter.romajiToHiragana("nyuugaku"))
        assertEquals("ひとつ", RomajiConverter.romajiToHiragana("hitotsu"))
        assertEquals("きった", RomajiConverter.romajiToHiragana("kitta"))
        assertEquals("せんせい", RomajiConverter.romajiToHiragana("sensei"))
    }

    @Test
    fun convertsHiraganaToRomaji() {
        assertEquals("gakuen", RomajiConverter.hiraganaToRomaji("がくえん"))
        assertEquals("kimochi", RomajiConverter.hiraganaToRomaji("きもち"))
        assertEquals("nyuugaku", RomajiConverter.hiraganaToRomaji("にゅうがく"))
        assertEquals("kitta", RomajiConverter.hiraganaToRomaji("きった"))
    }

    @Test
    fun matchesFullPartialKunreiAndLongVowelRomaji() {
        val gakuen = VocabEntry("学園", "がくえん", "school; academy", 3, 0L, 0L, false)
        val nyugaku = VocabEntry("入学", "にゅうがく", "admission; entrance", 2, 0L, 0L, false)
        val hitotsu = VocabEntry("一つ", "ひとつ", "one", 4, 0L, 0L, false)

        assertTrue(RomajiConverter.matchesVocab(gakuen, "gakuen"))
        assertTrue(RomajiConverter.matchesVocab(gakuen, "gak"))       // partial prefix
        assertTrue(RomajiConverter.matchesVocab(gakuen, "school"))    // English
        assertTrue(RomajiConverter.matchesVocab(nyugaku, "nyugaku"))  // simplified long vowel
        assertTrue(RomajiConverter.matchesVocab(nyugaku, "nyuugaku")) // exact long vowel
        assertTrue(RomajiConverter.matchesVocab(hitotsu, "hitotu"))   // Kunrei-shiki tu -> つ
        assertFalse(RomajiConverter.matchesVocab(gakuen, "mirai"))
    }
}
