package com.mica.music.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class LyricsMetadataFilterTest {

    private fun timedDoc(vararg rows: Pair<Int, String>): LyricsDocument = LyricsDocument(
        format = LyricsFormat.LRC,
        lines = rows.mapIndexed { index, (ms, text) ->
            LyricLineNode(
                id = "$index-$ms",
                startMs = ms,
                parts = listOf(LyricTextPart(LyricTextRole.ORIGINAL, text)),
            )
        },
    )

    @Test
    fun hidesLeadingAndTrailingChineseCreditBlocksWhilePreservingBodyMentions() {
        val doc = timedDoc(
            0 to "晴天 - 周杰伦",
            500 to "作词：周杰伦",
            1_000 to "作曲 : 周杰伦",
            1_500 to "编曲/制作人：周杰伦",
            2_000 to "混音师：张三",
            2_500 to "------",
            12_000 to "故事的小黄花",
            18_000 to "作词：写不完的思念落在信纸上",
            24_000 to "作曲的微风吹过操场",
            30_000 to "从出生那年就飘着",
            180_000 to "录音棚：杰威尔录音室",
            181_000 to "OP：JVR Music",
            182_000 to "QQ音乐享有本翻译作品的著作权",
        )

        val filtered = LyricsMetadataFilter.filter(doc, songTitle = "晴天", songArtist = "周杰伦")

        assertEquals(
            listOf(
                12_000 to "故事的小黄花",
                18_000 to "作词：写不完的思念落在信纸上",
                24_000 to "作曲的微风吹过操场",
                30_000 to "从出生那年就飘着",
            ),
            filtered.lines.map { it.startMs to it.parts.single().text },
        )
    }

    @Test
    fun hidesMultilingualJapaneseKoreanEnglishAndNetEaseJsonCredits() {
        val doc = timedDoc(
            0 to """{"t":0,"c":[{"tx":"作词: "},{"tx":"林夕"}]}""",
            100 to "作詞：米津玄師",
            200 to "作曲・編曲：米津玄師".replace('・', '/'),
            300 to "작사: IU",
            400 to "작곡/편곡: 이종훈",
            500 to "Lyrics & Composed by John Doe",
            600 to "（词：林夕）",
            700 to "曲：陈辉阳",
            8_000 to "夢ならばどれほどよかったでしょう",
            14_000 to "词里藏着你的名字",
            200_000 to "Lyrics provided by Musixmatch",
        )

        val filtered = LyricsMetadataFilter.filter(doc)

        assertEquals(
            listOf(
                8_000 to "夢ならばどれほどよかったでしょう",
                14_000 to "词里藏着你的名字",
            ),
            filtered.lines.map { it.startMs to it.parts.single().text },
        )
    }

    @Test
    fun hidesEntireBilingualAndWordTimedCreditNodeWithoutShiftingTranslations() {
        val doc = LyricsDocument(
            format = LyricsFormat.TTML,
            lines = listOf(
                LyricLineNode(
                    id = "0-0",
                    startMs = 0,
                    endMs = 1_000,
                    parts = listOf(
                        LyricTextPart(LyricTextRole.READING, "sakushi"),
                        LyricTextPart(LyricTextRole.ORIGINAL, "作詞：田中"),
                        LyricTextPart(LyricTextRole.TRANSLATION, "作词：田中"),
                    ),
                    tokens = listOf(
                        LyricToken("作詞：", 0, 500),
                        LyricToken("田中", 500, 1_000),
                    ),
                ),
                LyricLineNode(
                    id = "1-6000",
                    startMs = 6_000,
                    endMs = 9_000,
                    parts = listOf(
                        LyricTextPart(LyricTextRole.ORIGINAL, "夜空に星が降る"),
                        LyricTextPart(LyricTextRole.TRANSLATION, "夜空中繁星坠落"),
                    ),
                ),
            ),
        )

        val filtered = doc.forDisplay(hideMetadata = true)

        assertEquals(1, filtered.lines.size)
        assertEquals(6_000, filtered.lines.single().startMs)
        assertEquals(
            listOf("夜空に星が降る", "夜空中繁星坠落"),
            filtered.lines.single().parts.map { it.text },
        )
    }

    @Test
    fun failsSafeWhenAllLinesAreMetadataOrPlainDocumentIsTooShort() {
        val creditsOnly = timedDoc(
            0 to "作词：张三",
            1_000 to "作曲：李四",
        )
        assertSame(creditsOnly, LyricsMetadataFilter.filter(creditsOnly))

        val shortPlain = LyricsDocument(
            format = LyricsFormat.PLAIN,
            lines = listOf(
                LyricLineNode("0-0", 0, parts = listOf(LyricTextPart(LyricTextRole.ORIGINAL, "词：无名"))),
                LyricLineNode("1-0", 0, parts = listOf(LyricTextPart(LyricTextRole.ORIGINAL, "一行短诗"))),
            ),
        )
        assertSame(shortPlain, LyricsMetadataFilter.filter(shortPlain))
        assertSame(creditsOnly, creditsOnly.forDisplay(hideMetadata = false))
    }

    @Test
    fun matchesTitleArtistHeaderInEitherOrderAndDoesNotStripUnrelatedDashLine() {
        val reversed = timedDoc(
            0 to "周杰伦 - 晴天 (Live)",
            1_000 to "作词：周杰伦",
            6_000 to "故事的小黄花",
        )
        val filteredReversed = LyricsMetadataFilter.filter(reversed, songTitle = "晴天", songArtist = "周杰伦")
        assertEquals(listOf("故事的小黄花"), filteredReversed.lines.map { it.parts.single().text })

        val unrelatedDash = timedDoc(
            5_000 to "风 - 吹散了云朵",
            9_000 to "雨落下来",
        )
        val filteredUnrelated = LyricsMetadataFilter.filter(unrelatedDash, songTitle = "晴天", songArtist = "周杰伦")
        assertSame(unrelatedDash, filteredUnrelated)
    }
}
