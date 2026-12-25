package io.github.antigravityisland.core

import kotlin.math.max
import kotlin.math.min

/**
 * Pure Kotlin color parsing and harmonic 11-stop (33-float) palette math for HyperOS
 * AGSL `uLightColors` island glow shaders. Avoids `android.graphics.Color` so it runs
 * directly in JVM unit tests.
 */
object GlowPalette {

    const val LIGHT_COLOR_ARRAY_SIZE = 33
    private const val STOP_COUNT = LIGHT_COLOR_ARRAY_SIZE / 3
    private const val ANCHOR_STOP_INDEX = 2

    private val DEFAULT_STOCK_TEMPLATE = floatArrayOf(
        0.502f, 0.525f, 1.0f,
        1.0f, 0.827f, 0.702f,
        1.0f, 0.525f, 0.208f,
        0.518f, 0.494f, 1.0f,
        0.071f, 0.412f, 0.949f,
        0.502f, 0.525f, 1.0f,
        1.0f, 0.827f, 0.702f,
        1.0f, 0.525f, 0.208f,
        0.518f, 0.494f, 1.0f,
        0.071f, 0.412f, 0.949f,
        1.0f, 0.525f, 0.208f,
    )

    data class OuterGlowProfile(
        val level: Int,
        val rangeScale: Float,
        val brightnessScale: Float,
        val alphaScale: Float,
    )

    private val PROFILE_OFF = OuterGlowProfile(level = 0, rangeScale = 0f, brightnessScale = 0f, alphaScale = 0f)
    private val PROFILE_SUBTLE = OuterGlowProfile(level = 1, rangeScale = 0.38f, brightnessScale = 0.62f, alphaScale = 0.52f)
    private val PROFILE_MEDIUM = OuterGlowProfile(level = 2, rangeScale = 0.58f, brightnessScale = 0.76f, alphaScale = 0.72f)
    private val PROFILE_BRIGHT = OuterGlowProfile(level = 3, rangeScale = 0.82f, brightnessScale = 0.90f, alphaScale = 0.88f)

    fun profileForLevel(level: Int): OuterGlowProfile = when (level) {
        0 -> PROFILE_OFF
        1 -> PROFILE_SUBTLE
        2 -> PROFILE_MEDIUM
        3 -> PROFILE_BRIGHT
        else -> PROFILE_SUBTLE
    }

    /**
     * Parses `#RRGGBB` or `#AARRGGBB` into an ARGB int, returning null on invalid input.
     */
    fun parseHexColorOrNull(hex: String?): Int? {
        val raw = hex?.trim()?.removePrefix("#") ?: return null
        return when (raw.length) {
            6 -> raw.toLongOrNull(16)?.let { (0xFF000000L or it).toInt() }
            8 -> raw.toLongOrNull(16)?.toInt()
            else -> null
        }
    }

    /**
     * Builds a 33-float (11 RGB stops in `0f..1f`) harmonic palette tinted smoothly toward [argb],
     * preserving the multi-tone shimmer of HyperOS's native shader template, scaled by [brightnessScale].
     */
    fun buildHarmonicPalette(
        baseTemplate: FloatArray?,
        argb: Int,
        brightnessScale: Float = 1f,
    ): FloatArray {
        val template = if (baseTemplate != null && baseTemplate.size >= LIGHT_COLOR_ARRAY_SIZE) {
            baseTemplate.copyOf(LIGHT_COLOR_ARRAY_SIZE)
        } else {
            DEFAULT_STOCK_TEMPLATE.copyOf()
        }
        val scale = brightnessScale.coerceIn(0f, 1f)

        val rSeed = ((argb ushr 16) and 0xFF) / 255f
        val gSeed = ((argb ushr 8) and 0xFF) / 255f
        val bSeed = (argb and 0xFF) / 255f
        val seedHsv = rgbToHsv(rSeed, gSeed, bSeed)

        val anchorHsv = extractStopHsv(template, ANCHOR_STOP_INDEX)
        var minS = 1f
        var maxS = 0f
        var minV = 1f
        var maxV = 0f
        for (i in 0 until STOP_COUNT) {
            val hsv = extractStopHsv(template, i)
            if (hsv[1] < minS) minS = hsv[1]
            if (hsv[1] > maxS) maxS = hsv[1]
            if (hsv[2] < minV) minV = hsv[2]
            if (hsv[2] > maxV) maxV = hsv[2]
        }

        val output = FloatArray(LIGHT_COLOR_ARRAY_SIZE)
        for (i in 0 until STOP_COUNT) {
            val tplHsv = extractStopHsv(template, i)
            val normS = normalize01(tplHsv[1], minS, maxS)
            val normV = normalize01(tplHsv[2], minV, maxV)

            val hue = wrapHue(seedHsv[0] + shortestHueDelta(anchorHsv[0], tplHsv[0]) * 0.45f)
            val sat = clamp01(
                seedHsv[1] *
                    (0.72f + 0.38f * normS) *
                    (tplHsv[1] / max(anchorHsv[1], 0.01f))
            )
            val value = clamp01(
                seedHsv[2] *
                    (0.62f + 0.48f * normV) *
                    (tplHsv[2] / max(anchorHsv[2], 0.01f))
            )

            val rgb = hsvToRgb(hue, sat, value)
            val baseIdx = i * 3
            output[baseIdx] = clamp01(rgb[0] * scale)
            output[baseIdx + 1] = clamp01(rgb[1] * scale)
            output[baseIdx + 2] = clamp01(rgb[2] * scale)
        }
        return output
    }

