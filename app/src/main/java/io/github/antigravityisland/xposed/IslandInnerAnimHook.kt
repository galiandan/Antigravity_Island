package io.github.antigravityisland.xposed

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.antigravityisland.core.Constants
import io.github.antigravityisland.core.FocusParamBuilder
import io.github.antigravityisland.core.GlowPalette
import io.github.antigravityisland.core.InnerAnimMath
import io.github.antigravityisland.core.ModuleConfig
import io.github.antigravityisland.core.ModuleConfigSnapshot
import io.github.antigravityisland.core.StatusBridge
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Cohesive, power-conscious inside-the-island animations strictly scoped to Antigravity and
 * self-test islands:
 *  - Uses an uptime-anchored paced `Handler.postDelayed` loop instead of a 120Hz `ValueAnimator`:
 *    ~30fps (`33ms`) for slow ambient breathe/orbit glows, ~60fps (`16ms`) during active sweep
 *    beams, and up to `400ms` zero-redraw sleep during the calm rest window between sweeps.
 *  - Automatically pauses (zero wakeups / zero redraws) when the screen turns off or Battery
 *    Saver is enabled, resuming cleanly when the screen turns back on.
 *  - Uses `ReflectionCache` for zero-scan view inspection and caches drawable bounds.
 */
object IslandInnerAnimHook {

    private const val NOT_SHOWN_GRACE_MS = 2_000L
    private const val TWO_PI = (2.0 * PI).toFloat()

    private val DEFAULT_STAGE_COLOR =
        GlowPalette.parseHexColorOrNull(FocusParamBuilder.COLOR_QUESTION) ?: 0xFF4DA3FF.toInt()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val sessions = WeakHashMap<View, AnimSession>()
    private val reported = AtomicBoolean(false)

    private var loopRunning = false
    private var cycleAnchorUptimeMs = 0L
    private var activeStyleDurationMs = 0L

    @Volatile
    private var powerContext: Context? = null

    @Volatile
    private var powerManager: PowerManager? = null

    @Volatile
    private var powerReceiver: BroadcastReceiver? = null

    @Volatile
    private var screenInteractive = true

