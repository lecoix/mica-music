package com.mica.music.i18n

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.w3c.dom.Element

class LocalizationResourcesContractTest {

    private data class StringEntry(
        val fileName: String,
        val name: String,
        val value: String,
        val translatable: Boolean,
    )

    private data class PluralEntry(
        val fileName: String,
        val name: String,
        val items: Map<String, String>,
    )

    private data class ParsedResources(
        val strings: Map<String, StringEntry>,
        val plurals: Map<String, PluralEntry>,
        val duplicateKeys: List<String>,
        val emptyKeys: List<String>,
    )

    @Test
    fun defaultAndChineseStringFilesAndKeysMatchExactly() {
        val resRoot = findMainResRoot()
        val defaultFiles = listStringFiles(File(resRoot, "values"))
        val zhFiles = listStringFiles(File(resRoot, "values-zh"))

        assertTrue("Expected at least one strings*.xml in res/values", defaultFiles.isNotEmpty())
        assertEquals(
            "res/values and res/values-zh must contain matching strings*.xml filenames",
            defaultFiles.map(File::getName).sorted(),
            zhFiles.map(File::getName).sorted(),
        )

        val defaultRes = parseResourceFiles(defaultFiles)
        val zhRes = parseResourceFiles(zhFiles)

        assertTrue("Duplicate keys in res/values: ${defaultRes.duplicateKeys}", defaultRes.duplicateKeys.isEmpty())
        assertTrue("Duplicate keys in res/values-zh: ${zhRes.duplicateKeys}", zhRes.duplicateKeys.isEmpty())
        assertTrue("Empty string values in res/values: ${defaultRes.emptyKeys}", defaultRes.emptyKeys.isEmpty())
        assertTrue("Empty string values in res/values-zh: ${zhRes.emptyKeys}", zhRes.emptyKeys.isEmpty())

        val translatableDefaultKeys = defaultRes.strings.values
            .filter(StringEntry::translatable)
            .map(StringEntry::name)
            .toSet()
        val nonTranslatableDefaultKeys = defaultRes.strings.values
            .filterNot(StringEntry::translatable)
            .map(StringEntry::name)
            .toSet()
        val zhKeys = zhRes.strings.keys

        val missingInZh = (translatableDefaultKeys - zhKeys).sorted()
        val extraInZh = (zhKeys - translatableDefaultKeys).sorted()
        val duplicatedNonTranslatable = (nonTranslatableDefaultKeys intersect zhKeys).sorted()

        assertTrue("Missing Chinese translations in res/values-zh: $missingInZh", missingInZh.isEmpty())
        assertTrue("Extra keys in res/values-zh not in res/values: $extraInZh", extraInZh.isEmpty())
        assertTrue(
            "Non-translatable keys must not be duplicated in res/values-zh: $duplicatedNonTranslatable",
            duplicatedNonTranslatable.isEmpty(),
        )

        val missingPluralsInZh = (defaultRes.plurals.keys - zhRes.plurals.keys).sorted()
        val extraPluralsInZh = (zhRes.plurals.keys - defaultRes.plurals.keys).sorted()
        assertTrue("Missing Chinese plurals in res/values-zh: $missingPluralsInZh", missingPluralsInZh.isEmpty())
        assertTrue("Extra plurals in res/values-zh: $extraPluralsInZh", extraPluralsInZh.isEmpty())
    }

    @Test
    fun formatPlaceholdersMatchAcrossEnglishAndChineseResources() {
        val resRoot = findMainResRoot()
        val defaultRes = parseResourceFiles(listStringFiles(File(resRoot, "values")))
        val zhRes = parseResourceFiles(listStringFiles(File(resRoot, "values-zh")))

        val mismatches = mutableListOf<String>()

        defaultRes.strings.values
            .filter(StringEntry::translatable)
            .forEach { enEntry ->
                val zhEntry = zhRes.strings[enEntry.name] ?: return@forEach
                val enSpecifiers = extractFormatSpecifiers(enEntry.value)
                val zhSpecifiers = extractFormatSpecifiers(zhEntry.value)
                if (enSpecifiers != zhSpecifiers) {
                    mismatches += "${enEntry.name}: en=$enSpecifiers vs zh=$zhSpecifiers"
                }
            }

        defaultRes.plurals.values.forEach { enPlural ->
            val zhPlural = zhRes.plurals[enPlural.name] ?: return@forEach
            val enSpecifiers = enPlural.items["other"]?.let(::extractFormatSpecifiers).orEmpty()
            val zhSpecifiers = zhPlural.items["other"]?.let(::extractFormatSpecifiers).orEmpty()
            if (enSpecifiers != zhSpecifiers) {
                mismatches += "plurals/${enPlural.name}: en=$enSpecifiers vs zh=$zhSpecifiers"
            }
        }

        assertTrue(
            "Format placeholders mismatch between res/values and res/values-zh:\n${mismatches.joinToString("\n")}",
            mismatches.isEmpty(),
        )
    }