    /** Blends RGB channels of [argb] toward `#FFFFFF` by [ratio] (0..1), preserving alpha. */
    fun blendWithWhite(argb: Int, ratio: Float = 0.68f): Int {
        val t = ratio.coerceIn(0f, 1f)
        val a = (argb ushr 24) and 0xFF
        val r = ((argb ushr 16) and 0xFF)
        val g = ((argb ushr 8) and 0xFF)
        val b = (argb and 0xFF)
        val nr = (r + (255 - r) * t).toInt().coerceIn(0, 255)
        val ng = (g + (255 - g) * t).toInt().coerceIn(0, 255)
        val nb = (b + (255 - b) * t).toInt().coerceIn(0, 255)
        return (a shl 24) or (nr shl 16) or (ng shl 8) or nb
    }

    /** Shifts the HSV hue of [argb] by [deltaDegrees], preserving alpha. */
    fun shiftHue(argb: Int, deltaDegrees: Float): Int {
        val a = (argb ushr 24) and 0xFF
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val hsv = rgbToHsv(r, g, b)
        val rgb = hsvToRgb(wrapHue(hsv[0] + deltaDegrees), hsv[1], hsv[2])
        val nr = (rgb[0] * 255f + 0.5f).toInt().coerceIn(0, 255)
        val ng = (rgb[1] * 255f + 0.5f).toInt().coerceIn(0, 255)
        val nb = (rgb[2] * 255f + 0.5f).toInt().coerceIn(0, 255)
        return (a shl 24) or (nr shl 16) or (ng shl 8) or nb
    }

    /** Replaces the alpha byte of [argb] with [alpha] clamped to `0..255`. */
    fun withAlpha(argb: Int, alpha: Int): Int =
        (alpha.coerceIn(0, 255) shl 24) or (argb and 0x00FFFFFF)

    private fun extractStopHsv(rgb33: FloatArray, stopIndex: Int): FloatArray {
        val idx = stopIndex * 3
        return rgbToHsv(clamp01(rgb33[idx]), clamp01(rgb33[idx + 1]), clamp01(rgb33[idx + 2]))
    }

    internal fun rgbToHsv(r: Float, g: Float, b: Float): FloatArray {
        val cMax = max(r, max(g, b))
        val cMin = min(r, min(g, b))
        val delta = cMax - cMin

        val hue = when {
            delta <= 1e-6f -> 0f
            cMax == r -> 60f * (((g - b) / delta) % 6f)
            cMax == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }
        val sat = if (cMax <= 1e-6f) 0f else delta / cMax
        return floatArrayOf(wrapHue(hue), clamp01(sat), clamp01(cMax))
    }

    internal fun hsvToRgb(h: Float, s: Float, v: Float): FloatArray {
        val hue = wrapHue(h)
        val c = v * s
        val x = c * (1f - kotlin.math.abs(((hue / 60f) % 2f) - 1f))
        val m = v - c
        val (r1, g1, b1) = when {
            hue < 60f -> Triple(c, x, 0f)
            hue < 120f -> Triple(x, c, 0f)
            hue < 180f -> Triple(0f, c, x)
            hue < 240f -> Triple(0f, x, c)
            hue < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return floatArrayOf(clamp01(r1 + m), clamp01(g1 + m), clamp01(b1 + m))
    }

    private fun normalize01(x: Float, minVal: Float, maxVal: Float): Float {
        val diff = maxVal - minVal
        if (diff <= 1e-6f) return 0.5f
        return clamp01((x - minVal) / diff)
    }

    private fun shortestHueDelta(from: Float, to: Float): Float {
        var delta = (to - from) % 360f
        if (delta > 180f) delta -= 360f
        if (delta < -180f) delta += 360f
        return delta
    }

    private fun wrapHue(value: Float): Float {
        var hue = value % 360f
        if (hue < 0f) hue += 360f
        return hue
    }

    private fun clamp01(value: Float): Float = value.coerceIn(0f, 1f)
}
