package com.mica.music.data

/**
 * Runtime-only, non-destructive filter that hides production credit / metadata lines
 * (lyricist, composer, arranger, producer, platform watermarks, leading "Title - Artist",
 * NetEase JSON credit rows, etc.) across heterogeneous local and remote lyric sources.
 *
 * Design invariants:
 * - Never mutates persisted Room `song_lyrics`; toggling the preference takes effect immediately.
 * - Uses contiguous head/tail scanning so lyric lines in the song body that happen to mention
 *   words like "作词" or "作曲" are never falsely stripped.
 * - Fails safe: if filtering would remove every line (e.g. instrumental-only notices or
 *   credit-only files), returns the original document unchanged.
 */
object LyricsMetadataFilter {

    private const val MAX_LONG_CREDIT_LINE_LENGTH = 120
    private const val MAX_SHORT_CREDIT_LINE_LENGTH = 48
    private const val MAX_TITLE_ARTIST_HEAD_INDEX = 1
    private const val MIN_PLAIN_LINES_FOR_FILTER = 4

    /** NetEase JSON metadata line embedded inside LRC/YRC payloads, e.g. `{"t":0,"c":[{"tx":"作词: "}...]}`. */
    private val neteaseJsonCreditPattern = Regex("""^\s*\{.*"c"\s*:\s*\[.*"tx"\s*:.*\}\s*$""")

    /** Explicit platform / copyright / contributor watermark lines safe to hide anywhere at head/tail. */
    private val watermarkPatterns = listOf(
        Regex("""(?i)QQ音乐享有本(?:翻译|歌词)作品的著作权"""),
        Regex("""(?i)本(?:歌词|翻译)由.*(?:提供|贡献|制作)"""),
        Regex("""(?i)未经.*(?:许可|授权).*不得(?:翻唱|翻录|使用|转载)"""),
        Regex("""(?i)^(?:歌词|翻译|罗马音|音译)?贡献者\s*[:：]"""),
        Regex("""(?i)^(?:腾讯音乐人|网易云音乐|QQ音乐|酷狗音乐|酷我音乐)\s*(?:出品|联合出品|版权所有)?$"""),
        Regex("""(?i)^(?:lyrics?\s+provided\s+by|powered\s+by|synced\s+by|lrc\s+by|made\s+by)\b"""),
        Regex("""(?i)\bmusixmatch\b"""),
    )

    private val decorativeDividerPattern = Regex("""^[\s\-_=~—–·•*#/+|]{3,}$""")

    private const val LONG_ROLE_TERMS =
        "作词|作詞|作曲|编曲|編曲|词曲|詞曲|填词|填詞|谱曲|譜曲|" +
            "制作人|製作人|联合制作人|聯合製作人|执行制作人|執行製作人|制作|製作|制作团队|製作團隊|" +
            "监制|監製|总监制|總監製|出品人|出品方|出品|发行|發行|发行方|發行方|联合发行|聯合發行|" +
            "统筹|統籌|企划|企劃|策划|策劃|营销|營銷|推广|推廣|宣传|宣傳|文案|封面|封面设计|封面設計|视觉|視覺|美工|" +
            "混音|混音师|混音師|混音室|混音棚|母带|母帶|母带工程|母帶工程|母带后期|母帶後期|母带处理|母帶處理|" +
            "录音|錄音|录音师|錄音師|录音棚|錄音棚|录音室|錄音室|人声录音|人聲錄音|人声编辑|人聲編輯|音频编辑|音頻編輯|修音|" +
            "配唱|配唱制作人|配唱製作人|和声|和聲|和声编写|和聲編寫|和声设计|和聲設計|伴唱|合音|合唱|" +
            "吉他|木吉他|电吉他|電吉他|箱琴|贝斯|貝斯|鼓|爵士鼓|架子鼓|打击乐|打擊樂|键盘|鍵盤|钢琴|鋼琴|合成器|" +
            "弦乐|弦樂|弦乐编写|弦樂編寫|弦乐监制|弦樂監製|小提琴|中提琴|大提琴|管弦乐|管弦樂|" +
            "笛子|竹笛|二胡|古筝|古箏|琵琶|唢呐|嗩吶|箫|簫|萨克斯|薩克斯|长笛|長笛|小号|小號|号角|" +
            "演唱|主唱|原唱|翻唱|歌手|艺人|藝人|演奏|乐队|樂隊|指挥|指揮|" +
            "鸣谢|鳴謝|特别鸣谢|特別鳴謝|版权|版權|词版权|詞版權|曲版权|曲版權|版权声明|版權聲明|" +
            "歌词翻译|歌詞翻譯|翻译|翻譯|校对|校對|时轴|時軸|时间轴|時間軸|" +
            "OP|SP|A&R|Vocal|Vocals|Lead\\s+Vocal|Backing\\s+Vocal|Backing\\s+Vocals|Harmony|" +
            "Lyricist|Lyrics|Lyric|Composer|Composed|Music|Arranger|Arrangement|Arranged|" +
            "Producer|Executive\\s+Producer|Co-Producer|Production|" +
            "Mixing|Mixed|Mix|Mastering|Mastered|Master|Recording|Recorded|Engineer|Studio|" +
            "Guitar|Bass|Drums|Piano|Keyboard|Strings|Synth|Synthesizer|" +
            "Publisher|Publishing|Copyright|Label|Artwork|Cover|Design|Translator|Translation|Romaji|Romanization|" +
            "ボーカル|ミックス|マスタリング|レコーディング|プロデューサー|ギター|ベース|ドラム|キーボード|ピアノ|" +
            "작사|작곡|편곡|보컬|프로듀서|믹싱|마스터링|녹음|코러스|기타|베이스|드럼|피아노"