    @Volatile
    private var powerSaveMode = false

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!loopRunning) return
            onFrameTick()
        }
    }

    private class TextTrackState {
        var viewRef: WeakReference<TextView>? = null
        var shader: LinearGradient? = null
        var bandWidth: Float = 0f
        var baseColor: Int = 0
        var highlightColor: Int = 0
        var applied: Boolean = false
        val matrix: Matrix = Matrix()

        fun clearShader() {
            viewRef?.get()?.let { tv ->
                runCatching {
                    if (applied || (shader != null && tv.paint.shader === shader)) {
                        tv.paint.shader = null
                        tv.invalidate()
                    }
                }
            }
            applied = false
        }

        fun resetShaderCache() {
            clearShader()
            shader = null
            bandWidth = 0f
            baseColor = 0
            highlightColor = 0
        }
    }

    private class AnimSession(
        val hostRef: WeakReference<View>,
        val isExpanded: Boolean,
        var colorArgb: Int,
        var style: Int,
        val drawable: InnerIslandSheenDrawable,
        val attachListener: View.OnAttachStateChangeListener,
        val startedAtMs: Long = SystemClock.elapsedRealtime(),
    ) {
        var everShown: Boolean = false
        var inRestWindow: Boolean = false
        var forceRedraw: Boolean = true
        var lastBoundsW: Int = -1
        var lastBoundsH: Int = -1
        val leftText = TextTrackState()
        val rightText = TextTrackState()
        var logoViewRef: WeakReference<ImageView>? = null
    }

    /**
     * Drawable attached to the host island view's `ViewOverlay` with zero per-frame allocations.
     */
    private class InnerIslandSheenDrawable(
        private val hostRef: WeakReference<View>,
        private val isExpanded: Boolean,
        baseArgb: Int,
        initialStyle: Int,
    ) : Drawable() {

        var phase: Float = 0f

        private var colorArgb: Int = baseArgb
        private var style: Int = initialStyle
        private val outline = Outline()
        private val outlineRect = Rect()
        private val clipRectF = RectF()
        private val rimRectF = RectF()
        private val clipPath = Path()
        private val matrix = Matrix()

        private val breatheOrbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val breatheRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val steadyRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }
        private val sweepPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val orbitPrimaryPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val orbitCompanionPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val orbitRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
        }

        private var breatheOrbShader: RadialGradient? = null
        private var sweepShader: LinearGradient? = null
        private var sweepBandWidth = 0f
        private var orbitPrimaryShader: RadialGradient? = null
        private var orbitCompanionShader: RadialGradient? = null
        private var orbitRimShader: SweepGradient? = null

        private var cachedWidth = -1
        private var cachedHeight = -1
        private var cachedColor = 0
        private var cachedDensity = 0f
        private var cachedStyle = -1
        private var cachedRadius = -1f
        private var hasGeometry = false
        private var globalAlpha = 255

        fun updateColor(newArgb: Int) {
            if (colorArgb == newArgb) return
            colorArgb = newArgb
            cachedColor = 0
            invalidateSelf()
        }

        fun updateStyle(newStyle: Int) {
            if (style == newStyle) return
            style = newStyle
            cachedStyle = -1
            invalidateSelf()
        }

        private fun ensureResources(width: Float, height: Float, density: Float) {
            if (width <= 1f || height <= 1f) return
            val wi = width.toInt()
            val hi = height.toInt()
            if (
                cachedWidth == wi &&
                cachedHeight == hi &&
                cachedColor == colorArgb &&
                cachedDensity == density &&
                cachedStyle == style
            ) {
                return
            }
            cachedWidth = wi
            cachedHeight = hi
            cachedColor = colorArgb
            cachedDensity = density
            cachedStyle = style

            val strokeW = max(1f, density)
            val softRimColor = GlowPalette.blendWithWhite(colorArgb, 0.25f)

            when (style) {
                InnerAnimMath.STYLE_BREATHE -> {
                    val radius = max(width, height) * (if (isExpanded) 0.62f else 0.78f)
                    breatheOrbShader = RadialGradient(
                        0f,
                        0f,
                        radius,
                        GlowPalette.withAlpha(colorArgb, 255),
                        GlowPalette.withAlpha(colorArgb, 0),
                        Shader.TileMode.CLAMP,
                    )
                    breatheOrbPaint.shader = breatheOrbShader
                    breatheRimPaint.color = softRimColor
                    breatheRimPaint.strokeWidth = strokeW
                }
                InnerAnimMath.STYLE_SYNC_SWEEP -> {
                    steadyRimPaint.color = GlowPalette.withAlpha(softRimColor, scaleAlpha(32))
                    steadyRimPaint.strokeWidth = strokeW

                    val bandWidth = max(width * (if (isExpanded) 0.32f else 0.30f), 44f * density)
                    val tiltY = height * (if (isExpanded) 0.22f else 0.18f)
                    sweepBandWidth = bandWidth
                    val stageSoft = GlowPalette.withAlpha(colorArgb, 28)
                    val highlightSoft = GlowPalette.withAlpha(GlowPalette.blendWithWhite(colorArgb, 0.72f), 48)
                    sweepShader = LinearGradient(
                        0f,
                        0f,
                        bandWidth,
                        tiltY,
                        intArrayOf(
                            GlowPalette.withAlpha(colorArgb, 0),
                            stageSoft,
                            highlightSoft,
                            stageSoft,
                            GlowPalette.withAlpha(colorArgb, 0),
                        ),
                        floatArrayOf(0f, 0.28f, 0.50f, 0.72f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                    sweepPaint.shader = sweepShader
                    sweepPaint.alpha = globalAlpha
                }
                InnerAnimMath.STYLE_AURORA_ORBIT -> {
                    val orbRadius = max(width, height) * (if (isExpanded) 0.58f else 0.74f)
                    val primaryAlpha = if (isExpanded) 34 else 28
                    val companionAlpha = if (isExpanded) 22 else 18
                    val companionArgb = GlowPalette.shiftHue(colorArgb, 24f)

                    orbitPrimaryShader = RadialGradient(
                        0f,
                        0f,
                        orbRadius,
                        GlowPalette.withAlpha(colorArgb, primaryAlpha),
                        GlowPalette.withAlpha(colorArgb, 0),
                        Shader.TileMode.CLAMP,
                    )
                    orbitPrimaryPaint.shader = orbitPrimaryShader
                    orbitPrimaryPaint.alpha = globalAlpha

                    orbitCompanionShader = RadialGradient(
                        0f,
                        0f,
                        orbRadius * 0.90f,
                        GlowPalette.withAlpha(companionArgb, companionAlpha),
                        GlowPalette.withAlpha(companionArgb, 0),
                        Shader.TileMode.CLAMP,
                    )
                    orbitCompanionPaint.shader = orbitCompanionShader
                    orbitCompanionPaint.alpha = globalAlpha

                    val highlightRim = GlowPalette.blendWithWhite(colorArgb, 0.65f)
                    orbitRimShader = SweepGradient(
                        0f,
                        0f,
                        intArrayOf(
                            GlowPalette.withAlpha(highlightRim, 128),
                            GlowPalette.withAlpha(colorArgb, 86),
                            GlowPalette.withAlpha(colorArgb, 0),
                            GlowPalette.withAlpha(colorArgb, 0),
                            GlowPalette.withAlpha(colorArgb, 86),
                            GlowPalette.withAlpha(highlightRim, 128),
                        ),
                        floatArrayOf(0f, 0.08f, 0.24f, 0.76f, 0.92f, 1f),
                    )
                    orbitRimPaint.shader = orbitRimShader
                    orbitRimPaint.strokeWidth = strokeW
                    orbitRimPaint.alpha = globalAlpha
                }
            }
        }

        private fun updateGeometry(host: View, density: Float): Boolean {
            val w = host.width
            val h = host.height
            if (w <= 1 || h <= 1) return false

            var left = 0f
            var top = 0f
            var right = w.toFloat()
            var bottom = h.toFloat()
            var radius = if (isExpanded) {
                min(h / 2f, 28f * density)
            } else {
                h / 2f
            }

            runCatching {
                val provider = host.outlineProvider
                if (provider != null) {
                    outline.setEmpty()
                    provider.getOutline(host, outline)
                    if (outline.getRect(outlineRect) && !outlineRect.isEmpty) {
                        left = outlineRect.left.toFloat()
                        top = outlineRect.top.toFloat()
                        right = outlineRect.right.toFloat()
                        bottom = outlineRect.bottom.toFloat()
                        if (outline.radius >= 0f) {
                            radius = outline.radius
                        }
                    }
                }
            }

            val maxR = min(right - left, bottom - top) / 2f
            radius = radius.coerceIn(0f, maxR)

            if (
                !hasGeometry ||
                clipRectF.left != left ||
                clipRectF.top != top ||
                clipRectF.right != right ||
                clipRectF.bottom != bottom ||
                cachedRadius != radius
            ) {
                clipRectF.set(left, top, right, bottom)
                val inset = 0.5f * density
                rimRectF.set(left + inset, top + inset, right - inset, bottom - inset)
                clipPath.rewind()
                clipPath.addRoundRect(clipRectF, radius, radius, Path.Direction.CW)
                cachedRadius = radius
                hasGeometry = true
            }
            return true
        }

        override fun draw(canvas: Canvas) {
            val host = hostRef.get() ?: return
            if (!host.isShown || host.windowVisibility != View.VISIBLE || host.alpha <= 0.01f) return
            if (host.width <= 1 || host.height <= 1) return
            val density = host.resources?.displayMetrics?.density ?: 2.75f
            if (!updateGeometry(host, density)) return

            val width = clipRectF.width()
            val height = clipRectF.height()
            ensureResources(width, height, density)

            val cx = clipRectF.centerX()
            val cy = clipRectF.centerY()
            val rimRadius = max(0f, cachedRadius - 0.5f * density)

            canvas.save()
            canvas.clipPath(clipPath)

            when (style) {
                InnerAnimMath.STYLE_BREATHE -> {
                    val b = InnerAnimMath.breathFactor(phase)
                    breatheOrbShader?.let { shader ->
                        val minOrb = if (isExpanded) 12f else 8f
                        val maxOrb = if (isExpanded) 32f else 26f
                        breatheOrbPaint.alpha = scaleAlpha((minOrb + (maxOrb - minOrb) * b).toInt())
                        matrix.setTranslate(cx, cy + height * 0.16f)
                        shader.setLocalMatrix(matrix)
                        canvas.drawRect(clipRectF, breatheOrbPaint)
                    }
                    breatheRimPaint.alpha = scaleAlpha((24f + (88f - 24f) * b).toInt())
                    canvas.drawRoundRect(rimRectF, rimRadius, rimRadius, breatheRimPaint)
                }
                InnerAnimMath.STYLE_SYNC_SWEEP -> {
                    steadyRimPaint.alpha = scaleAlpha(32)
                    canvas.drawRoundRect(rimRectF, rimRadius, rimRadius, steadyRimPaint)
                    val beam = InnerAnimMath.computeSweepBeam(phase, width, height, density, isExpanded)
                    if (beam != null && sweepShader != null && sweepBandWidth > 0f) {
                        matrix.setTranslate(clipRectF.left + beam.startX, clipRectF.top)
                        sweepShader!!.setLocalMatrix(matrix)
                        canvas.drawRect(clipRectF, sweepPaint)
                    }
                }
                InnerAnimMath.STYLE_AURORA_ORBIT -> {
                    val angle = phase * TWO_PI
                    val cosA = cos(angle)
                    val sinA = sin(angle)
                    orbitPrimaryShader?.let { shader ->
                        val x1 = cx + cosA * width * 0.36f
                        val y1 = cy + sinA * height * 0.30f
                        matrix.setTranslate(x1, y1)
                        shader.setLocalMatrix(matrix)
                        canvas.drawRect(clipRectF, orbitPrimaryPaint)
                    }
                    orbitCompanionShader?.let { shader ->
                        val x2 = cx - cosA * width * 0.34f
                        val y2 = cy - sinA * height * 0.28f
                        matrix.setTranslate(x2, y2)
                        shader.setLocalMatrix(matrix)
                        canvas.drawRect(clipRectF, orbitCompanionPaint)
                    }
                    orbitRimShader?.let { shader ->
                        matrix.setRotate(phase * 360f, 0f, 0f)
                        matrix.postTranslate(cx, cy)
                        shader.setLocalMatrix(matrix)
                        canvas.drawRoundRect(rimRectF, rimRadius, rimRadius, orbitRimPaint)
                    }
                }
            }

            canvas.restore()
        }

        private fun scaleAlpha(baseAlpha: Int): Int =
            ((baseAlpha.coerceIn(0, 255) * globalAlpha) / 255).coerceIn(0, 255)

        override fun setAlpha(alpha: Int) {
            globalAlpha = alpha.coerceIn(0, 255)
            sweepPaint.alpha = globalAlpha
            orbitPrimaryPaint.alpha = globalAlpha
            orbitCompanionPaint.alpha = globalAlpha
            orbitRimPaint.alpha = globalAlpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            breatheOrbPaint.colorFilter = colorFilter
            breatheRimPaint.colorFilter = colorFilter
            steadyRimPaint.colorFilter = colorFilter
            sweepPaint.colorFilter = colorFilter
            orbitPrimaryPaint.colorFilter = colorFilter
            orbitCompanionPaint.colorFilter = colorFilter
            orbitRimPaint.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
    }

    /** Registers screen-off and Battery Saver listeners once inside SystemUI. */
    fun attachContext(ctx: Context) {
        val appCtx = ctx.applicationContext ?: ctx
        if (powerReceiver != null) return
        val pm = appCtx.getSystemService(PowerManager::class.java)
        powerContext = appCtx
        powerManager = pm
        screenInteractive = runCatching { pm?.isInteractive ?: true }.getOrDefault(true)
        powerSaveMode = runCatching { pm?.isPowerSaveMode ?: false }.getOrDefault(false)

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_SCREEN_OFF -> {
                        screenInteractive = false
                        pauseForPowerState()
                    }
                    Intent.ACTION_SCREEN_ON -> {
                        screenInteractive = true
                        resumeIfAllowed()
                    }
                    PowerManager.ACTION_POWER_SAVE_MODE_CHANGED -> {
                        powerSaveMode = runCatching { powerManager?.isPowerSaveMode ?: false }.getOrDefault(false)
                        if (powerSaveMode) {
                            pauseForPowerState()
                        } else {
                            resumeIfAllowed()
                        }
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        }
        val registered = runCatching {
            appCtx.registerReceiver(receiver, filter)
            true
        }.getOrDefault(false)
        if (registered) {
            powerReceiver = receiver
        }
    }

    private fun refreshPowerState() {
        val pm = powerManager ?: return
        screenInteractive = runCatching { pm.isInteractive }.getOrDefault(screenInteractive)
        powerSaveMode = runCatching { pm.isPowerSaveMode }.getOrDefault(powerSaveMode)
    }

    private fun isAnimationAllowedByPowerState(): Boolean = screenInteractive && !powerSaveMode

    private fun pauseForPowerState() {
        runOnMain {
            stopFrameLoop()
            sessions.values.forEach { session ->
                cleanupTextAndLogo(session)
                session.inRestWindow = false
                session.forceRedraw = true
            }
        }
    }

    private fun resumeIfAllowed() {
        runOnMain {
            val cfg = ModuleConfig.current
            if (!cfg.enabled || !cfg.innerAnimationsEnabled || sessions.isEmpty()) return@runOnMain
            if (!isAnimationAllowedByPowerState()) return@runOnMain
            sessions.values.forEach { session ->
                session.forceRedraw = true
                session.inRestWindow = false
            }
            ensureLoopRunning(cfg.innerAnimStyle.coerceIn(1, 3))
        }
    }

    fun onStateChanged(
        stateObj: Any?,
        stateName: String?,
        extras: Bundle?,
        owned: Boolean,
        colorArgb: Int?,
    ) {
        val bigView = ReflectionCache.invokeNoArg(stateObj, "getBigIslandView") as? View
        val expandedView = ReflectionCache.invokeNoArg(stateObj, "getExpandedView") as? View
        val resolvedColor = colorArgb
            ?: GlowPalette.parseHexColorOrNull(extras?.getString(Constants.EXTRA_GLOW_COLOR))
            ?: DEFAULT_STAGE_COLOR

        runOnMain {
            val cfg = ModuleConfig.current
            if (!cfg.enabled || !cfg.innerAnimationsEnabled || !owned) {
                bigView?.let(::stopSession)
                expandedView?.let(::stopSession)
                return@runOnMain
            }

            when (stateName) {
                "BigIsland", "ShowOnceBigIsland" -> {
                    expandedView?.let(::stopSession)
                    bigView?.let {
                        startOrUpdateSession(it, isExpanded = false, colorArgb = resolvedColor, style = cfg.innerAnimStyle)
                    }
                }
                "Expanded" -> {
                    bigView?.let(::stopSession)
                    expandedView?.let {
                        startOrUpdateSession(it, isExpanded = true, colorArgb = resolvedColor, style = cfg.innerAnimStyle)
                    }
                }
                "Deleted", "SmallIsland" -> {
                    bigView?.let(::stopSession)
                    expandedView?.let(::stopSession)
                }
            }
        }
    }

    fun onBigIslandUpdated(contentView: View, owned: Boolean, colorArgb: Int?) {
        runOnMain {
            val bigView = ReflectionCache.invokeNoArg(contentView, "getBigIslandView") as? View
                ?: return@runOnMain
            val expandedView = ReflectionCache.invokeNoArg(contentView, "getExpandedView") as? View
            val cfg = ModuleConfig.current
            if (!cfg.enabled || !cfg.innerAnimationsEnabled || !owned) {
                stopSession(bigView)
                expandedView?.let(::stopSession)
                return@runOnMain
            }

            val resolvedColor = colorArgb ?: DEFAULT_STAGE_COLOR
            val stateName = ReflectionCache.invokeNoArg(contentView, "getState")?.javaClass?.simpleName
            if (stateName == "Expanded" && expandedView != null) {
                stopSession(bigView)
                startOrUpdateSession(expandedView, isExpanded = true, colorArgb = resolvedColor, style = cfg.innerAnimStyle)
            } else if (stateName == "Deleted" || stateName == "SmallIsland") {
                stopSession(bigView)
                expandedView?.let(::stopSession)
            } else {
                startOrUpdateSession(bigView, isExpanded = false, colorArgb = resolvedColor, style = cfg.innerAnimStyle)
            }
        }
    }

    fun onConfigChanged(cfg: ModuleConfigSnapshot) {
        runOnMain {
            if (!cfg.enabled || !cfg.innerAnimationsEnabled) {
                stopAllSessions()
                return@runOnMain
            }
            val nextStyle = cfg.innerAnimStyle.coerceIn(1, 3)
            sessions.values.forEach { session ->
                if (session.style != nextStyle) {
                    clearAllTextShaders(session)
                    resetLogoTransform(session)
                    session.style = nextStyle
                    session.inRestWindow = false
                    session.forceRedraw = true
                    session.drawable.updateStyle(nextStyle)
                }
            }
            if (sessions.isNotEmpty() && isAnimationAllowedByPowerState()) {
                ensureLoopRunning(nextStyle)
            }
        }
    }

    fun clear() {
        val receiver = powerReceiver
        val ctx = powerContext
        powerReceiver = null
        powerContext = null
        powerManager = null
        if (receiver != null && ctx != null) {
            runCatching { ctx.unregisterReceiver(receiver) }
        }
        runOnMain {
            stopAllSessions()
            reported.set(false)
        }
    }

    private fun startOrUpdateSession(host: View, isExpanded: Boolean, colorArgb: Int, style: Int) {
        val safeStyle = style.coerceIn(1, 3)
        refreshPowerState()
        val existing = sessions[host]
        if (existing != null && existing.isExpanded == isExpanded) {
            if (existing.colorArgb != colorArgb) {
                existing.leftText.resetShaderCache()
                existing.rightText.resetShaderCache()
                existing.forceRedraw = true
            }
            if (existing.style != safeStyle) {
                clearAllTextShaders(existing)
                resetLogoTransform(existing)
                existing.style = safeStyle
                existing.inRestWindow = false
                existing.forceRedraw = true
                existing.drawable.updateStyle(safeStyle)
            }
            existing.colorArgb = colorArgb
            existing.drawable.updateColor(colorArgb)
            syncBoundsIfChanged(host, existing)
            if (isAnimationAllowedByPowerState()) {
                ensureLoopRunning(safeStyle)
            }
            return
        }
        if (existing != null) {
            stopSession(host)
        }

        val drawable = InnerIslandSheenDrawable(WeakReference(host), isExpanded, colorArgb, safeStyle)
        val initW = host.width
        val initH = host.height
        if (initW > 1 && initH > 1) {
            drawable.setBounds(0, 0, initW, initH)
        }
        runCatching { host.overlay.add(drawable) }.onFailure { return }

        val attachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) = Unit
            override fun onViewDetachedFromWindow(v: View) {
                stopSession(v)
            }
        }
        host.addOnAttachStateChangeListener(attachListener)

        val session = AnimSession(
            hostRef = WeakReference(host),
            isExpanded = isExpanded,
            colorArgb = colorArgb,
            style = safeStyle,
            drawable = drawable,
            attachListener = attachListener,
        )
        session.lastBoundsW = if (initW > 1) initW else -1
        session.lastBoundsH = if (initH > 1) initH else -1
        session.everShown = host.isShown
        sessions[host] = session
        if (isAnimationAllowedByPowerState()) {
            ensureLoopRunning(safeStyle)
        }

        if (reported.compareAndSet(false, true)) {
            val msg = "岛内动效已激活: ${ModuleConfig.innerAnimLabel(safeStyle)} (省电调度)"
            Log.i(Constants.LOG_TAG, "INNER-01 $msg")
            StatusBridge.report(
                stage = Constants.STAGE_HOOK_OK,
                code = "INNER-01",
                message = msg,
            )
        }
    }

    private fun syncBoundsIfChanged(host: View, session: AnimSession) {
        val w = host.width
        val h = host.height
        if (w > 1 && h > 1 && (w != session.lastBoundsW || h != session.lastBoundsH)) {
            session.drawable.setBounds(0, 0, w, h)
            session.lastBoundsW = w
            session.lastBoundsH = h
            session.forceRedraw = true
        }
    }

    private fun stopSession(host: View) {
        val session = sessions.remove(host) ?: return
        runCatching { host.overlay.remove(session.drawable) }
        runCatching { host.removeOnAttachStateChangeListener(session.attachListener) }
        cleanupTextAndLogo(session)
        if (sessions.isEmpty()) {
            stopFrameLoop()
        }
    }

    private fun stopAllSessions() {
        val entries = sessions.entries.toList()
        sessions.clear()
        for ((host, session) in entries) {
            runCatching { host.overlay.remove(session.drawable) }
            runCatching { host.removeOnAttachStateChangeListener(session.attachListener) }
            cleanupTextAndLogo(session)
        }
        stopFrameLoop()
    }

    private fun clearAllTextShaders(session: AnimSession) {
        session.leftText.clearShader()
        session.rightText.clearShader()
    }

    private fun resetLogoTransform(session: AnimSession) {
        session.logoViewRef?.get()?.let { iv ->
            runCatching {
                iv.translationY = 0f
                iv.scaleX = 1f
                iv.scaleY = 1f
            }
        }
    }

    private fun cleanupTextAndLogo(session: AnimSession) {
        clearAllTextShaders(session)
        resetLogoTransform(session)
    }

    private fun ensureLoopRunning(style: Int) {
        val desiredDuration = InnerAnimMath.cycleDurationMs(style)
        if (activeStyleDurationMs != desiredDuration) {
            activeStyleDurationMs = desiredDuration
            cycleAnchorUptimeMs = SystemClock.uptimeMillis()
        }
        if (loopRunning) return
        loopRunning = true
        cycleAnchorUptimeMs = SystemClock.uptimeMillis()
        mainHandler.removeCallbacks(frameRunnable)
        mainHandler.post(frameRunnable)
    }

    private fun stopFrameLoop() {
        loopRunning = false
        mainHandler.removeCallbacks(frameRunnable)
    }

    private fun onFrameTick() {
        val cfg = ModuleConfig.current
        if (!cfg.enabled || !cfg.innerAnimationsEnabled || sessions.isEmpty()) {
            stopAllSessions()
            return
        }
        if (!isAnimationAllowedByPowerState()) {
            pauseForPowerState()
            return
        }

        val activeStyle = cfg.innerAnimStyle.coerceIn(1, 3)
        val desiredDuration = InnerAnimMath.cycleDurationMs(activeStyle)
        val nowUptime = SystemClock.uptimeMillis()
        if (activeStyleDurationMs != desiredDuration) {
            activeStyleDurationMs = desiredDuration
            cycleAnchorUptimeMs = nowUptime
        }
        val phase = InnerAnimMath.phaseForElapsed(nowUptime - cycleAnchorUptimeMs, desiredDuration)

        val nowElapsed = SystemClock.elapsedRealtime()
        var staleHosts: MutableList<View>? = null
        var nextDelayMs = InnerAnimMath.REST_POLL_CAP_MS
        var hasLiveSession = false

        val snapshot = sessions.entries.toList()
        for ((host, session) in snapshot) {
            if (!host.isAttachedToWindow) {
                if (staleHosts == null) staleHosts = ArrayList(2)
                staleHosts.add(host)
                continue
            }
            val visibleNow = host.isShown && host.windowVisibility == View.VISIBLE && host.alpha > 0.01f
            if (visibleNow) {
                session.everShown = true
            } else if (session.everShown && !host.isShown) {
                if (staleHosts == null) staleHosts = ArrayList(2)
                staleHosts.add(host)
                continue
            } else if (!session.everShown && (nowElapsed - session.startedAtMs) > NOT_SHOWN_GRACE_MS) {
                if (staleHosts == null) staleHosts = ArrayList(2)
                staleHosts.add(host)
                continue
            } else {
                hasLiveSession = true
                if (InnerAnimMath.AMBIENT_FRAME_INTERVAL_MS < nextDelayMs) {
                    nextDelayMs = InnerAnimMath.AMBIENT_FRAME_INTERVAL_MS
                }
                continue
            }

            hasLiveSession = true
            if (session.style != activeStyle) {
                clearAllTextShaders(session)
                resetLogoTransform(session)
                session.style = activeStyle
                session.inRestWindow = false
                session.forceRedraw = true
                session.drawable.updateStyle(activeStyle)
            }

            syncBoundsIfChanged(host, session)
            val decision = InnerAnimMath.evaluateFramePacing(activeStyle, phase, session.inRestWindow)
            session.inRestWindow = decision.inRestWindow
            if (decision.nextDelayMs in 1L until nextDelayMs) {
                nextDelayMs = decision.nextDelayMs
            }

            if (decision.shouldRedraw || session.forceRedraw) {
                session.forceRedraw = false
                if (host.width > 1 && host.height > 1) {
                    session.drawable.phase = phase
                    session.drawable.invalidateSelf()
                }
                when (activeStyle) {
                    InnerAnimMath.STYLE_BREATHE -> {
                        clearAllTextShaders(session)
                        applyBreatheLogo(host, session, phase)
                    }
                    InnerAnimMath.STYLE_SYNC_SWEEP -> {
                        applySyncedSweep(host, session, phase)
                    }
                    InnerAnimMath.STYLE_AURORA_ORBIT -> {
                        clearAllTextShaders(session)
                        applyOrbitLogo(host, session, phase)
                    }
                }
            }
        }

        staleHosts?.forEach(::stopSession)

        if (!loopRunning || !hasLiveSession || sessions.isEmpty()) {
            stopFrameLoop()
            return
        }
        mainHandler.postDelayed(frameRunnable, nextDelayMs.coerceAtLeast(16L))
    }

    private fun applyBreatheLogo(host: View, session: AnimSession, phase: Float) {
        val logo = ensureLogoView(host, session) ?: return
        val density = host.resources?.displayMetrics?.density ?: 2.75f
        val b = InnerAnimMath.breathFactor(phase)
        val scale = 1f + 0.030f * b
        val dy = -0.6f * density * b
        runCatching {
            logo.translationY = dy
            logo.scaleX = scale
            logo.scaleY = scale
        }
    }

    private fun applyOrbitLogo(host: View, session: AnimSession, phase: Float) {
        val logo = ensureLogoView(host, session) ?: return
        val b = InnerAnimMath.breathFactor(phase)
        val scale = 1f + 0.025f * b
        runCatching {
            logo.translationY = 0f
            logo.scaleX = scale
            logo.scaleY = scale
        }
    }

    private fun applySyncedSweep(host: View, session: AnimSession, phase: Float) {
        val w = host.width.toFloat()
        val h = host.height.toFloat()
        if (w <= 1f || h <= 1f) return
        val density = host.resources?.displayMetrics?.density ?: 2.75f
        val beam = InnerAnimMath.computeSweepBeam(phase, w, h, density, session.isExpanded)

        if (!session.isExpanded) {
            applySweepToText(host, session, session.leftText, beam, findLeftPillText = true)
            applySweepToText(host, session, session.rightText, beam, findLeftPillText = false)
        } else {
            applySweepToText(host, session, session.leftText, beam, findLeftPillText = true)
            session.rightText.clearShader()
        }

        val logo = ensureLogoView(host, session) ?: return
        val pulse = if (beam != null) {
            val (lx, ly) = computeCenterInHost(logo, host)
            InnerAnimMath.logoBeamPulse(beam, lx, ly)
        } else {
            0f
        }
        val scale = 1f + 0.036f * pulse
        runCatching {
            logo.translationY = 0f
            logo.scaleX = scale
            logo.scaleY = scale
        }
    }

    private fun applySweepToText(
        host: View,
        session: AnimSession,
        track: TextTrackState,
        beam: InnerAnimMath.SweepBeam?,
        findLeftPillText: Boolean,
    ) {
        if (beam == null) {
            if (track.applied) track.clearShader()
            return
        }

        var tv = track.viewRef?.get()
        if (tv == null || !tv.isAttachedToWindow || !tv.isShown || tv.text.isNullOrEmpty()) {
            tv = if (session.isExpanded) {
                findFirstVisibleTextView(host, depth = 0)
            } else {
                val area = findPillArea(host, index = if (findLeftPillText) 0 else 2)
                area?.let { findFirstVisibleTextView(it, depth = 0) }
            }
            if (track.viewRef?.get() !== tv) {
                track.resetShaderCache()
                track.viewRef = tv?.let(::WeakReference)
            }
        }
        val textView = tv ?: return
        val tvWidth = textView.width.toFloat()
        if (tvWidth <= 1f) return

        val (leftInHost, centerYInHost) = computeLeftAndCenterYInHost(textView, host)
        val tx = InnerAnimMath.textBeamTranslateX(beam, leftInHost, tvWidth, centerYInHost)
        if (tx == null) {
            if (track.applied) track.clearShader()
            return
        }

        val baseColor: Int
        val highlightColor: Int
        if (!session.isExpanded && findLeftPillText) {
            baseColor = session.colorArgb
            highlightColor = GlowPalette.blendWithWhite(baseColor, 0.60f)
        } else if (!session.isExpanded) {
            val current = textView.currentTextColor
            if (((current ushr 24) and 0xFF) < 16) {
                if (track.applied) track.clearShader()
                return
            }
            baseColor = current
            highlightColor = GlowPalette.blendWithWhite(session.colorArgb, 0.72f)
        } else {
            baseColor = resolveStageTextColor(textView, session)
            highlightColor = GlowPalette.blendWithWhite(baseColor, 0.60f)
        }

        var shader = track.shader
        if (
            shader == null ||
            track.bandWidth != beam.bandWidth ||
            track.baseColor != baseColor ||
            track.highlightColor != highlightColor
        ) {
            shader = LinearGradient(
                0f,
                0f,
                beam.bandWidth,
                0f,
                intArrayOf(baseColor, baseColor, highlightColor, baseColor, baseColor),
                floatArrayOf(0f, 0.28f, 0.50f, 0.72f, 1f),
                Shader.TileMode.CLAMP,
            )
            track.shader = shader
            track.bandWidth = beam.bandWidth
            track.baseColor = baseColor
            track.highlightColor = highlightColor
        }

        track.matrix.setTranslate(tx, 0f)
        shader.setLocalMatrix(track.matrix)
        runCatching {
            textView.paint.shader = shader
            textView.invalidate()
        }
        track.applied = true
    }

    private fun resolveStageTextColor(textView: TextView, session: AnimSession): Int {
        val text = textView.text
        if (text is android.text.Spanned && text.isNotEmpty()) {
            val spanColor = runCatching {
                text.getSpans(0, text.length, android.text.style.ForegroundColorSpan::class.java)
                    .firstOrNull()
                    ?.foregroundColor
            }.getOrNull()
            if (spanColor != null) return spanColor
        }
        val current = textView.currentTextColor
        val r = (current ushr 16) and 0xFF
        val g = (current ushr 8) and 0xFF
        val b = current and 0xFF
        val isNearWhite = r >= 245 && g >= 245 && b >= 245
        return if (!isNearWhite) current else session.colorArgb
    }

    private fun ensureLogoView(host: View, session: AnimSession): ImageView? {
        var iv = session.logoViewRef?.get()
        if (iv == null || !iv.isAttachedToWindow || !iv.isShown) {
            iv = findLogoView(host, session.isExpanded)
            session.logoViewRef = iv?.let(::WeakReference)
        }
        return iv
    }

    private fun computeLeftAndCenterYInHost(view: View, host: View): Pair<Float, Float> {
        var left = 0f
        var top = 0f
        var current: View? = view
        while (current != null && current !== host) {
            left += current.left.toFloat() + current.translationX
            top += current.top.toFloat() + current.translationY
            val parent = current.parent as? View ?: break
            left -= parent.scrollX.toFloat()
            top -= parent.scrollY.toFloat()
            current = parent
        }
        return left to (top + view.height * 0.5f)
    }

    private fun computeCenterInHost(view: View, host: View): Pair<Float, Float> {
        val (left, centerY) = computeLeftAndCenterYInHost(view, host)
        return (left + view.width * 0.5f) to centerY
    }

    private fun findLogoView(host: View, isExpanded: Boolean): ImageView? {
        val density = host.resources?.displayMetrics?.density ?: 2.75f
        if (!isExpanded) {
            val leftArea = findPillArea(host, index = 0) ?: return null
            return findFirstVisibleImageView(leftArea, minSizePx = 0f, requireSquare = false, depth = 0)
        }
        return findFirstVisibleImageView(host, minSizePx = 20f * density, requireSquare = true, depth = 0)
    }

    private fun findPillArea(root: View, index: Int): View? {
        if (root !is ViewGroup) return null
        if (root is LinearLayout && root.childCount == 3) {
            val cutout = root.getChildAt(1)
            if (cutout is FrameLayout && cutout.childCount == 0) {
                return root.getChildAt(index)
            }
        }
        for (i in 0 until root.childCount) {
            findPillArea(root.getChildAt(i), index)?.let { return it }
        }
        return null
    }

    private fun findFirstVisibleTextView(view: View, depth: Int): TextView? {
        if (depth > 8 || view.visibility != View.VISIBLE) return null
        if (view is TextView && !view.text.isNullOrBlank()) return view
        if (view !is ViewGroup) return null
        for (i in 0 until view.childCount) {
            val hit = findFirstVisibleTextView(view.getChildAt(i), depth + 1)
            if (hit != null) return hit
        }
        return null
    }

    private fun findFirstVisibleImageView(
        view: View,
        minSizePx: Float,
        requireSquare: Boolean,
        depth: Int,
    ): ImageView? {
        if (depth > 8 || view.visibility != View.VISIBLE) return null
        if (view is ImageView) {
            if (!requireSquare) return view
            val w = view.width.toFloat()
            val h = view.height.toFloat()
            if (w >= minSizePx && h >= minSizePx) {
                val ratio = max(w, h) / min(w, h)
                if (ratio <= 1.5f) return view
            }
        }
        if (view !is ViewGroup) return null
        for (i in 0 until view.childCount) {
            val hit = findFirstVisibleImageView(view.getChildAt(i), minSizePx, requireSquare, depth + 1)
            if (hit != null) return hit
        }
        return null
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runCatching(block)
        } else {
            mainHandler.post { runCatching(block) }
        }
    }
}
