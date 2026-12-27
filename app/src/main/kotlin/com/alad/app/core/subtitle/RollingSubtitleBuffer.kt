package com.alad.app.core.subtitle

import java.text.Normalizer
import java.text.BreakIterator as JavaBreakIterator

fun interface GraphemeSegmenter {
    fun segment(text: String): List<String>
}

object DefaultGraphemeSegmenter : GraphemeSegmenter {
    override fun segment(text: String): List<String> {
        if (text.isEmpty()) return emptyList()
        val icuResult = runCatching {
            val iterator = android.icu.text.BreakIterator.getCharacterInstance() ?: return@runCatching null
            iterator.setText(text)
            val result = ArrayList<String>(text.length)
            var start = iterator.first()
            var end = iterator.next()
            while (end != android.icu.text.BreakIterator.DONE) {
                result.add(text.substring(start, end))
                start = end
                end = iterator.next()
            }
            result
        }.getOrNull()

        if (icuResult != null) return icuResult

        val fallback = JavaBreakIterator.getCharacterInstance()
        fallback.setText(text)
        val result = ArrayList<String>(text.length)
        var start = fallback.first()
        var end = fallback.next()
        while (end != JavaBreakIterator.DONE) {
            result.add(text.substring(start, end))
            start = end
            end = fallback.next()
        }
        return result
    }
}

