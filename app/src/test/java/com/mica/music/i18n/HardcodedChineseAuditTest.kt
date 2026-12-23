package com.mica.music.i18n

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 残余硬编码中文自动审计守卫（棘轮机制）：
 * - 单遍词法扫描 `app/src/main/java` 下所有 `.kt` 源码（自动跳过行注释、块注释与 KDoc），
 *   统计含中文字符（`\u4E00-\u9FFF`）的字符串字面量（含单行与三引号字符串）；
 * - 允许显式声明的落库兼容哨兵定义文件（`MetadataSentinels.kt`）；
 * - 对比基线文件 `app/src/test/resources/i18n/hardcoded_chinese_baseline.txt`：
 *   禁止任何新增文件引入硬编码中文，也禁止任何既有文件的残余中文数量上涨；
 *   随着批 2–7 逐步迁出，可执行 `MICA_I18N_UPDATE_BASELINE=true` 收紧基线直至归零。
 */
class HardcodedChineseAuditTest {

    private val allowlistedFiles = setOf(
        "com/mica/music/util/MetadataSentinels.kt",
        // Non-UI CJK lyric credit/copyright regexes and device EQ package keywords:
        "com/mica/music/data/LyricDisplayRows.kt",
        "com/mica/music/data/LyricsMetadataFilter.kt",
        "com/mica/music/util/AudioEnvironmentDiagnostics.kt",
    )

    @Test
    fun hardcodedChineseLiteralsDoNotExceedTrackedBaseline() {
        val mainJavaRoot = findMainJavaRoot()
        val baselineFile = findBaselineFile()

        val currentCounts = sortedMapOf<String, Int>()
        mainJavaRoot.walkTopDown()
            .filter { it.isFile && it.extension == "kt" }
            .forEach { file ->
                val relPath = file.relativeTo(mainJavaRoot).invariantSeparatorsPath
                if (relPath in allowlistedFiles) return@forEach
                val count = countHardcodedChineseLiterals(file.readText())
                if (count > 0) {
                    currentCounts[relPath] = count
                }
            }

        if (System.getProperty("mica.i18n.updateBaseline") == "true" ||
            System.getenv("MICA_I18N_UPDATE_BASELINE") == "true"
        ) {
            baselineFile.parentFile?.mkdirs()
            val header = "# Auto-generated hardcoded Chinese literal baseline (path=count)\n" +
                "# Total files: ${currentCounts.size}, Total literals: ${currentCounts.values.sum()}\n"
            val body = currentCounts.entries.joinToString("\n") { (path, count) -> "$path=$count" }
            baselineFile.writeText(header + body + "\n", Charsets.UTF_8)
            return
        }

        assertTrue(
            "Missing hardcoded Chinese audit baseline: ${baselineFile.absolutePath}. " +
                "Run with MICA_I18N_UPDATE_BASELINE=true to generate.",
            baselineFile.isFile,
        )

        val baseline = baselineFile.readLines()
            .map(String::trim)
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .associate { line ->
                val sep = line.lastIndexOf('=')
                require(sep > 0) { "Malformed baseline line: $line" }
                line.substring(0, sep) to line.substring(sep + 1).toInt()
            }

        val regressions = mutableListOf<String>()
        currentCounts.forEach { (path, actual) ->
            val allowed = baseline[path]
            when {
                allowed == null -> regressions += "NEW file with hardcoded Chinese: $path ($actual)"
                actual > allowed -> regressions += "INCREASED hardcoded Chinese in $path: $actual > baseline $allowed"
            }
        }

        assertTrue(
            "Hardcoded Chinese regression detected (move user-facing copy to res/values/strings*.xml + res/values-zh/strings*.xml):\n" +
                regressions.joinToString("\n"),
            regressions.isEmpty(),
        )
    }

    private fun countHardcodedChineseLiterals(source: String): Int {
        var count = 0
        var i = 0
        val n = source.length
        var inString = false
        var inTripleString = false
        var inChar = false
        var blockCommentDepth = 0
        var currentLiteralHasCjk = false

        while (i < n) {
            val c = source[i]
            val next = if (i + 1 < n) source[i + 1] else '\u0000'

            if (blockCommentDepth > 0) {
                if (c == '/' && next == '*') {
                    blockCommentDepth++
                    i += 2
                } else if (c == '*' && next == '/') {
                    blockCommentDepth--
                    i += 2
                } else {
                    i++
                }
                continue
            }

            if (inTripleString) {
                if (c == '"' && i + 2 < n && source[i + 1] == '"' && source[i + 2] == '"') {
                    if (currentLiteralHasCjk) count++
                    inTripleString = false
                    currentLiteralHasCjk = false
                    i += 3
                } else {
                    if (isCjk(c)) currentLiteralHasCjk = true
                    i++
                }
                continue
            }

            if (inString) {
                if (c == '\\' && i + 1 < n) {
                    if (isCjk(source[i + 1])) currentLiteralHasCjk = true
                    i += 2
                } else if (c == '"') {
                    if (currentLiteralHasCjk) count++
                    inString = false
                    currentLiteralHasCjk = false
                    i++
                } else {
                    if (isCjk(c)) currentLiteralHasCjk = true
                    i++
                }
                continue
            }

            if (inChar) {
                if (c == '\\' && i + 1 < n) {
                    i += 2
                } else {
                    if (c == '\'') inChar = false
                    i++
                }
                continue
            }

            if (c == '/' && next == '/') {
                while (i < n && source[i] != '\n') i++
                continue
            }
            if (c == '/' && next == '*') {
                blockCommentDepth = 1
                i += 2
                continue
            }
            if (c == '"' && i + 2 < n && source[i + 1] == '"' && source[i + 2] == '"') {
                inTripleString = true
                currentLiteralHasCjk = false
                i += 3
                continue
            }
            if (c == '"') {
                inString = true
                currentLiteralHasCjk = false
                i++
                continue
            }
            if (c == '\'') {
                inChar = true
                i++
                continue
            }

            i++
        }
        return count
    }

    private fun isCjk(c: Char): Boolean = c in '\u4E00'..'\u9FFF'

    private fun findMainJavaRoot(): File {
        val userDir = requireNotNull(System.getProperty("user.dir"))
        var current = File(userDir).absoluteFile
        repeat(8) {
            listOf(
                File(current, "app/src/main/java"),
                File(current, "src/main/java"),
            ).firstOrNull { File(it, "com/mica/music/data").isDirectory }?.let { return it }
            current = current.parentFile ?: return@repeat
        }
        error("Unable to locate app/src/main/java from ${System.getProperty("user.dir")}")
    }

    private fun findBaselineFile(): File {
        val mainJavaRoot = findMainJavaRoot()
        val srcRoot = requireNotNull(mainJavaRoot.parentFile?.parentFile)
        return File(srcRoot, "test/resources/i18n/hardcoded_chinese_baseline.txt")
    }
}
