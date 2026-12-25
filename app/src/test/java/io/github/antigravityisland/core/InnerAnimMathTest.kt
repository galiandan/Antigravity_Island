package io.github.antigravityisland.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class InnerAnimMathTest {

    @Test
    fun breathFactorFollowsSmoothSymmetricLoop() {
        assertEquals(0f, InnerAnimMath.breathFactor(0f), 1e-4f)
        assertEquals(1f, InnerAnimMath.breathFactor(0.5f), 1e-4f)
        assertEquals(0f, InnerAnimMath.breathFactor(1.0f), 1e-4f)
        assertEquals(
            InnerAnimMath.breathFactor(0.25f),
            InnerAnimMath.breathFactor(0.75f),
            1e-4f,
        )
        assertTrue(InnerAnimMath.breathFactor(0.25f) in 0.49f..0.51f)
        assertEquals(InnerAnimMath.breathFactor(0.2f), InnerAnimMath.breathFactor(1.2f), 1e-4f)
        assertEquals(InnerAnimMath.breathFactor(0.8f), InnerAnimMath.breathFactor(-0.2f), 1e-4f)
    }

    @Test
    fun sweepBeamActiveWindowAndMonotonicTravel() {
        assertNull(InnerAnimMath.computeSweepBeam(-0.01f, 600f, 110f, 2.75f, isExpanded = false))
        assertNull(
            InnerAnimMath.computeSweepBeam(
                InnerAnimMath.SWEEP_ACTIVE_FRACTION + 0.01f,
                600f,
                110f,
                2.75f,
                isExpanded = false,
            )
        )
        assertNull(InnerAnimMath.computeSweepBeam(0.9f, 600f, 110f, 2.75f, isExpanded = true))

        val phases = listOf(0f, 0.08f, 0.16f, 0.24f, 0.32f, InnerAnimMath.SWEEP_ACTIVE_FRACTION)
        var prevX = Float.NEGATIVE_INFINITY
        for (p in phases) {
            val beam = InnerAnimMath.computeSweepBeam(p, 600f, 110f, 2.75f, isExpanded = false)
            assertNotNull("Expected beam at phase=$p", beam)
            assertTrue("Expected monotonic startX travel: prev=$prevX curr=${beam!!.startX}", beam.startX > prevX)
            prevX = beam.startX
        }

        val first = InnerAnimMath.computeSweepBeam(0f, 600f, 110f, 2.75f, isExpanded = false)!!
        val last = InnerAnimMath.computeSweepBeam(
            InnerAnimMath.SWEEP_ACTIVE_FRACTION,
            600f,
            110f,
            2.75f,
            isExpanded = false,
        )!!
        assertEquals(-first.bandWidth, first.startX, 1e-3f)
        assertEquals(600f + last.bandWidth, last.startX, 1e-3f)
    }

    @Test
    fun textBeamTranslateMatchesExactDiagonalGradientProjection() {
        val beam = InnerAnimMath.SweepBeam(startX = 140f, bandWidth = 180f, tiltY = 24f)
        val textLeft = 180f
        val textWidth = 120f
        val textCenterY = 55f

        val tx = InnerAnimMath.textBeamTranslateX(beam, textLeft, textWidth, textCenterY)
        assertNotNull(tx)

        // At local gradient midpoint x_local = tx + 0.5 * bandWidth, diagonal projection must equal 0.5
        val xLocal = tx!! + 0.5f * beam.bandWidth
        val denom = beam.bandWidth * beam.bandWidth + beam.tiltY * beam.tiltY
        val projection = ((textLeft + xLocal - beam.startX) * beam.bandWidth + textCenterY * beam.tiltY) / denom
        assertEquals(0.5f, projection, 1e-4f)

        // No overlap cases return null
        val farLeft = InnerAnimMath.SweepBeam(startX = -220f, bandWidth = 180f, tiltY = 24f)
        assertNull(InnerAnimMath.textBeamTranslateX(farLeft, 180f, 120f, 55f))
        val farRight = InnerAnimMath.SweepBeam(startX = 400f, bandWidth = 180f, tiltY = 24f)
        assertNull(InnerAnimMath.textBeamTranslateX(farRight, 180f, 120f, 55f))
    }

    @Test
    fun logoBeamPulsePeaksAtCenterAndDecaysOutsideHalfSpan() {
        val beam = InnerAnimMath.SweepBeam(startX = 100f, bandWidth = 160f, tiltY = 20f)
        val logoY = 55f
        val centerX = InnerAnimMath.beamCenterXAtY(beam, logoY)

        assertEquals(1f, InnerAnimMath.logoBeamPulse(beam, centerX, logoY), 1e-4f)
        assertEquals(0.5f, InnerAnimMath.logoBeamPulse(beam, centerX + 40f, logoY), 1e-4f)
        assertEquals(0.5f, InnerAnimMath.logoBeamPulse(beam, centerX - 40f, logoY), 1e-4f)
        assertEquals(0f, InnerAnimMath.logoBeamPulse(beam, centerX + 80f, logoY), 1e-4f)
        assertEquals(0f, InnerAnimMath.logoBeamPulse(beam, centerX - 120f, logoY), 1e-4f)
    }

    @Test
    fun cycleDurationsArePositiveAndDistinct() {
        val dBreathe = InnerAnimMath.cycleDurationMs(InnerAnimMath.STYLE_BREATHE)
        val dSweep = InnerAnimMath.cycleDurationMs(InnerAnimMath.STYLE_SYNC_SWEEP)
        val dOrbit = InnerAnimMath.cycleDurationMs(InnerAnimMath.STYLE_AURORA_ORBIT)
        assertTrue(dBreathe > 0L && dSweep > 0L && dOrbit > 0L)
        assertTrue(dBreathe != dSweep && dSweep != dOrbit)
    }

    @Test
    fun phaseForElapsedWrapsCleanlyIntoUnitInterval() {
        assertEquals(0f, InnerAnimMath.phaseForElapsed(0L, 4_000L), 1e-5f)
        assertEquals(0.25f, InnerAnimMath.phaseForElapsed(1_000L, 4_000L), 1e-5f)
        assertEquals(0.5f, InnerAnimMath.phaseForElapsed(6_000L, 4_000L), 1e-5f)
        assertEquals(0.75f, InnerAnimMath.phaseForElapsed(-1_000L, 4_000L), 1e-5f)
        assertEquals(0f, InnerAnimMath.phaseForElapsed(100L, 0L), 1e-5f)
    }

    @Test
    fun evaluateFramePacingThrottlesAmbientAndSkipsRestRedraws() {
        val breathe = InnerAnimMath.evaluateFramePacing(InnerAnimMath.STYLE_BREATHE, 0.3f, wasInRest = false)
        assertTrue(breathe.shouldRedraw)
        assertEquals(InnerAnimMath.AMBIENT_FRAME_INTERVAL_MS, breathe.nextDelayMs)
        assertTrue(!breathe.inRestWindow)

        val orbit = InnerAnimMath.evaluateFramePacing(InnerAnimMath.STYLE_AURORA_ORBIT, 0.8f, wasInRest = false)
        assertTrue(orbit.shouldRedraw)
        assertEquals(InnerAnimMath.AMBIENT_FRAME_INTERVAL_MS, orbit.nextDelayMs)
        assertTrue(!orbit.inRestWindow)

        val activeSweep = InnerAnimMath.evaluateFramePacing(InnerAnimMath.STYLE_SYNC_SWEEP, 0.2f, wasInRest = false)
        assertTrue(activeSweep.shouldRedraw)
        assertEquals(InnerAnimMath.SWEEP_FRAME_INTERVAL_MS, activeSweep.nextDelayMs)
        assertTrue(!activeSweep.inRestWindow)

        val enteringRest = InnerAnimMath.evaluateFramePacing(InnerAnimMath.STYLE_SYNC_SWEEP, 0.5f, wasInRest = false)
        assertTrue(enteringRest.shouldRedraw)
        assertTrue(enteringRest.inRestWindow)
        assertTrue(enteringRest.nextDelayMs in InnerAnimMath.SWEEP_FRAME_INTERVAL_MS..InnerAnimMath.REST_POLL_CAP_MS)

        val stayingRest = InnerAnimMath.evaluateFramePacing(InnerAnimMath.STYLE_SYNC_SWEEP, 0.6f, wasInRest = true)
        assertTrue(!stayingRest.shouldRedraw)
        assertTrue(stayingRest.inRestWindow)
        assertEquals(InnerAnimMath.REST_POLL_CAP_MS, stayingRest.nextDelayMs)

        val endOfRest = InnerAnimMath.evaluateFramePacing(InnerAnimMath.STYLE_SYNC_SWEEP, 0.99f, wasInRest = true)
        assertTrue(!endOfRest.shouldRedraw)
        assertTrue(endOfRest.inRestWindow)
        assertTrue(endOfRest.nextDelayMs < InnerAnimMath.REST_POLL_CAP_MS)

        val off = InnerAnimMath.evaluateFramePacing(InnerAnimMath.STYLE_OFF, 0.1f, wasInRest = false)
        assertTrue(!off.shouldRedraw)
        assertEquals(0L, off.nextDelayMs)
    }
}
