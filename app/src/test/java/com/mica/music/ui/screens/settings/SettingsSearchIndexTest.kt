package com.mica.music.ui.screens.settings

import com.mica.music.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory

class SettingsSearchIndexTest {
    private val zhStrings: (Int) -> String by lazy { loadStringResolver("values-zh") }
    private val enStrings: (Int) -> String by lazy { loadStringResolver("values") }

    @Test
    fun entriesHaveUniqueStableIds() {
        val ids = SettingsSearchIndex.entries.map { it.id }

        assertEquals(ids.size, ids.toSet().size)
        assertTrue(ids.all { it.isNotBlank() })
    }

    @Test
    fun settingsEntriesCoverEveryStableCategory() {
        SettingsCategory.entries.forEach { category ->
            assertTrue(
                "Missing settings index category: ${category.name}",
                SettingsSearchIndex.entries.any { it.target.category == category },
            )
        }
    }

    @Test
    fun searchMatchesChineseAndEnglishKeywords() {
        SettingsSearchIndex.entries.forEach { entry ->
            assertTrue("Empty ZH title for ${entry.id}", zhStrings(entry.titleRes).isNotBlank())
            assertTrue("Empty EN title for ${entry.id}", enStrings(entry.titleRes).isNotBlank())
            assertTrue("Empty ZH keywords for ${entry.id}", zhStrings(entry.keywordsRes).isNotBlank())
            assertTrue("Empty EN keywords for ${entry.id}", enStrings(entry.keywordsRes).isNotBlank())
            entry.availabilityRes?.let { resId ->
                assertTrue("Empty ZH availability for ${entry.id}", zhStrings(resId).isNotBlank())
                assertTrue("Empty EN availability for ${entry.id}", enStrings(resId).isNotBlank())
            }
        }

        // Chinese locale queries
        assertTrue(SettingsSearchIndex.search("ReplayGain", resolveString = zhStrings).any { it.id == "audio.replaygain" })
        assertTrue(SettingsSearchIndex.search("offload", resolveString = zhStrings).any { it.id == "diagnostics.audio-offload" })
        assertTrue(SettingsSearchIndex.search("迷你 播放", resolveString = zhStrings).any { it.id == "appearance.mini-player-style" })
        assertTrue(
            SettingsSearchIndex.search("睡眠", SettingsIndexSurface.PLAYER_MENU, zhStrings)
                .any { it.id == "player-menu.sleep-timer" },
        )
        assertTrue(SettingsSearchIndex.search("布局编辑", resolveString = zhStrings).any { it.id == "playback.custom-layout" })
        assertTrue(SettingsSearchIndex.search("专辑图阴影", resolveString = zhStrings).any { it.id == "playback.custom-layout" })
        assertTrue(SettingsSearchIndex.search("USB DoP", resolveString = zhStrings).any { it.id == "audio.usb-exclusive" })
        assertTrue(SettingsSearchIndex.search("SMB", resolveString = zhStrings).any { it.id == "library.remote" })
        assertTrue(SettingsSearchIndex.search("WebDAV", resolveString = zhStrings).any { it.id == "library.remote" })
        assertTrue(SettingsSearchIndex.search("音效实验室", resolveString = zhStrings).any { it.id == "audio.sound-fx" })
        assertTrue(SettingsSearchIndex.search("混响", resolveString = zhStrings).any { it.id == "audio.sound-fx" })
        assertTrue(SettingsSearchIndex.search("360", resolveString = zhStrings).any { it.id == "audio.sound-fx" })
        assertTrue(SettingsSearchIndex.search("自动播放", resolveString = zhStrings).any { it.id == "audio.auto-play-on-launch" })
        assertTrue(SettingsSearchIndex.search("启动时自动播放", resolveString = zhStrings).any { it.id == "audio.auto-play-on-launch" })
        assertTrue(SettingsSearchIndex.search("罗马音", resolveString = zhStrings).any { it.id == "lyrics.reading" })
        assertTrue(SettingsSearchIndex.search("桌面歌词", resolveString = zhStrings).any { it.id == "lyrics.external" })
        assertTrue(SettingsSearchIndex.search("悬浮窗", resolveString = zhStrings).any { it.id == "lyrics.external" })
        assertTrue(SettingsSearchIndex.search("自动同步", resolveString = zhStrings).any { it.id == "library.remote" })
        assertTrue(SettingsSearchIndex.search("在侧栏显示远程曲库", resolveString = zhStrings).any { it.id == "library.remote-sidebar" })
        assertTrue(SettingsSearchIndex.search("DSD 增益", resolveString = zhStrings).any { it.id == "audio.usb-exclusive" })
        assertTrue(SettingsSearchIndex.search("沉浸模式", resolveString = zhStrings).any { it.id == "playback.immersive-lower" })
        assertTrue(SettingsSearchIndex.search("沉浸时标题显示歌词", resolveString = zhStrings).any { it.id == "playback.photo-stack-immersive-lyrics" })
        assertTrue(SettingsSearchIndex.search("走马灯", resolveString = zhStrings).any { it.id == "playback.photo-stack-immersive-lyrics" })
        assertTrue(SettingsSearchIndex.search("教程", resolveString = zhStrings).any { it.id == "help.tutorial" })
        assertTrue(SettingsSearchIndex.search("HQ", resolveString = zhStrings).any { it.id == "song-list.info" })
        assertTrue(SettingsSearchIndex.search("强制使用逐字歌词样式", resolveString = zhStrings).any { it.id == "lyrics.classic-line-fill" })
        assertTrue(SettingsSearchIndex.search("状态栏歌词", resolveString = zhStrings).any { it.id == "lyrics.external" })

        // English locale queries
        assertTrue(SettingsSearchIndex.search("ReplayGain", resolveString = enStrings).any { it.id == "audio.replaygain" })
        assertTrue(SettingsSearchIndex.search("offload", resolveString = enStrings).any { it.id == "diagnostics.audio-offload" })
        assertTrue(SettingsSearchIndex.search("mini player", resolveString = enStrings).any { it.id == "appearance.mini-player-style" })
        assertTrue(
            SettingsSearchIndex.search("sleep", SettingsIndexSurface.PLAYER_MENU, enStrings)
                .any { it.id == "player-menu.sleep-timer" },
        )
        assertTrue(SettingsSearchIndex.search("layout editor", resolveString = enStrings).any { it.id == "playback.custom-layout" })
        assertTrue(SettingsSearchIndex.search("USB DoP", resolveString = enStrings).any { it.id == "audio.usb-exclusive" })
        assertTrue(SettingsSearchIndex.search("reverb", resolveString = enStrings).any { it.id == "audio.sound-fx" })
        assertTrue(SettingsSearchIndex.search("auto play", resolveString = enStrings).any { it.id == "audio.auto-play-on-launch" })
        assertTrue(SettingsSearchIndex.search("romaji", resolveString = enStrings).any { it.id == "lyrics.reading" })
        assertTrue(SettingsSearchIndex.search("floating lyrics", resolveString = enStrings).any { it.id == "lyrics.external" })
        assertTrue(SettingsSearchIndex.search("overlay", resolveString = enStrings).any { it.id == "lyrics.external" })
        assertTrue(SettingsSearchIndex.search("status bar lyrics", resolveString = enStrings).any { it.id == "lyrics.external" })
        assertTrue(SettingsSearchIndex.search("car bluetooth", resolveString = enStrings).any { it.id == "lyrics.notification" })
        assertTrue(SettingsSearchIndex.search("marquee", resolveString = enStrings).any { it.id == "playback.photo-stack-immersive-lyrics" })
        assertTrue(SettingsSearchIndex.search("tutorial", resolveString = enStrings).any { it.id == "help.tutorial" })
        assertTrue(SettingsSearchIndex.search("Hi-Res", resolveString = enStrings).any { it.id == "playback.hires-badge" })
    }