    /**
     * Matches lines starting with one or more known credit role labels followed by an explicit
     * separator (`:`, `：`, `/`, `-`, `—`) and non-empty value. Supports optional wrapping brackets
     * such as `(作词：张三)` or `【作曲/编曲：李四】`.
     */
    private val longRoleLinePattern = Regex(
        """(?i)^[\s(\[（【《]*""" +
            """(?:$LONG_ROLE_TERMS)""" +
            """(?:\s*[/／&＆、,，·+]\s*(?:$LONG_ROLE_TERMS))*""" +
            """\s*(?:[:：]|[-—–]\s+|/\s+)(.*)$""",
    )

    /**
     * Matches English "X by Name" patterns, e.g. `Lyrics by ...`, `Composed & Arranged by ...`.
     */
    private val englishByLinePattern = Regex(
        """(?i)^[\s(\[（【]*(?:lyrics?|music|words|written|composed|arranged|produced|mixed|mastered|recorded|performed|sung|vocals?|translated)""" +
            """(?:\s*(?:&|and|/|,)\s*(?:lyrics?|music|words|written|composed|arranged|produced|mixed|mastered|recorded|performed|sung|vocals?|translated))*""" +
            """\s+by\s*[:：\-—]?\s*\S.*$""",
    )

    /**
     * Single-character CJK credit shorthand (`词:`, `曲:`, `唱:`, `编:`, `歌:`, `唄:`).
     * Requires an explicit colon immediately after the label (or combined labels like `词/曲：`)
     * to avoid false positives on regular lyrics.
     */
    private val shortRoleLinePattern = Regex(
        """^[\s(\[（【《]*(?:[词詞曲唱编編歌唄])(?:\s*[/／&＆、,，·]\s*[词詞曲唱编編歌唄])*\s*[:：]\s*\S.*$""",
    )

    /** Trailing parenthetical metadata suffix like `(Live)` / `（伴奏）` stripped for title comparison. */
    private val bracketSuffixPattern = Regex("""\s*[\(\[（【].*?[\)\]）】]\s*$""")
    private val normalizeStripPattern = Regex("""[\s\p{P}\p{S}]+""")
    private val titleArtistSplitPattern = Regex("""\s*(?:-|–|—|/|\|)\s*""")

