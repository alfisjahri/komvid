package com.nade.komvid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EncoderPlannerTest {

    @Test
    fun evenDimension_roundsToEven() {
        assertEquals(720, evenDimension(720))
        assertEquals(720, evenDimension(719))
        assertEquals(722, evenDimension(721))
        assertEquals(2, evenDimension(1))
    }

    @Test
    fun alignDown_roundsDownToAlignment() {
        assertEquals(1280, alignDown(1280, 16))
        assertEquals(1264, alignDown(1279, 16))
        assertEquals(718, alignDown(719, 2))
        assertEquals(16, alignDown(8, 16))
    }

    @Test
    fun computeOutputSize_landscapeDownscale() {
        assertEquals(OutputSize(1280, 720), computeOutputSize(1920, 1080, 720))
    }

    @Test
    fun computeOutputSize_portraitDownscale() {
        assertEquals(OutputSize(720, 1280), computeOutputSize(1080, 1920, 720))
    }

    @Test
    fun computeOutputSize_sameResolutionKeepsSourceSize() {
        val size = computeOutputSize(1280, 720, 720)
        assertEquals(OutputSize(1280, 720), size)
        assertTrue(isSameSize(size, 1280, 720))
    }

    @Test
    fun computeOutputSize_neverUpscales() {
        assertEquals(OutputSize(854, 480), computeOutputSize(854, 480, 1080))
    }

    @Test
    fun computeOutputSize_oddAspectProducesEvenDimensions() {
        val size = computeOutputSize(1919, 1079, 720)
        assertEquals(0, size.width % 2)
        assertEquals(0, size.height % 2)
        assertFalse(isSameSize(size, 1919, 1079))
    }

    @Test
    fun capFrameRate_capsAbove30() {
        assertEquals(30, capFrameRate(60))
        assertEquals(30, capFrameRate(120))
        assertEquals(30, capFrameRate(30))
        assertEquals(24, capFrameRate(24))
        assertEquals(0, capFrameRate(0))
        assertEquals(0, capFrameRate(-1))
    }

    @Test
    fun fallbackAttempts_withPresentationTriesOtherCodecThenNoGl() {
        assertEquals(
            listOf(
                TranscodeAttempt(MIME_HEVC, true),
                TranscodeAttempt(MIME_AVC, true),
                TranscodeAttempt(MIME_HEVC, false, forceAacAudio = true),
                TranscodeAttempt(MIME_AVC, false, forceAacAudio = true),
                TranscodeAttempt(MIME_AVC, false, forceSoftware = true, forceAacAudio = true)
            ),
            fallbackAttempts(MIME_HEVC, needsPresentation = true)
        )
    }

    @Test
    fun fallbackAttempts_withoutPresentationOnlySwapsCodec() {
        assertEquals(
            listOf(
                TranscodeAttempt(MIME_AVC, false),
                TranscodeAttempt(MIME_HEVC, false),
                TranscodeAttempt(MIME_AVC, false, forceSoftware = true, forceAacAudio = true)
            ),
            fallbackAttempts(MIME_AVC, needsPresentation = false)
        )
    }

    @Test
    fun safeModeAttempts_softwareH264Only() {
        assertEquals(
            listOf(TranscodeAttempt(MIME_AVC, true, forceSoftware = true, forceAacAudio = true)),
            safeModeAttempts(needsPresentation = true)
        )
    }

    @Test
    fun adjustedBitrateBps_scalesBetweenCodecs() {
        assertEquals(1_500_000, adjustedBitrateBps(1_500_000, MIME_HEVC, MIME_HEVC))
        assertEquals(2_055_000, adjustedBitrateBps(1_500_000, MIME_HEVC, MIME_AVC))
        assertEquals(1_500_000, adjustedBitrateBps(2_055_000, MIME_AVC, MIME_HEVC))
    }
}
