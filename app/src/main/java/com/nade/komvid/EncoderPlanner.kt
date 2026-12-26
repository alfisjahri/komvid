package com.nade.komvid

import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Pure planning logic for encoder configuration, kept Android-free so it is
 * unit-testable. Added in the 0.1.2 crash fix: some MediaTek/Mali-G57 devices
 * force-close when handed encoder/GL configurations they cannot handle, so
 * dimensions, frame rate and fallback order are decided explicitly here
 * instead of being left to defaults.
 */
data class OutputSize(val width: Int, val height: Int)

/** Round [value] down to a multiple of [alignment] (at least one multiple). */
fun alignDown(value: Int, alignment: Int): Int {
    val safeAlignment = alignment.coerceAtLeast(1)
    val aligned = (value / safeAlignment) * safeAlignment
    return aligned.coerceAtLeast(safeAlignment)
}

/** Round [value] to the nearest even number, never below 2. */
fun evenDimension(value: Int): Int {
    val rounded = (value / 2.0).roundToInt() * 2
    return rounded.coerceAtLeast(2)
}

/**
 * Output dimensions for a target short side. Never upscales: if the target
 * short side is >= the source short side, the (evened) source size is kept,
 * which also lets the transcoder skip the GL Presentation effect entirely.
 * Both dimensions are evened; hardware encoders reject odd sizes.
 */
fun computeOutputSize(sourceWidth: Int, sourceHeight: Int, targetShortSide: Int): OutputSize {
    val srcW = sourceWidth.coerceAtLeast(2)
    val srcH = sourceHeight.coerceAtLeast(2)
    val shortSide = min(srcW, srcH)
    if (targetShortSide >= shortSide) {
        return OutputSize(evenDimension(srcW), evenDimension(srcH))
    }
    val scale = targetShortSide.toFloat() / shortSide.toFloat()
    return OutputSize(
        width = evenDimension((srcW * scale).roundToInt()),
        height = evenDimension((srcH * scale).roundToInt())
    )
}

/** True when no scaling is needed, so the Presentation (GL) effect can be skipped. */
fun isSameSize(output: OutputSize, sourceWidth: Int, sourceHeight: Int): Boolean =
    output.width == evenDimension(sourceWidth.coerceAtLeast(2)) &&
        output.height == evenDimension(sourceHeight.coerceAtLeast(2))

/**
 * Frame-rate cap handed to the encoder. Sources above 30 fps are capped to
 * 30 (many entry MediaTek encoders only guarantee size+rate up to 30 fps at
 * 720p/1080p); known rates at or below 30 pass through; unknown (<= 0)
 * returns 0 meaning "leave unset".
 */
fun capFrameRate(sourceFps: Int): Int = when {
    sourceFps <= 0 -> 0
    sourceFps > 30 -> 30
    else -> sourceFps
}

data class TranscodeAttempt(
    val mimeType: String,
    val usePresentation: Boolean,
    val forceSoftware: Boolean = false,
    val forceAacAudio: Boolean = false
)

/**
 * Retry order after an export failure: requested codec, then the other
 * codec, then both again without the GL Presentation effect and with AAC
 * audio forced (exotic source audio can break muxing), and finally software
 * H.264. Software H.265 is never used: it is far too slow; hardware H.264
 * is always preferred over it.
 */
fun fallbackAttempts(requestedMimeType: String, needsPresentation: Boolean): List<TranscodeAttempt> {
    val otherMimeType = if (requestedMimeType == MIME_HEVC) MIME_AVC else MIME_HEVC
    val attempts = mutableListOf<TranscodeAttempt>()
    fun add(attempt: TranscodeAttempt) {
        if (attempt !in attempts) attempts += attempt
    }
    add(TranscodeAttempt(requestedMimeType, needsPresentation))
    add(TranscodeAttempt(otherMimeType, needsPresentation))
    if (needsPresentation) {
        add(TranscodeAttempt(requestedMimeType, false, forceAacAudio = true))
        add(TranscodeAttempt(otherMimeType, false, forceAacAudio = true))
    }
    add(
        TranscodeAttempt(
            MIME_AVC,
            usePresentation = false,
            forceSoftware = true,
            forceAacAudio = true
        )
    )
    return attempts
}

/**
 * Safe-mode attempts after a previous export died without reporting back
 * (native crash breadcrumb): go straight to software H.264.
 */
fun safeModeAttempts(needsPresentation: Boolean): List<TranscodeAttempt> = listOf(
    TranscodeAttempt(
        MIME_AVC,
        usePresentation = needsPresentation,
        forceSoftware = true,
        forceAacAudio = true
    )
)

/** Bitrate for [toMimeType] derived from a bitrate chosen for [fromMimeType]. */
fun adjustedBitrateBps(bitrateBps: Int, fromMimeType: String, toMimeType: String): Int {
    if (fromMimeType == toMimeType) return bitrateBps
    // H.264 needs roughly 37% more bitrate than H.265 for comparable quality
    // (matches the target bitrate tables in VideoAnalyzer).
    val adjusted = if (toMimeType == MIME_AVC) bitrateBps * 1.37 else bitrateBps / 1.37
    return adjusted.roundToInt().coerceAtLeast(100_000)
}