    @Test
    fun rootSearchMatchesVisibleCategoryNamesAndRemoteProviders() {
        fun ids(query: String, resolve: (Int) -> String) =
            SettingsSearchIndex.searchFromSettingsRoot(query, resolve).map { it.id }

        for (resolve in listOf(zhStrings, enStrings)) {
            for (category in SettingsCategory.entries) {
                val expected = SettingsSearchIndex.entries.filter { it.target.category == category }.map { it.id }
                assertTrue(ids(resolve(category.titleRes), resolve).containsAll(expected))
            }
            assertTrue("library.remote" in ids("Emby", resolve))
        }
        assertTrue("appearance.wallpaper" in ids("外观 壁纸", zhStrings))
        assertTrue("audio.channel-balance" in ids("音频 平衡", zhStrings))
        assertTrue("playback.cover-display" in ids("Now Playing Cover", enStrings))
    }

    @Test
    fun settingsRootSearchIncludesEqualizerAndTutorial() {
        val eqZh = SettingsSearchIndex.searchFromSettingsRoot("EQ", zhStrings)
        val tutorialZh = SettingsSearchIndex.searchFromSettingsRoot("教程", zhStrings)
        val tutorialEn = SettingsSearchIndex.searchFromSettingsRoot("tutorial", enStrings)

        assertTrue(eqZh.any { it.id == "equalizer" })
        assertTrue(tutorialZh.any { it.id == "help.tutorial" })
        assertTrue(tutorialEn.any { it.id == "help.tutorial" })
        assertTrue(SettingsSearchIndex.searchFromSettingsRoot("睡眠", zhStrings).none { it.id == "player-menu.sleep-timer" })
        assertTrue(SettingsSearchIndex.searchFromSettingsRoot("sleep", enStrings).none { it.id == "player-menu.sleep-timer" })
    }

