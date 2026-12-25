package io.github.antigravityisland.core

import android.app.Notification
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Path
import android.graphics.drawable.Drawable
import android.graphics.drawable.Icon
import android.os.Bundle
import io.github.antigravityisland.R
import java.util.concurrent.ConcurrentHashMap

/**
 * Atomically assembles (`miui.focus.param`, `miui.focus.pics`) using Antigravity's real
 * rounded app logo so every picture key referenced in JSON is guaranteed to exist.
 */
object IslandPayload {

    private const val EXTRA_PROMOTED_ONGOING = "android.requestPromotedOngoing"
    private const val EXTRA_SHORT_CRITICAL_TEXT = "android.shortCriticalText"
    private const val APP_ICON_SIZE_PX = 96
    private const val APP_ICON_CORNER_PX = 22f
    private const val FALLBACK_ICON_SIZE_PX = 96
    private const val CACHE_KEY_AG_APP_ICON = "antigravity_app"

    private val iconCache = ConcurrentHashMap<String, Icon>()

    data class Payload(
        val json: String,
        val bytes: Int,
        val pics: Bundle,
        val actions: Bundle?,
    )

    fun buildPayload(
        n: Notification,
        event: AgentEvent,
        config: ModuleConfigSnapshot,
        protocol: Int,
        suppressFirstFloat: Boolean = false,
        context: Context? = null,
    ): Payload? {
        val json = runCatching {
            FocusParamBuilder.build(
                event,
                FocusParamBuilder.Options(
                    protocol = protocol,
                    config = config,
                    suppressFirstFloat = suppressFirstFloat,
                )
            )
        }.getOrNull() ?: return null

        val bytes = json.toByteArray(Charsets.UTF_8).size
        if (bytes > FocusParamBuilder.MAX_JSON_BYTES) return null

        val pics = buildPics(n, context)
        return Payload(json = json, bytes = bytes, pics = pics, actions = null)
    }

    /**
     * Attaches HyperOS Super Island extras (and optional AOSP Promoted Ongoing fallback) in-place.
     * @return JSON UTF-8 byte count on success, or 0 if skipped/failed.
     */
    fun attach(
        n: Notification,
        event: AgentEvent,
        config: ModuleConfigSnapshot,
        protocol: Int,
        suppressFirstFloat: Boolean = false,
        context: Context? = null,
    ): Int {
        val extras = n.extras ?: return 0
        val payload = buildPayload(n, event, config, protocol, suppressFirstFloat, context) ?: return 0

        extras.remove(FocusParamBuilder.KEY_PARAM)
        extras.remove(FocusParamBuilder.KEY_PICS)
        extras.remove(FocusParamBuilder.KEY_ACTIONS)

        extras.putString(FocusParamBuilder.KEY_PARAM, payload.json)
        if (!payload.pics.isEmpty) {
            extras.putBundle(FocusParamBuilder.KEY_PICS, payload.pics)
        }

        // Ownership marker and stage-colored native HyperOS outer glow extras
        extras.putString(Constants.EXTRA_OWNER_KEY, Constants.OWNER_VALUE)
        extras.putString(Constants.EXTRA_GLOW_COLOR, FocusParamBuilder.highlightColorFor(event))
        if (config.outerGlowLevel > 0) {
            extras.putString(Constants.EXTRA_MIUI_BIG_ISLAND_EFFECT_SRC, Constants.EFFECT_OUTER_GLOW)
            extras.putString(Constants.EXTRA_MIUI_EFFECT_SRC, Constants.EFFECT_OUTER_GLOW)
        } else {
            extras.remove(Constants.EXTRA_MIUI_BIG_ISLAND_EFFECT_SRC)
            extras.remove(Constants.EXTRA_MIUI_EFFECT_SRC)
        }

        // Optional AOSP Android 16/17 Promoted Ongoing fallback
        if (config.promotedFallback) {
            extras.putBoolean(EXTRA_PROMOTED_ONGOING, true)
            extras.putString(EXTRA_SHORT_CRITICAL_TEXT, event.shortCriticalText())
        }
        return payload.bytes
    }

