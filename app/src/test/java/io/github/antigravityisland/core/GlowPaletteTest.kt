package io.github.antigravityisland.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class GlowPaletteTest {

    @Test
    fun parsesValidHexColorsAndRejectsInvalidStrings() {
        assertEquals(0xFF4DA3FF.toInt(), GlowPalette.parseHexColorOrNull("#4DA3FF"))
        assertEquals(0xFF4DA3FF.toInt(), GlowPalette.parseHexColorOrNull("4da3ff"))
        assertEquals(0x80FF9F1C.toInt(), GlowPalette.parseHexColorOrNull("#80FF9F1C"))
        assertNull(GlowPalette.parseHexColorOrNull(null))
        assertNull(GlowPalette.parseHexColorOrNull(""))
        assertNull(GlowPalette.parseHexColorOrNull("#12345"))
        assertNull(GlowPalette.parseHexColorOrNull("#GGGGGG"))
    }

    @Test
    fun builds33FloatBoundedHarmonicPalettesDistinctPerStage() {
        val blue = GlowPalette.parseHexColorOrNull(FocusParamBuilder.COLOR_QUESTION)
        val amber = GlowPalette.parseHexColorOrNull(FocusParamBuilder.COLOR_APPROVAL)
        val green = GlowPalette.parseHexColorOrNull(FocusParamBuilder.COLOR_DONE)
        assertNotNull(blue)
        assertNotNull(amber)
        assertNotNull(green)

        val pBlue = GlowPalette.buildHarmonicPalette(null, blue!!)
        val pAmber = GlowPalette.buildHarmonicPalette(null, amber!!)
        val pGreen = GlowPalette.buildHarmonicPalette(null, green!!)

        for (palette in listOf(pBlue, pAmber, pGreen)) {
            assertEquals(GlowPalette.LIGHT_COLOR_ARRAY_SIZE, palette.size)
            for (v in palette) {
                assertTrue("Expected finite value, got $v", v.isFinite())
                assertTrue("Expected 0..1, got $v", v in 0f..1f)
            }
            // Must preserve non-flat multi-stop iridescent variation
            var maxSpread = 0f
            for (i in 3 until palette.size) {
                val spread = abs(palette[i] - palette[i % 3])
                if (spread > maxSpread) maxSpread = spread
            }
            assertTrue("Expected harmonic variation across stops, maxSpread=$maxSpread", maxSpread > 0.05f)
        }

        // Distinct dominant channels between blue, amber, and green palettes
        assertTrue("blue vs amber diff", meanL1Diff(pBlue, pAmber) > 0.25f)
        assertTrue("blue vs green diff", meanL1Diff(pBlue, pGreen) > 0.12f)
        assertTrue("amber vs green diff", meanL1Diff(pAmber, pGreen) > 0.20f)
        assertTrue("amber should be redder than blue", meanChannel(pAmber, 0) > meanChannel(pBlue, 0))
        assertTrue("amber should be redder than green", meanChannel(pAmber, 0) > meanChannel(pGreen, 0))
        assertTrue("blue should be bluer than green", meanChannel(pBlue, 2) > meanChannel(pGreen, 2))
    }

    private fun meanChannel(palette: FloatArray, channel: Int): Float {
        var sum = 0f
        var count = 0
        var i = channel
        while (i < palette.size) {
            sum += palette[i]
            count++
            i += 3
        }
        return sum / count
    }

    @Test
    fun honorsCustomBaseTemplateWhenProvided() {
        val customBase = FloatArray(GlowPalette.LIGHT_COLOR_ARRAY_SIZE) { i ->
            when (i % 3) {
                0 -> 0.2f + (i / 3) * 0.05f
                1 -> 0.4f
                else -> 0.9f
            }
        }
        val palette = GlowPalette.buildHarmonicPalette(customBase, 0xFFFF9F1C.toInt())
        assertEquals(GlowPalette.LIGHT_COLOR_ARRAY_SIZE, palette.size)
        assertTrue(palette.all { it.isFinite() && it in 0f..1f })
    }

    @Test
    fun outerGlowProfilesAreMonotonicAndFallbackToSubtle() {
        val p0 = GlowPalette.profileForLevel(0)
        val p1 = GlowPalette.profileForLevel(1)
        val p2 = GlowPalette.profileForLevel(2)
        val p3 = GlowPalette.profileForLevel(3)

        assertTrue(p0.rangeScale < p1.rangeScale && p1.rangeScale < p2.rangeScale && p2.rangeScale < p3.rangeScale)
        assertTrue(p0.brightnessScale < p1.brightnessScale && p1.brightnessScale < p2.brightnessScale && p2.brightnessScale < p3.brightnessScale)
        assertTrue(p0.alphaScale < p1.alphaScale && p1.alphaScale < p2.alphaScale && p2.alphaScale < p3.alphaScale)
        assertEquals(p1, GlowPalette.profileForLevel(-1))
        assertEquals(p1, GlowPalette.profileForLevel(99))
    }

    @Test
    fun brightnessScaleDimsPaletteWhilePreservingVariation() {
        val amber = 0xFFFF9F1C.toInt()
        val full = GlowPalette.buildHarmonicPalette(null, amber, brightnessScale = 1.0f)
        val subtle = GlowPalette.buildHarmonicPalette(null, amber, brightnessScale = 0.62f)

        assertEquals(GlowPalette.LIGHT_COLOR_ARRAY_SIZE, subtle.size)
        assertTrue(subtle.all { it.isFinite() && it in 0f..1f })
        assertTrue(subtle.average() < full.average() * 0.65)
        var maxSpread = 0f
        for (i in 3 until subtle.size) {
            val spread = abs(subtle[i] - subtle[i % 3])
            if (spread > maxSpread) maxSpread = spread
        }
        assertTrue("Expected multi-stop variation after dimming, maxSpread=$maxSpread", maxSpread > 0.03f)
    }

    @Test
    fun colorHelpersPreserveAlphaAndTransformRgb() {
        val base = 0xCC4DA3FF.toInt()
        val whiter = GlowPalette.blendWithWhite(base, 0.5f)
        assertEquals(0xCC, (whiter ushr 24) and 0xFF)
        assertTrue(((whiter ushr 16) and 0xFF) > ((base ushr 16) and 0xFF))
        assertTrue(((whiter ushr 8) and 0xFF) > ((base ushr 8) and 0xFF))

        val shifted = GlowPalette.shiftHue(base, 26f)
        assertEquals(0xCC, (shifted ushr 24) and 0xFF)
        assertTrue(shifted != base)

        val reAlpha = GlowPalette.withAlpha(base, 42)
        assertEquals(42, (reAlpha ushr 24) and 0xFF)
        assertEquals(base and 0x00FFFFFF, reAlpha and 0x00FFFFFF)
    }

    private fun meanL1Diff(a: FloatArray, b: FloatArray): Float {
        var sum = 0f
        for (i in a.indices) {
            sum += abs(a[i] - b[i])
        }
        return sum / a.size
    }
}