    @Test
    fun manifestDeclaresLocaleConfigWithEnglishAndChinese() {
        val mainRoot = findMainResRoot().parentFile
        val manifestText = File(mainRoot, "AndroidManifest.xml").readText()
        assertTrue(
            "AndroidManifest.xml must declare android:localeConfig=\"@xml/locales_config\"",
            manifestText.contains("android:localeConfig=\"@xml/locales_config\""),
        )

        val localesConfigFile = File(findMainResRoot(), "xml/locales_config.xml")
        assertTrue("Missing res/xml/locales_config.xml", localesConfigFile.isFile)

        val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(localesConfigFile)
        val localeNodes = doc.getElementsByTagName("locale")
        val locales = buildSet {
            for (i in 0 until localeNodes.length) {
                val elem = localeNodes.item(i) as? Element ?: continue
                val name = elem.getAttribute("android:name").trim()
                if (name.isNotEmpty()) add(name)
            }
        }

        assertTrue("locales_config.xml must include en: $locales", "en" in locales)
        assertTrue(
            "locales_config.xml must include Simplified Chinese (zh or zh-CN or zh-Hans): $locales",
            locales.any { it == "zh" || it == "zh-CN" || it == "zh-Hans" },
        )
    }

    private fun listStringFiles(dir: File): List<File> =
        dir.listFiles()
            .orEmpty()
            .filter { it.isFile && it.name.startsWith("strings") && it.extension == "xml" }
            .sortedBy(File::getName)

    private fun parseResourceFiles(files: List<File>): ParsedResources {
        val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        val strings = LinkedHashMap<String, StringEntry>()
        val plurals = LinkedHashMap<String, PluralEntry>()
        val duplicates = mutableListOf<String>()
        val emptyKeys = mutableListOf<String>()

        files.forEach { file ->
            val doc = builder.parse(file)
            val root = doc.documentElement
            val children = root.childNodes
            for (i in 0 until children.length) {
                val elem = children.item(i) as? Element ?: continue
                when (elem.tagName) {
                    "string" -> {
                        val name = elem.getAttribute("name").trim()
                        val translatable = elem.getAttribute("translatable") != "false"
                        val value = elem.textContent
                        if (name in strings) {
                            duplicates += "${file.name}:$name"
                        }
                        if (value.isBlank()) {
                            emptyKeys += "${file.name}:$name"
                        }
                        strings[name] = StringEntry(file.name, name, value, translatable)
                    }
                    "plurals" -> {
                        val name = elem.getAttribute("name").trim()
                        val itemMap = LinkedHashMap<String, String>()
                        val itemNodes = elem.getElementsByTagName("item")
                        for (j in 0 until itemNodes.length) {
                            val item = itemNodes.item(j) as? Element ?: continue
                            val qty = item.getAttribute("quantity").trim()
                            val value = item.textContent
                            if (value.isBlank()) {
                                emptyKeys += "${file.name}:plurals/$name/$qty"
                            }
                            itemMap[qty] = value
                        }
                        if (name in plurals) {
                            duplicates += "${file.name}:plurals/$name"
                        }
                        plurals[name] = PluralEntry(file.name, name, itemMap)
                    }
                }
            }
        }

        return ParsedResources(strings, plurals, duplicates, emptyKeys)
    }

    private fun extractFormatSpecifiers(raw: String): Map<Int, String> {
        val regex = Regex("""%(?:(\d+)\$)?[-#+ 0,(]*\d*(?:\.\d+)?([bBhHsScCdoxXeEfgGaAtTn%])""")
        val result = sortedMapOf<Int, String>()
        var implicitIndex = 1
        regex.findAll(raw).forEach { match ->
            val conversion = match.groupValues[2]
            if (conversion == "%" || conversion == "n") return@forEach
            val explicitIndex = match.groupValues[1].toIntOrNull()
            val argIndex = explicitIndex ?: implicitIndex++
            result[argIndex] = conversion.lowercase()
        }
        return result
    }

    private fun findMainResRoot(): File {
        val userDir = requireNotNull(System.getProperty("user.dir"))
        var current = File(userDir).absoluteFile
        repeat(8) {
            listOf(
                File(current, "app/src/main/res"),
                File(current, "src/main/res"),
            ).firstOrNull { File(it, "values/strings.xml").isFile }?.let { return it }
            current = current.parentFile ?: return@repeat
        }
        error("Unable to locate app/src/main/res from ${System.getProperty("user.dir")}")
    }
}