    /**
     * Clones [n] with a copied extras [Bundle] and attaches HyperOS Super Island extras without
     * mutating the caller's original [Notification] instance.
     */
    fun attachToClone(
        n: Notification,
        event: AgentEvent,
        config: ModuleConfigSnapshot,
        protocol: Int,
        suppressFirstFloat: Boolean = false,
        context: Context? = null,
    ): Pair<Notification, Int>? {
        val cloned = runCatching { n.clone() }.getOrNull() ?: return null
        val sourceExtras = n.extras ?: Bundle()
        cloned.extras = Bundle(sourceExtras)
        val bytes = attach(cloned, event, config, protocol, suppressFirstFloat, context)
        return if (bytes > 0) cloned to bytes else null
    }

    fun detach(n: Notification) {
        val extras = n.extras ?: return
        extras.remove(FocusParamBuilder.KEY_PARAM)
        extras.remove(FocusParamBuilder.KEY_PICS)
        extras.remove(FocusParamBuilder.KEY_ACTIONS)
        extras.remove(Constants.EXTRA_OWNER_KEY)
        extras.remove(Constants.EXTRA_GLOW_COLOR)
        extras.remove(Constants.EXTRA_MIUI_BIG_ISLAND_EFFECT_SRC)
        extras.remove(Constants.EXTRA_MIUI_EFFECT_SRC)
        extras.remove(EXTRA_PROMOTED_ONGOING)
        extras.remove(EXTRA_SHORT_CRITICAL_TEXT)
    }

    private fun buildPics(
        n: Notification,
        context: Context?,
    ): Bundle {
        val bundle = Bundle()
        val brandIcon = loadAntigravityAppIcon(context)
            ?: loadModuleDrawableIcon(context, R.drawable.ic_island_antigravity, n.smallIcon)
            ?: n.smallIcon
        brandIcon?.let { bundle.putParcelable(FocusParamBuilder.PIC_ANTIGRAVITY, it) }
        return bundle
    }

    private fun loadAntigravityAppIcon(context: Context?): Icon? {
        iconCache[CACHE_KEY_AG_APP_ICON]?.let { return it }
        if (context == null) return null
        val loaded = runCatching {
            val drawable = context.packageManager.getApplicationIcon(Constants.ANTIGRAVITY_PKG)
            val bmp = drawableToBitmap(drawable, APP_ICON_SIZE_PX, APP_ICON_CORNER_PX)
            Icon.createWithBitmap(bmp)
        }.getOrNull()
        if (loaded != null) {
            iconCache[CACHE_KEY_AG_APP_ICON] = loaded
        }
        return loaded
    }

    private fun loadModuleDrawableIcon(context: Context?, resId: Int, fallback: Icon?): Icon? {
        val cacheKey = "module:$resId"
        iconCache[cacheKey]?.let { return it }
        val loaded = if (context != null) {
            runCatching {
                val modCtx = if (context.packageName == Constants.MODULE_PKG) {
                    context
                } else {
                    context.createPackageContext(Constants.MODULE_PKG, 0)
                }
                val drawable = modCtx.getDrawable(resId)?.mutate() ?: return@runCatching null
                val bmp = drawableToBitmap(drawable, FALLBACK_ICON_SIZE_PX)
                Icon.createWithBitmap(bmp)
            }.getOrNull()
        } else {
            null
        }
        if (loaded != null) {
            iconCache[cacheKey] = loaded
            return loaded
        }
        return runCatching { Icon.createWithResource(Constants.MODULE_PKG, resId) }.getOrNull() ?: fallback
    }

    private fun drawableToBitmap(drawable: Drawable, size: Int, cornerRadiusPx: Float = 0f): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        if (cornerRadiusPx > 0f) {
            val path = Path().apply {
                addRoundRect(
                    0f,
                    0f,
                    size.toFloat(),
                    size.toFloat(),
                    cornerRadiusPx,
                    cornerRadiusPx,
                    Path.Direction.CW,
                )
            }
            canvas.clipPath(path)
        }
        drawable.setBounds(0, 0, size, size)
        drawable.draw(canvas)
        return bitmap
    }
}