    fun filter(
        document: LyricsDocument,
        songTitle: String? = null,
        songArtist: String? = null,
    ): LyricsDocument {
        val lines = document.lines
        if (lines.isEmpty()) return document

        val isUntimedPlain = document.format == LyricsFormat.PLAIN ||
            (lines.all { it.startMs == 0 } && lines.none { it.tokens.isNotEmpty() })
        if (isUntimedPlain && lines.size < MIN_PLAIN_LINES_FOR_FILTER) {
            return document
        }

        val texts = lines.map(::extractLineText)
        val hidden = BooleanArray(lines.size)

        val normTitle = normalizeForComparison(songTitle)
        val normArtist = normalizeForComparison(songArtist)

        // Contiguous head scan: stop at the first non-metadata lyric line.
        var head = 0
        while (head < lines.size) {
            val text = texts[head]
            val matchesHead = isStrongCreditOrWatermark(text) ||
                (head <= MAX_TITLE_ARTIST_HEAD_INDEX && isTitleArtistHeader(text, normTitle, normArtist)) ||
                (head > 0 && decorativeDividerPattern.matches(text))
            if (!matchesHead) break
            hidden[head] = true
            head++
        }

        // If the very first line equals songTitle exactly and is immediately followed by a confirmed
        // credit block, treat line 0 as a title header too.
        if (head == 0 && normTitle.isNotEmpty() && lines.size >= 2) {
            if (normalizeForComparison(texts[0]) == normTitle && isStrongCreditOrWatermark(texts[1])) {
                hidden[0] = true
                var idx = 1
                while (idx < lines.size) {
                    val text = texts[idx]
                    if (!isStrongCreditOrWatermark(text) && !decorativeDividerPattern.matches(text)) break
                    hidden[idx] = true
                    idx++
                }
            }
        }

        // Contiguous tail scan: stop at the last non-metadata lyric line.
        var tail = lines.lastIndex
        while (tail >= 0 && !hidden[tail]) {
            val text = texts[tail]
            val matchesTail = isStrongCreditOrWatermark(text) ||
                (tail < lines.lastIndex && hidden[tail + 1] && decorativeDividerPattern.matches(text))
            if (!matchesTail) break
            hidden[tail] = true
            tail--
        }

        var removedCount = 0
        for (flag in hidden) if (flag) removedCount++
        if (removedCount == 0 || removedCount == lines.size) {
            // Either nothing matched, or everything looked like metadata (fail-safe: keep original).
            return document
        }

        val kept = ArrayList<LyricLineNode>(lines.size - removedCount)
        for (i in lines.indices) {
            if (!hidden[i]) kept.add(lines[i])
        }
        return document.copy(lines = kept)
    }

    internal fun isCreditLine(text: String): Boolean = isStrongCreditOrWatermark(text)

    private fun extractLineText(node: LyricLineNode): String {
        val original = node.parts
            .filter { it.role == LyricTextRole.ORIGINAL }
            .joinToString(" ") { it.text.trim() }
            .trim()
        if (original.isNotEmpty()) return original

        val allParts = node.parts
            .joinToString(" ") { it.text.trim() }
            .trim()
        if (allParts.isNotEmpty()) return allParts

        return node.tokens.joinToString("") { it.text }.trim()
    }

    private fun isStrongCreditOrWatermark(rawText: String): Boolean {
        val text = rawText.trim()
        if (text.isEmpty()) return false
        if (neteaseJsonCreditPattern.matches(text)) return true
        if (watermarkPatterns.any { it.containsMatchIn(text) }) return true

        val firstLine = text.lineSequence().firstOrNull()?.trim().orEmpty()
        if (firstLine.isEmpty()) return false

        if (firstLine.length <= MAX_LONG_CREDIT_LINE_LENGTH) {
            val longMatch = longRoleLinePattern.matchEntire(firstLine)
            if (longMatch != null && longMatch.groupValues[1].trim().isNotEmpty()) {
                return true
            }
            if (englishByLinePattern.matches(firstLine)) {
                return true
            }
        }
        if (firstLine.length <= MAX_SHORT_CREDIT_LINE_LENGTH && shortRoleLinePattern.matches(firstLine)) {
            return true
        }
        return false
    }

    private fun isTitleArtistHeader(
        rawText: String,
        normTitle: String,
        normArtist: String,
    ): Boolean {
        if (normTitle.isEmpty() || normArtist.isEmpty()) return false
        val text = rawText.trim()
        if (text.length > MAX_LONG_CREDIT_LINE_LENGTH) return false

        val segments = titleArtistSplitPattern.split(text)
            .map(::normalizeForComparison)
            .filter { it.isNotEmpty() }
        if (segments.size < 2) return false

        val first = segments.first()
        val rest = segments.drop(1).joinToString("")
        val forwardMatch = (first == normTitle && artistMatches(rest, normArtist))
        val reverseMatch = (artistMatches(first, normArtist) && rest == normTitle)
        return forwardMatch || reverseMatch
    }

    private fun artistMatches(segmentNorm: String, normArtist: String): Boolean {
        if (segmentNorm.isEmpty() || normArtist.isEmpty()) return false
        return segmentNorm == normArtist ||
            (segmentNorm.length >= 2 && normArtist.contains(segmentNorm)) ||
            (normArtist.length >= 2 && segmentNorm.contains(normArtist))
    }

    private fun normalizeForComparison(value: String?): String {
        if (value.isNullOrBlank()) return ""
        val withoutSuffix = bracketSuffixPattern.replace(value.trim(), "")
        return normalizeStripPattern.replace(withoutSuffix.lowercase(), "")
    }
}
