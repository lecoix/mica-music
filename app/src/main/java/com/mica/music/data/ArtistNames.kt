package com.mica.music.data

import androidx.annotation.StringRes
import com.mica.music.R
import com.mica.music.util.MetadataSentinels
import java.util.Locale

enum class ArtistSeparator(
    val storageValue: String,
    @get:StringRes val settingsLabelRes: Int,
) {
    COMMA("comma", R.string.artist_sep_comma),
    FULL_WIDTH_COMMA("full_width_comma", R.string.artist_sep_full_width_comma),
    SEMICOLON("semicolon", R.string.artist_sep_semicolon),
    FULL_WIDTH_SEMICOLON("full_width_semicolon", R.string.artist_sep_full_width_semicolon),
    AMPERSAND("ampersand", R.string.artist_sep_ampersand),
    MULTIPLICATION_SIGN("multiplication_sign", R.string.artist_sep_multiplication_sign),
    SLASH("slash", R.string.artist_sep_slash),
    FULL_WIDTH_SLASH("full_width_slash", R.string.artist_sep_full_width_slash),
    IDEOGRAPHIC_COMMA("ideographic_comma", R.string.artist_sep_ideographic_comma),
    PIPE("pipe", R.string.artist_sep_pipe),
    FEAT("feat", R.string.artist_sep_feat),
    FT("ft", R.string.artist_sep_ft),
    ;

    val token: String
        get() = when (this) {
            COMMA -> ","
            FULL_WIDTH_COMMA -> "，"
            SEMICOLON -> ";"
            FULL_WIDTH_SEMICOLON -> "；"
            AMPERSAND -> "&"
            MULTIPLICATION_SIGN -> "×"
            SLASH -> "/"
            FULL_WIDTH_SLASH -> "／"
            IDEOGRAPHIC_COMMA -> "、"
            PIPE -> "|"
            FEAT -> "feat."
            FT -> "ft."
        }

    companion object {
        val defaults: Set<ArtistSeparator> = setOf(SLASH, FULL_WIDTH_SLASH, PIPE)

        fun fromStorage(value: String): ArtistSeparator? =
            entries.firstOrNull { it.storageValue == value }
    }
}

data class ArtistSplitConfig(
    val enabledSeparators: Set<ArtistSeparator> = ArtistSeparator.defaults,
    val whitelist: List<String> = emptyList(),
)

internal fun ArtistSplitConfig.cacheKey(): String = buildString {
    // v2 drops language-dependent album artist summaries from the browse cache.
    append("v2;separators:")
    enabledSeparators.map(ArtistSeparator::storageValue).sorted().forEach { value ->
        append(value.length).append(':').append(value)
    }
    append(";whitelist:")
    whitelist.map { it.trim().lowercase(Locale.ROOT) }.filter(String::isNotEmpty).sorted().forEach { value ->
        append(value.length).append(':').append(value)
    }
}

/** 原始标签保存在 [Song.artist]；这里只负责按当前设置拆分、匹配与展示。 */
object ArtistNames {

    private const val UNKNOWN = MetadataSentinels.PERSISTED_UNKNOWN_ARTIST_ALT
    internal const val MAX_ARTISTS_PER_TAG = 32
    private val LEGACY_SEPARATOR_PATTERN = Regex("""\s*(?:/|／|\|)\s*""")

    private data class Rules(
        val config: ArtistSplitConfig,
        val splitPattern: Regex?,
        val whitelistKeys: Set<String>,
        val legacyWhitelistKeys: Set<String>,
    )

    @Volatile
    private var rules = buildRules(ArtistSplitConfig())

    fun configure(config: ArtistSplitConfig) {
        rules = buildRules(config.normalized())
    }

    fun currentConfig(): ArtistSplitConfig = rules.config

    /** 规范展示：已启用的分隔符统一显示为 `A / B`。 */
    fun normalizeDisplay(raw: String): String = split(raw).joinToString(" / ")

    fun split(raw: String): List<String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return listOf(UNKNOWN)
        val current = rules
        val key = trimmed.lowercase(Locale.ROOT)
        if (
            key in current.whitelistKeys ||
            (" / " in trimmed && legacyWhitelistKey(trimmed) in current.legacyWhitelistKeys)
        ) {
            return listOf(trimmed)
        }
        val pattern = current.splitPattern ?: return listOf(trimmed)
        return trimmed.split(pattern, limit = MAX_ARTISTS_PER_TAG)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .ifEmpty { listOf(UNKNOWN) }
    }

    fun contains(raw: String, artistName: String): Boolean =
        split(raw).any { it.equals(artistName, ignoreCase = true) }

    fun primary(raw: String): String = split(raw).first()

    fun matchesSearch(raw: String, queryLower: String): Boolean {
        if (raw.lowercase(Locale.ROOT).contains(queryLower)) return true
        return split(raw).any { it.lowercase(Locale.ROOT).contains(queryLower) }
    }

    private fun buildRules(config: ArtistSplitConfig): Rules {
        val punctuation = config.enabledSeparators
            .filterNot { it == ArtistSeparator.FEAT || it == ArtistSeparator.FT }
            .joinToString("|") { Regex.escape(it.token) }
            .takeIf { it.isNotEmpty() }
            ?.let { "\\s*(?:$it)\\s*" }
        val words = buildList {
            if (ArtistSeparator.FEAT in config.enabledSeparators) add("feat\\.")
            if (ArtistSeparator.FT in config.enabledSeparators) add("ft\\.")
        }.joinToString("|")
            .takeIf { it.isNotEmpty() }
            ?.let { "\\s+(?i:$it)\\s*" }
        val pattern = listOfNotNull(words, punctuation)
            .joinToString("|")
            .takeIf { it.isNotEmpty() }
            ?.let(::Regex)
        return Rules(
            config = config,
            splitPattern = pattern,
            whitelistKeys = config.whitelist.mapTo(linkedSetOf()) { it.lowercase(Locale.ROOT) },
            // 旧版本曾把 /、／、| 都写成 " / "；兼容这些已无法无损还原的缓存值。
            legacyWhitelistKeys = config.whitelist.mapTo(linkedSetOf(), ::legacyWhitelistKey),
        )
    }

    private fun legacyWhitelistKey(value: String): String = value
        .trim()
        .lowercase(Locale.ROOT)
        .replace(LEGACY_SEPARATOR_PATTERN, "/")

    private fun ArtistSplitConfig.normalized(): ArtistSplitConfig = copy(
        enabledSeparators = enabledSeparators.toSet(),
        whitelist = whitelist
            .map(String::trim)
            .filter(String::isNotEmpty)
            .distinctBy { it.lowercase(Locale.ROOT) },
    )
}