    @Test
    fun conditionalMetadataIncludesMergedCarBluetoothOutput() {
        val classic = SettingsSearchIndex.entries.first { it.id == "lyrics.classic-alignment" }
        val notification = SettingsSearchIndex.entries.first { it.id == "lyrics.notification" }

        assertNotNull(classic.availabilityRes)
        assertTrue(zhStrings(classic.availabilityRes!!).contains("经典列表"))
        assertTrue(enStrings(classic.availabilityRes!!).contains("Classic List"))

        assertTrue(zhStrings(notification.keywordsRes).contains("车载蓝牙"))
        assertTrue(enStrings(notification.keywordsRes).contains("car bluetooth", ignoreCase = true))
        assertNotNull(notification.availabilityRes)
        assertTrue(zhStrings(notification.availabilityRes!!).contains("车载蓝牙兼容为实验功能"))
        assertTrue(zhStrings(notification.availabilityRes!!).contains("与通知栏歌词共用开关"))
        assertTrue(enStrings(notification.availabilityRes!!).contains("Car Bluetooth compatibility is experimental"))
        assertTrue(enStrings(notification.availabilityRes!!).contains("Notification Lyrics"))
    }

    private companion object {
        fun loadStringResolver(resSubdir: String): (Int) -> String {
            val defaultDir = listOf(File("src/main/res/values"), File("app/src/main/res/values"))
                .first { it.isDirectory }
            val targetDir = listOf(File("src/main/res/$resSubdir"), File("app/src/main/res/$resSubdir"))
                .first { it.isDirectory }

            val nameToValue = mutableMapOf<String, String>()
            loadStringsFromDir(defaultDir, nameToValue)
            if (targetDir.canonicalPath != defaultDir.canonicalPath) {
                loadStringsFromDir(targetDir, nameToValue)
            }

            val idToValue = mutableMapOf<Int, String>()
            for (field in R.string::class.java.fields) {
                val resId = field.getInt(null)
                nameToValue[field.name]?.let { idToValue[resId] = it }
            }
            return { resId ->
                idToValue[resId] ?: error("Missing string resource id=$resId in $resSubdir")
            }
        }

        private fun loadStringsFromDir(dir: File, dest: MutableMap<String, String>) {
            val factory = DocumentBuilderFactory.newInstance()
            val files = dir.listFiles { file ->
                file.isFile && file.name.startsWith("strings") && file.name.endsWith(".xml")
            }?.sortedBy { it.name }.orEmpty()
            for (file in files) {
                val doc = factory.newDocumentBuilder().parse(file)
                val nodes = doc.getElementsByTagName("string")
                for (i in 0 until nodes.length) {
                    val elem = nodes.item(i) as? Element ?: continue
                    val name = elem.getAttribute("name")
                    if (name.isNotBlank()) {
                        dest[name] = elem.textContent
                            .replace("\\'", "'")
                            .replace("\\\"", "\"")
                            .replace("\\n", "\n")
                    }
                }
            }
        }
    }
}
