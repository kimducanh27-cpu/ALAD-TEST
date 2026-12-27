package com.alad.app.core.subtitle

import com.alad.app.data.repository.DubbingSessionRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RollingSubtitleBufferTest {

    @Before
    fun resetRepo() {
        DubbingSessionRepository.resetSession()
        DubbingSessionRepository.setSubtitleOverlayVisibility(true)
    }

    @Test
    fun e3_01_sixChunksRetainStrictlyThreeCompletedVietnameseSentences() {
        val buf = RollingSubtitleBuffer()
        val chunks = listOf(
            "Chào bạn,",
            " đây là",
            " bài kiểm tra.",
            " Câu thứ hai.",
            " Câu thứ ba.",
            " Câu thứ tư."
        )
        chunks.forEachIndexed { idx, chunk ->
            buf.append(chunk, 1_000L + idx * 500L)
        }
        assertEquals(
            listOf("Câu thứ hai.", "Câu thứ ba.", "Câu thứ tư."),
            buf.getLines(RollingSubtitleBuffer.SUBTITLE_STAGE_GRAPHEMES)
        )
    }

    @Test
    fun e3_02_idlePauseSplitsRowsWithIndependentSourceAndTranslatedTimers() {
        val translated = RollingSubtitleBuffer()
        val source = RollingSubtitleBuffer()

        translated.append("Xin chào các bạn", 1_000L)
        source.append("Hello everyone", 1_000L)
        source.append("today is nice", 2_200L) // 1,200ms delta -> same row
        translated.append("Hôm nay trời đẹp", 3_000L) // 2,000ms delta -> new row

        assertEquals(
            listOf("Xin chào các bạn", "Hôm nay trời đẹp"),
            translated.getLines(RollingSubtitleBuffer.SUBTITLE_STAGE_GRAPHEMES)
        )
        assertEquals(
            listOf("Hello everyone today is nice"),
            source.getLines(RollingSubtitleBuffer.SUBTITLE_STAGE_GRAPHEMES)
        )
    }

    @Test
    fun e3_03_numericInitialGuardsAndDualWidth42vs32GraphemeWrapping() {
        val buf = RollingSubtitleBuffer()
        buf.append("Phiên bản v1.3.0 giá $0.01 và tỷ lệ 3.5 nhé.", 1_000L)
        val stageLines = buf.getLines(RollingSubtitleBuffer.SUBTITLE_STAGE_GRAPHEMES)
        val overlayLines = buf.getLines(RollingSubtitleBuffer.SUBTITLE_OVERLAY_GRAPHEMES)

        assertEquals("Phiên bản v1.3.0 giá $0.01 và tỷ lệ 3.5 nhé.", stageLines.joinToString(" "))
        assertTrue(stageLines.all { buf.toGraphemes(it).size <= 42 })
        assertTrue(overlayLines.all { buf.toGraphemes(it).size <= 32 })
        assertTrue(stageLines.size <= 3 && overlayLines.size <= 3)

        // Guard U.S. initial
        val usBuf = RollingSubtitleBuffer()
        usBuf.append("U.S. market rises today.", 1_000L)
        assertEquals(listOf("U.S. market rises today."), usBuf.getLines(42))

        // Hard-wrap 60-grapheme unbroken token
        val hardBuf = RollingSubtitleBuffer()
        hardBuf.append("a".repeat(60), 1_000L)
        assertEquals(listOf(42, 18), hardBuf.getLines(42).map { hardBuf.toGraphemes(it).size })
        assertEquals(listOf(32, 28), hardBuf.getLines(32).map { hardBuf.toGraphemes(it).size })

        // Combining marks (both NFC-precomposable and non-precomposable clusters) never split across boundary
        val combBuf = RollingSubtitleBuffer()
        val combiningToken = "e\u0301".repeat(40)
        combBuf.append(combiningToken, 1_000L)
        val combOverlay = combBuf.getLines(32)
        assertEquals(32, combBuf.toGraphemes(combOverlay[0]).size)
        assertEquals(8, combBuf.toGraphemes(combOverlay[1]).size)
        assertFalse("Combining mark split across line boundary", combOverlay[1].startsWith("\u0301"))

        val nonPrecompBuf = RollingSubtitleBuffer()
        val nonPrecompToken = "x\u0301".repeat(40)
        nonPrecompBuf.append(nonPrecompToken, 1_000L)
        val nonPrecompOverlay = nonPrecompBuf.getLines(32)
        assertEquals(32, nonPrecompBuf.toGraphemes(nonPrecompOverlay[0]).size)
        assertEquals(8, nonPrecompBuf.toGraphemes(nonPrecompOverlay[1]).size)
        assertFalse("Non-precomposable combining mark split", nonPrecompOverlay[1].startsWith("\u0301"))

        val stackedBuf = RollingSubtitleBuffer()
        stackedBuf.append("a\u0323\u0301".repeat(40), 1_000L)
        val stackedOverlay = stackedBuf.getLines(32)
        assertEquals(32, stackedBuf.toGraphemes(stackedOverlay[0]).size)
        assertEquals(8, stackedBuf.toGraphemes(stackedOverlay[1]).size)
        assertFalse(stackedOverlay[1].startsWith("\u0323") || stackedOverlay[1].startsWith("\u0301"))
    }

    @Test
    fun e3_04_cjkCollapsesSpacesWhileHangulAndAsciiPreserveSpaces() {
        val cjk = RollingSubtitleBuffer()
        cjk.append("これ は", 1_000L)
        cjk.append("テスト です", 1_300L)
        assertEquals(listOf("これはテストです"), cjk.getLines(42))

        val ko = RollingSubtitleBuffer()
        ko.append("안녕 하세요", 1_000L)
        assertEquals(listOf("안녕 하세요"), ko.getLines(42))

        val ascii = RollingSubtitleBuffer()
        ascii.append("ALAD Mobile", 1_000L)
        assertEquals(listOf("ALAD Mobile"), ascii.getLines(42))
    }

    @Test
    fun policy2A_overlayTogglePreservesRollingSubtitlesAtBothWidths() {
        DubbingSessionRepository.appendSubtitleText(
            "Phiên bản v1.3.0 giá $0.01 và tỷ lệ 3.5 giúp dịch trực tiếp rõ ràng hơn.",
            nowMs = 1_000L
        )
        DubbingSessionRepository.appendSourceSubtitleText(
            "Version v1.3.0 keeps live subtitles intact.",
            nowMs = 1_000L
        )

        val stageBefore = DubbingSessionRepository.liveSubtitleText.value
        val overlayBefore = DubbingSessionRepository.overlaySubtitleText.value
        assertTrue(stageBefore.isNotEmpty())
        assertTrue(overlayBefore.isNotEmpty())

        // Hide then re-show overlay -> Policy 2A must NOT clear subtitles
        DubbingSessionRepository.toggleSubtitleOverlayVisibility()
        assertFalse(DubbingSessionRepository.isSubtitleOverlayVisible.value)
        DubbingSessionRepository.toggleSubtitleOverlayVisibility()
        assertTrue(DubbingSessionRepository.isSubtitleOverlayVisible.value)

        assertEquals(stageBefore, DubbingSessionRepository.liveSubtitleText.value)
        assertEquals(overlayBefore, DubbingSessionRepository.overlaySubtitleText.value)

        DubbingSessionRepository.setSubtitleOverlayVisibility(false)
        DubbingSessionRepository.setSubtitleOverlayVisibility(true)
        assertEquals(stageBefore, DubbingSessionRepository.liveSubtitleText.value)
        assertEquals(overlayBefore, DubbingSessionRepository.overlaySubtitleText.value)
    }
}
