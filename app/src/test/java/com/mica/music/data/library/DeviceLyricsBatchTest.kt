package com.mica.music.data.library

import com.mica.music.data.LyricLineNode
import com.mica.music.data.LyricTextPart
import com.mica.music.data.LyricTextRole
import com.mica.music.data.LyricToken
import com.mica.music.data.LyricsDocument
import com.mica.music.data.LyricsSlots
import com.mica.music.data.ScannedSongLyrics
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceLyricsBatchTest {
    @Test fun oversizedSongFlushesBothNeighbours() = runTest {
        val sizes = mutableListOf<Int>()
        val batch = DeviceLyricsBatch { rows -> sizes += rows.size }
        val doc = LyricsDocument(lines = listOf(
            LyricLineNode("big", 0, parts = listOf(LyricTextPart(LyricTextRole.ORIGINAL, "大".repeat(550_000)))),
        ))
        batch.add(ScannedSongLyrics("before", "r", LyricsSlots()))
        batch.add(ScannedSongLyrics("big", "r", LyricsSlots(externalTtml = doc)))
        batch.add(ScannedSongLyrics("after", "r", LyricsSlots()))
        batch.flush()
        assertEquals(listOf(1, 1, 1), sizes)
    }

    @Test fun tenThousandRowsAreDrainedBeforeNextProbeBatch() = runTest {
        var count = 0
        var peak = 0
        val batch = DeviceLyricsBatch { rows ->
            peak = maxOf(peak, rows.size)
            for (row in rows) assertEquals((count++).toString(), row.songId)
        }
        repeat(10_000) { index ->
            val doc = LyricsDocument(lines = List(48) { line ->
                val start = line * 3000
                LyricLineNode(
                    id = "$index-$line",
                    startMs = start,
                    parts = listOf(LyricTextPart(LyricTextRole.ORIGINAL, "逐字歌词容量回归验证")),
                    tokens = "逐字歌词容量回归验证".mapIndexed { offset, char ->
                        LyricToken(char.toString(), start + offset * 250)
                    },
                )
            })
            batch.add(ScannedSongLyrics(index.toString(), "r", LyricsSlots(embedded = doc)))
        }
        batch.flush()
        assertEquals(10_000, count)
        assertTrue(peak in 1..8)
    }
}
