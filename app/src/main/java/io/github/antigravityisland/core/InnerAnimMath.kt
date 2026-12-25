package io.github.antigravityisland.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max

/**
 * Pure Kotlin math for cohesive, physically synchronized inner-island animations.
 * Avoids `android.*` imports so JVM unit tests run without the Android runtime.
 */
object InnerAnimMath {

    const val STYLE_OFF = 0
    const val STYLE_BREATHE = 1
    const val STYLE_SYNC_SWEEP = 2
    const val STYLE_AURORA_ORBIT = 3

    const val SWEEP_ACTIVE_FRACTION = 0.42f

    /** ~30fps for slow 3.6s-5.2s ambient breathe/orbit glows (lets LTPO drop refresh rate). */
    const val AMBIENT_FRAME_INTERVAL_MS = 33L

    /** ~60fps while the specular sweep beam is actively crossing the pill/card. */
    const val SWEEP_FRAME_INTERVAL_MS = 16L

    /** Lightweight stale-view poll cap during the calm rest window between sweeps. */
    const val REST_POLL_CAP_MS = 400L

    private const val TWO_PI = 2.0 * PI

    data class SweepBeam(
        val startX: Float,
        val bandWidth: Float,
        val tiltY: Float,
    )

    data class FrameDecision(
        val shouldRedraw: Boolean,
        val nextDelayMs: Long,
        val inRestWindow: Boolean,
    )

    fun cycleDurationMs(style: Int): Long = when (style) {
        STYLE_BREATHE -> 3_600L
        STYLE_SYNC_SWEEP -> 4_400L
        STYLE_AURORA_ORBIT -> 5_200L
        else -> 3_600L
    }

    /** Normalized `[0f, 1f)` cycle phase from monotonic elapsed milliseconds. */
    fun phaseForElapsed(elapsedMs: Long, durationMs: Long): Float {
        if (durationMs <= 0L) return 0f
        var rem = elapsedMs % durationMs
        if (rem < 0L) rem += durationMs
        return (rem.toFloat() / durationMs.toFloat()).coerceIn(0f, 0.999999f)
    }

    /**
     * Determines whether a frame should redraw and how long the paced animation loop may sleep.
     */
    fun evaluateFramePacing(style: Int, phase: Float, wasInRest: Boolean): FrameDecision = when (style) {
        STYLE_BREATHE, STYLE_AURORA_ORBIT -> FrameDecision(
            shouldRedraw = true,
            nextDelayMs = AMBIENT_FRAME_INTERVAL_MS,
            inRestWindow = false,
        )
        STYLE_SYNC_SWEEP -> {
            val p = if (phase.isFinite()) {
                var norm = phase % 1f
                if (norm < 0f) norm += 1f
                norm
            } else {
                0f
            }
            if (p <= SWEEP_ACTIVE_FRACTION) {
                FrameDecision(
                    shouldRedraw = true,
                    nextDelayMs = SWEEP_FRAME_INTERVAL_MS,
                    inRestWindow = false,
                )
            } else {
                val remainingMs = ((1f - p) * cycleDurationMs(STYLE_SYNC_SWEEP))
                    .toLong()
                    .coerceAtLeast(SWEEP_FRAME_INTERVAL_MS)
                val sleepMs = minOf(remainingMs, REST_POLL_CAP_MS)
                FrameDecision(
                    shouldRedraw = !wasInRest,
                    nextDelayMs = sleepMs,
                    inRestWindow = true,
                )
            }
        }
        else -> FrameDecision(
            shouldRedraw = false,
            nextDelayMs = 0L,
            inRestWindow = true,
        )
    }

    /** Smooth periodic 0 -> 1 -> 0 breathing factor for a normalized cycle phase. */
    fun breathFactor(phase: Float): Float {
        if (!phase.isFinite()) return 0f
        var p = phase % 1f
        if (p < 0f) p += 1f
        return ((1.0 - cos(p * TWO_PI)) * 0.5).toFloat().coerceIn(0f, 1f)
    }

    fun easeInOutCubic(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return if (x < 0.5f) {
            4f * x * x * x
        } else {
            val inv = -2f * x + 2f
            1f - (inv * inv * inv) / 2f
        }
    }

    /**
     * Computes the single host-space diagonal specular beam during `0..SWEEP_ACTIVE_FRACTION`,
     * or returns `null` during the calm rest interval.
     */
    fun computeSweepBeam(
        phase: Float,
        hostWidth: Float,
        hostHeight: Float,
        density: Float,
        isExpanded: Boolean,
    ): SweepBeam? {
        if (!phase.isFinite() || hostWidth <= 1f || hostHeight <= 0f) return null
        if (phase < 0f || phase > SWEEP_ACTIVE_FRACTION) return null
        val safeDensity = if (density.isFinite() && density > 0f) density else 1f
        val bandWidth = max(hostWidth * (if (isExpanded) 0.32f else 0.30f), 44f * safeDensity)
        val tiltY = hostHeight * (if (isExpanded) 0.22f else 0.18f)
        val eased = easeInOutCubic((phase / SWEEP_ACTIVE_FRACTION).coerceIn(0f, 1f))
        val startX = -bandWidth + (hostWidth + bandWidth * 2f) * eased
        return SweepBeam(startX = startX, bandWidth = bandWidth, tiltY = tiltY)
    }

    /**
     * Exact optical center X of `LinearGradient(0, 0, bandWidth, tiltY)` translated by `beam.startX`
     * evaluated at row `yInHost`.
     */
    fun beamCenterXAtY(beam: SweepBeam, yInHost: Float): Float {
        if (beam.bandWidth <= 0f) return beam.startX
        return beam.startX +
            0.5f * beam.bandWidth +
            (0.5f * beam.tiltY * beam.tiltY - beam.tiltY * yInHost) / beam.bandWidth
    }

    /**
     * Computes the TextView-local `Matrix.setTranslate(tx, 0f)` offset for a horizontal gradient of
     * width `beam.bandWidth` so its center aligns physically with [beam] at `(textLeftInHost, textCenterYInHost)`.
     * Returns `null` when the beam does not overlap the text bounds.
     */
    fun textBeamTranslateX(
        beam: SweepBeam,
        textLeftInHost: Float,
        textWidth: Float,
        textCenterYInHost: Float,
    ): Float? {
        if (textWidth <= 1f || beam.bandWidth <= 0f) return null
        val effectiveStartX = beamCenterXAtY(beam, textCenterYInHost) - 0.5f * beam.bandWidth
        val effectiveEndX = effectiveStartX + beam.bandWidth
        if (effectiveEndX <= textLeftInHost || effectiveStartX >= textLeftInHost + textWidth) {
            return null
        }
        return effectiveStartX - textLeftInHost
    }

    /**
     * Smooth 0..1 pulse peaking when the optical center of [beam] crosses `(logoCenterXInHost, logoCenterYInHost)`.
     */
    fun logoBeamPulse(
        beam: SweepBeam,
        logoCenterXInHost: Float,
        logoCenterYInHost: Float,
    ): Float {
        val halfSpan = beam.bandWidth * 0.5f
        if (halfSpan <= 0f) return 0f
        val d = abs(logoCenterXInHost - beamCenterXAtY(beam, logoCenterYInHost))
        if (d >= halfSpan) return 0f
        return ((1.0 + cos(PI * (d / halfSpan))) * 0.5).toFloat().coerceIn(0f, 1f)
    }
}
