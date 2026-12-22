package com.mica.music.util

import android.content.Context
import android.content.res.Configuration
import com.mica.music.R
import com.mica.music.data.UserMessage
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class UiTextAndSentinelsTest {

    private fun localizedContext(locale: Locale): Context {
        val base = RuntimeEnvironment.getApplication()
        val config = Configuration(base.resources.configuration).apply {
            setLocale(locale)
        }
        return base.createConfigurationContext(config)
    }

    @Test
    fun dynamicStringResolvesVerbatim() {
        val en = localizedContext(Locale.ENGLISH)
        val zh = localizedContext(Locale.SIMPLIFIED_CHINESE)
        val text = UiText.dynamic("FLAC 96kHz / 24-bit")

        assertEquals("FLAC 96kHz / 24-bit", text.asString(en))
        assertEquals("FLAC 96kHz / 24-bit", text.asString(zh))
    }

    @Test
    fun stringResourceResolvesInEnglishAndChineseLocales() {
        val en = localizedContext(Locale.ENGLISH)
        val zh = localizedContext(Locale.SIMPLIFIED_CHINESE)
        val text = UiText.res(R.string.widget_tap_to_open)

        assertEquals("Tap to open Mica", text.asString(en))
        assertEquals("轻触打开 Mica", text.asString(zh))
    }

    @Test
    fun userMessagePreservesStringCompatibilityAndResolvesResourceFactory() {
        val en = localizedContext(Locale.ENGLISH)
        val zh = localizedContext(Locale.SIMPLIFIED_CHINESE)

        val legacy = UserMessage(text = "Custom message", id = 42L)
        assertEquals("Custom message", legacy.text)
        assertEquals("Custom message", legacy.resolve(en))
        assertEquals(42L, legacy.id)

        val localized = UserMessage.res(R.string.action_save, id = 99L)
        assertEquals(99L, localized.id)
        assertEquals("Save", localized.resolve(en))
        assertEquals("保存", localized.resolve(zh))
    }

    @Test
    fun metadataSentinelsMapPersistedChineseAndBlankValuesAcrossLocales() {
        val en = localizedContext(Locale.ENGLISH)
        val zh = localizedContext(Locale.SIMPLIFIED_CHINESE)

        listOf(null, "", "   ", "未知艺人", "未知艺术家", "<unknown>", "<UNKNOWN>").forEach { raw ->
            assertTrue("Expected unknown artist sentinel for: $raw", MetadataSentinels.isUnknownArtist(raw))
            assertEquals("Unknown Artist", MetadataSentinels.displayArtist(en, raw))
            assertEquals("未知艺人", MetadataSentinels.displayArtist(zh, raw))
        }

        listOf(null, "", "  ", "未知专辑", "<unknown>").forEach { raw ->
            assertTrue("Expected unknown album sentinel for: $raw", MetadataSentinels.isUnknownAlbum(raw))
            assertEquals("Unknown Album", MetadataSentinels.displayAlbum(en, raw))
            assertEquals("未知专辑", MetadataSentinels.displayAlbum(zh, raw))
        }

        listOf(null, "", " ", "未知标题", "<unknown>").forEach { raw ->
            assertTrue("Expected unknown title sentinel for: $raw", MetadataSentinels.isUnknownTitle(raw))
            assertEquals("Unknown Title", MetadataSentinels.displayTitle(en, raw))
            assertEquals("未知标题", MetadataSentinels.displayTitle(zh, raw))
        }
    }

    @Test
    fun metadataSentinelsPreserveRealMetadataValues() {
        val en = localizedContext(Locale.ENGLISH)
        val zh = localizedContext(Locale.SIMPLIFIED_CHINESE)

        assertFalse(MetadataSentinels.isUnknownArtist("Aimer"))
        assertFalse(MetadataSentinels.isUnknownAlbum("Walpurgis"))
        assertFalse(MetadataSentinels.isUnknownTitle("Ref:rain"))

        assertEquals("Aimer", MetadataSentinels.displayArtist(en, " Aimer "))
        assertEquals("Aimer", MetadataSentinels.displayArtist(zh, " Aimer "))
        assertEquals("Walpurgis", MetadataSentinels.displayAlbum(en, "Walpurgis"))
        assertEquals("Ref:rain", MetadataSentinels.displayTitle(zh, "Ref:rain"))
    }
}