class RollingSubtitleBuffer(
    private val segmenter: GraphemeSegmenter = DefaultGraphemeSegmenter
) {
    companion object {
        const val SUBTITLE_MAX_ROWS = 3
        const val SUBTITLE_STAGE_GRAPHEMES = 42
        const val SUBTITLE_OVERLAY_GRAPHEMES = 32
        const val SUBTITLE_IDLE_SPLIT_MS = 2_000L
        private const val MAX_SEGMENTS_RETAINED = 16

        private const val CJK_NON_HANGUL_CLASS =
            "\\u3000-\\u303F\\u3040-\\u309F\\u30A0-\\u30FF\\u4E00-\\u9FFF\\uFF00-\\uFFEF"

        private val INTER_CJK_SPACE_RE = Regex("([$CJK_NON_HANGUL_CLASS])\\s+(?=[$CJK_NON_HANGUL_CLASS])")
        private val LEADING_PUNCT_RE = Regex("^[,.;:!?。！？、）)\\]}]")
        private val LEADING_SPACES_RE = Regex("^[ \\t]+")

        fun collapseCjkSpaces(text: String): String {
            val normalized = if (Normalizer.isNormalized(text, Normalizer.Form.NFC)) {
                text
            } else {
                Normalizer.normalize(text, Normalizer.Form.NFC)
            }
            if (!hasCjkFollowedByWhitespace(normalized)) {
                return normalized
            }
            return INTER_CJK_SPACE_RE.replace(normalized, "$1")
        }

        private fun hasCjkFollowedByWhitespace(text: String): Boolean {
            val len = text.length
            if (len < 3) return false
            for (i in 0 until len - 2) {
                if (isCjkChar(text[i]) && text[i + 1].isWhitespace()) {
                    return true
                }
            }
            return false
        }

        private fun isCjkChar(c: Char): Boolean {
            return c in '\u3000'..'\u303F' ||
                c in '\u3040'..'\u309F' ||
                c in '\u30A0'..'\u30FF' ||
                c in '\u4E00'..'\u9FFF' ||
                c in '\uFF00'..'\uFFEF'
        }

        private fun isSentencePunct(c: Char): Boolean {
            return c == '.' || c == '!' || c == '?' || c == '。' || c == '！' || c == '？'
        }

        private fun isFullWidthSentencePunct(c: Char): Boolean {
            return c == '。' || c == '！' || c == '？'
        }

        private fun isSingleUppercaseInitial(text: String, dotIndex: Int): Boolean {
            if (dotIndex <= 0) return false
            val prev = text[dotIndex - 1]
            if (prev !in 'A'..'Z') return false
            if (dotIndex == 1) return true
            val beforePrev = text[dotIndex - 2]
            return beforePrev.isWhitespace() || beforePrev == '.' || beforePrev == '(' || beforePrev == '"'
        }

        private fun splitCompletedSentences(input: String): Pair<List<String>, String> {
            val completed = mutableListOf<String>()
            var segStart = 0
            var i = 0

            while (i < input.length) {
                val ch = input[i]
                if (ch == '\n') {
                    val piece = input.substring(segStart, i).trim()
                    if (piece.isNotEmpty()) completed.add(piece)
                    segStart = i + 1
                    i = segStart
                    continue
                }
                if (!isSentencePunct(ch)) {
                    i++
                    continue
                }

                var tokenEnd = i + 1
                var allFullWidth = isFullWidthSentencePunct(ch)
                while (tokenEnd < input.length && isSentencePunct(input[tokenEnd])) {
                    if (!isFullWidthSentencePunct(input[tokenEnd])) {
                        allFullWidth = false
                    }
                    tokenEnd++
                }

                val nextChar = if (tokenEnd < input.length) input[tokenEnd] else null
                val followedByBoundary = tokenEnd == input.length ||
                    (nextChar != null && nextChar.isWhitespace()) ||
                    (allFullWidth && nextChar != null && isCjkChar(nextChar))

                val prevChar = if (i > 0) input[i - 1] else null
                val precededByDigit = prevChar != null && prevChar in '0'..'9'
                val precededByInitial = ch == '.' && isSingleUppercaseInitial(input, i)

                if (followedByBoundary && !precededByDigit && !precededByInitial) {
                    val piece = input.substring(segStart, tokenEnd).trim()
                    if (piece.isNotEmpty()) completed.add(piece)
                    segStart = tokenEnd
                    while (segStart < input.length && input[segStart] == ' ') {
                        segStart++
                    }
                    i = segStart
                    continue
                }

                i = tokenEnd
            }

            return completed to input.substring(segStart)
        }
    }

    private class SegmentEntry(val text: String) {
        private var width1: Int = -1
        private var lines1: List<String>? = null
        private var width2: Int = -1
        private var lines2: List<String>? = null

        fun getWrapped(limit: Int, compute: (String, Int) -> List<String>): List<String> {
            if (width1 == limit) {
                lines1?.let { return it }
            }
            if (width2 == limit) {
                lines2?.let { return it }
            }
            val computed = compute(text, limit)
            if (width1 == -1) {
                width1 = limit
                lines1 = computed
            } else {
                width2 = limit
                lines2 = computed
            }
            return computed
        }
    }

    private val segments = mutableListOf<SegmentEntry>()
    private var activeSegment = ""
    private var lastChunkMs: Long? = null

    fun append(rawChunk: String, nowMs: Long) {
        if (rawChunk.isEmpty()) return
        val chunk = collapseCjkSpaces(rawChunk)
        if (chunk.isEmpty()) return

        val lastMs = lastChunkMs
        if (lastMs != null &&
            nowMs - lastMs >= SUBTITLE_IDLE_SPLIT_MS &&
            activeSegment.trim().isNotEmpty()
        ) {
            segments.add(SegmentEntry(activeSegment.trim()))
            activeSegment = ""
        }

        if (activeSegment.isEmpty()) {
            activeSegment = chunk.replace(LEADING_SPACES_RE, "")
        } else {
            val prevChar = activeSegment[activeSegment.length - 1]
            val nextChar = chunk[0]
            val prevIsSpaceOrCjk = prevChar.isWhitespace() || isCjkChar(prevChar)
            val nextIsSpaceOrPunct = nextChar.isWhitespace() || LEADING_PUNCT_RE.containsMatchIn(chunk)

            activeSegment = if (!prevIsSpaceOrCjk && !nextIsSpaceOrPunct && !isCjkChar(nextChar)) {
                "$activeSegment $chunk"
            } else {
                "$activeSegment$chunk"
            }
            activeSegment = collapseCjkSpaces(activeSegment)
        }

        lastChunkMs = nowMs

        val (completed, remainder) = splitCompletedSentences(activeSegment)
        if (completed.isNotEmpty()) {
            for (sentence in completed) {
                segments.add(SegmentEntry(sentence))
            }
            activeSegment = remainder.replace(LEADING_SPACES_RE, "")
        }

        while (segments.size > MAX_SEGMENTS_RETAINED) {
            segments.removeAt(0)
        }
    }

    fun getLines(maxGraphemes: Int = SUBTITLE_STAGE_GRAPHEMES): List<String> {
        val limit = maxGraphemes.coerceAtLeast(1)
        val wrapped = mutableListOf<String>()
        for (entry in segments) {
            wrapped.addAll(entry.getWrapped(limit, ::wrapSegmentByGraphemes))
        }
        val activeTrimmed = activeSegment.trim()
        if (activeTrimmed.isNotEmpty()) {
            wrapped.addAll(wrapSegmentByGraphemes(activeTrimmed, limit))
        }
        return if (wrapped.size > SUBTITLE_MAX_ROWS) {
            wrapped.takeLast(SUBTITLE_MAX_ROWS)
        } else {
            wrapped
        }
    }

    fun getText(maxGraphemes: Int = SUBTITLE_STAGE_GRAPHEMES): String {
        return getLines(maxGraphemes).joinToString("\n")
    }

    fun clear() {
        segments.clear()
        activeSegment = ""
        lastChunkMs = null
    }

    fun toGraphemes(text: String): List<String> = segmenter.segment(text)

    fun wrapSegmentByGraphemes(segment: String, maxGraphemes: Int): List<String> {
        val trimmed = segment.trim()
        if (trimmed.isEmpty()) return emptyList()
        val limit = maxGraphemes.coerceAtLeast(1)
        val graphemes = segmenter.segment(trimmed)
        if (graphemes.size <= limit) return listOf(trimmed)

        val lines = mutableListOf<String>()
        var cursor = 0

        while (cursor < graphemes.size) {
            while (cursor < graphemes.size && graphemes[cursor].isBlank()) {
                cursor++
            }
            if (cursor >= graphemes.size) break

            val remaining = graphemes.size - cursor
            if (remaining <= limit) {
                val tail = graphemes.subList(cursor, graphemes.size).joinToString("").trimEnd()
                if (tail.isNotEmpty()) lines.add(tail)
                break
            }

            var splitAt = -1
            if (graphemes[cursor + limit].isBlank()) {
                splitAt = cursor + limit
            } else {
                for (j in (cursor + limit - 1) downTo (cursor + 1)) {
                    if (graphemes[j].isBlank()) {
                        splitAt = j
                        break
                    }
                }
            }

            if (splitAt > cursor) {
                val line = graphemes.subList(cursor, splitAt).joinToString("").trimEnd()
                if (line.isNotEmpty()) lines.add(line)
                cursor = splitAt + 1
            } else {
                val hardLine = graphemes.subList(cursor, cursor + limit).joinToString("")
                if (hardLine.isNotEmpty()) lines.add(hardLine)
                cursor += limit
            }
        }

        return lines
    }
}
