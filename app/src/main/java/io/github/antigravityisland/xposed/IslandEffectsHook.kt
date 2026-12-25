package io.github.antigravityisland.xposed

import android.os.Bundle
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.View
import io.github.antigravityisland.core.Constants
import io.github.antigravityisland.core.GlowPalette
import io.github.antigravityisland.core.ModuleConfig
import io.github.antigravityisland.core.ModuleConfigSnapshot
import io.github.antigravityisland.core.StatusBridge
import io.github.libxposed.api.XposedModule
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Native HyperOS 4 Super Island visual effects strictly scoped to Antigravity and self-test islands:
 *  - Stage-colored native AGSL flowing outer glow on both BigIsland pill and Expanded card
 *    (`#4DA3FF` blue for reply, `#FF9F1C` amber for approval, `#34D399` green for finished),
 *    toned down via configurable spread/brightness/alpha presets (default: subtle `微光`).
 *  - OS4 shared glow container visibility handoff to prevent Big<->Expanded flicker.
 *  - Glow bounds sync during morph animations.
 *  - Crisp, native-feeling Folme spring expand/collapse morphs on Antigravity cards only.
 *  - Drives `IslandInnerAnimHook` in sync with island state changes.
 */
object IslandEffectsHook {

    private const val FEATURE_CONFIG_CLASS = "miui.systemui.dynamicisland.DynamicFeatureConfig"
    private const val FOCUS_CONTROLLER_CLASS =
        "miui.systemui.notification.focus.FocusNotificationController"
    private const val ANIMATION_CONTROLLER_CLASS =
        "miui.systemui.dynamicisland.anim.DynamicIslandAnimationController"
    private const val ANIMATION_DELEGATE_CLASS =
        "miui.systemui.dynamicisland.anim.DynamicIslandAnimationDelegate"
    private const val GLOW_VIEW_CLASS = "miui.systemui.dynamicisland.view.DynamicGlowEffectView"
    private const val CONTENT_VIEW_CLASS =
        "miui.systemui.dynamicisland.window.content.DynamicIslandContentView"
    private const val LIGHT_BG_SHADER_FIELD = "U_LIGHT_COLORS"
    private const val RECENT_TTL_MS = 2_500L
    private const val MAX_RUNNING_GLOW_VIEWS = 64

    private const val MODE_NONE = 0
    private const val MODE_STATUS = 1
    private const val MODE_EXPAND = 2

    private data class OwnedGlowTarget(
        val mode: Int,
        val colorArgb: Int,
        val createdAtElapsedMs: Long,
    )

    private class SharedGlowAccess(clazz: Class<*>) {
        val glowClass: Class<*> = clazz
        val enabled: Field = clazz.getDeclaredField("enabledGlowEffect").apply { isAccessible = true }
        val alpha: Field = clazz.getDeclaredField("alphaOfGlowEffect").apply { isAccessible = true }
        val upperContainer: Field = clazz.getDeclaredField("mGlowEffectUpperContainer").apply { isAccessible = true }
        val bottomContainer: Field = clazz.getDeclaredField("mGlowEffectBottomContainer").apply { isAccessible = true }
        val upperEffect: Field = clazz.getDeclaredField("mGlowEffectUpperView").apply { isAccessible = true }
        val bottomEffect: Field = clazz.getDeclaredField("mGlowEffectBottomView").apply { isAccessible = true }
        val contentClass: Class<*> = clazz.classLoader!!.loadClass(CONTENT_VIEW_CLASS)
        val state: Method = contentClass.getMethod("getState")
        val bigIsland: Method = contentClass.getMethod("getBigIslandView")
        val expanded: Method = contentClass.getMethod("getExpandedView")
    }

    private val hookedClasses = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>())
    )
    private val hookedTargets = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())
    private val glowTargets = Collections.synchronizedMap(WeakHashMap<Any, OwnedGlowTarget>())
    private val customizedGlowViews = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    )
    private val runningGlowViews = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    )
    private val defaultShaderColors = Collections.synchronizedMap(WeakHashMap<Class<*>, FloatArray>())
    private val defaultGlowRanges = Collections.synchronizedMap(WeakHashMap<Any, Float>())
    private val modifiedRangeContainers = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    )
    private val springExpanding = ThreadLocal<Boolean>()
    private val reported = AtomicBoolean(false)

    @Volatile
    private var recentTarget: OwnedGlowTarget? = null

    @Volatile
    private var hasEverActivated = false

    @Volatile
    private var hasActiveGlowTargets = false

    fun install(module: XposedModule, cl: ClassLoader) {
        hookFeatureConfig(module, cl)
        hookFocusExtrasBridge(module, cl)
        hookAnimationController(module, cl)
        hookGlowView(module, cl)
        hookGlowGeometry(module, cl)
        hookLivelySpring(module, cl)

        if (hookedTargets.isNotEmpty() && reported.compareAndSet(false, true)) {
            val summary = hookedTargets.toList().sorted().joinToString(", ")
            val msg = "超级岛原生动效已挂载: $summary"
            module.log(Log.INFO, Constants.LOG_TAG, "FX-01 $msg")
            StatusBridge.report(
                stage = Constants.STAGE_HOOK_OK,
                code = "FX-01",
                message = msg,
            )
        }
    }

    fun onConfigChanged(cfg: ModuleConfigSnapshot) {
        IslandInnerAnimHook.onConfigChanged(cfg)
    }

    fun clear() {
        recentTarget = null
        hasEverActivated = false
        hasActiveGlowTargets = false
        springExpanding.remove()
        glowTargets.clear()
        customizedGlowViews.clear()
        runningGlowViews.clear()
        defaultShaderColors.clear()
        defaultGlowRanges.clear()
        modifiedRangeContainers.clear()
        hookedClasses.clear()
        hookedTargets.clear()
        reported.set(false)
    }

    private fun putGlowTarget(view: Any, target: OwnedGlowTarget) {
        glowTargets[view] = target
        hasActiveGlowTargets = true
    }

    private fun removeGlowTarget(view: Any) {
        synchronized(glowTargets) {
            glowTargets.remove(view)
            hasActiveGlowTargets = glowTargets.isNotEmpty()
        }
    }

    // 1. Enable native HyperOS AGSL shader flag when outer glow is enabled
    private fun hookFeatureConfig(module: XposedModule, cl: ClassLoader) {
        val clazz = HookHelper.findClassOrNull(cl, FEATURE_CONFIG_CLASS) ?: return
        if (!hookedClasses.add(clazz)) return
        val method = runCatching {
            clazz.declaredMethods.firstOrNull {
                it.name == "getFEATURE_DYNAMIC_ISLAND_SHADER" && it.parameterCount == 0
            }
        }.getOrNull() ?: return
        if (
            HookHelper.hookMethod(module, method, "fx:feature:shader") { chain ->
                val cfg = ModuleConfig.current
                if (cfg.enabled && cfg.outerGlowLevel > 0) {
                    true
                } else {
                    chain.proceed()
                }
            } != null
        ) {
            hookedTargets.add("ShaderFlag")
        }
    }

    // 2. Bridge ownership & effect extras from StatusBarNotification into Focus island Bundle
    private fun hookFocusExtrasBridge(module: XposedModule, cl: ClassLoader) {
        val clazz = HookHelper.findClassOrNull(cl, FOCUS_CONTROLLER_CLASS) ?: return
        if (!hookedClasses.add(clazz)) return
        val methods = runCatching { clazz.declaredMethods }.getOrNull().orEmpty()
        var hookedCount = 0
        methods.forEachIndexed { idx, method ->
            if (
                method.name == "setUpDynamicIslandDataBundle" &&
                method.parameterCount == 1 &&
                method.parameterTypes[0].name == StatusBarNotification::class.java.name
            ) {
                val id = "fx:focus:bridge:$idx"
                if (
                    HookHelper.hookMethod(module, method, id) { chain ->
                        val result = chain.proceed()
                        runCatching {
                            val sbn = chain.args.firstOrNull() as? StatusBarNotification ?: return@runCatching
                            if (!IslandTextAlignHook.isOwnedSbn(sbn)) return@runCatching
                            hasEverActivated = true
                            val sourceExtras = sbn.notification?.extras ?: return@runCatching
                            val targetBundle = result as? Bundle ?: return@runCatching
                            for (key in arrayOf(
                                Constants.EXTRA_OWNER_KEY,
                                Constants.EXTRA_GLOW_COLOR,
                                Constants.EXTRA_MIUI_BIG_ISLAND_EFFECT_SRC,
                                Constants.EXTRA_MIUI_EFFECT_SRC,
                            )) {
                                sourceExtras.getString(key)?.let { targetBundle.putString(key, it) }
                            }
                        }
                        result
                    } != null
                ) {
                    hookedCount++
                }
            }
        }
        if (hookedCount > 0) {
            hookedTargets.add("ExtrasBridge")
        }
    }

    // 3. Route glow start/stop, drive inner animations, and restore stock shader when recycled
    private fun hookAnimationController(module: XposedModule, cl: ClassLoader) {
        val clazz = HookHelper.findClassOrNull(cl, ANIMATION_CONTROLLER_CLASS) ?: return
        if (!hookedClasses.add(clazz)) return
        val methods = runCatching { clazz.declaredMethods }.getOrNull().orEmpty()
        var hookedCount = 0
        methods.forEachIndexed { idx, method ->
            if (method.name == "onStateChange" && method.parameterCount >= 1) {
                val id = "fx:anim_ctrl:state:$idx"
                if (
                    HookHelper.hookMethod(module, method, id) { chain ->
                        val stateObj = chain.args.getOrNull(0)
                        val stateName = ReflectionCache.invokeNoArg(stateObj, "getState")?.javaClass?.simpleName
                        val mode = when (stateName) {
                            "BigIsland", "ShowOnceBigIsland" -> MODE_STATUS
                            "Expanded" -> MODE_EXPAND
                            else -> MODE_NONE
                        }
                        val extras = extractExtrasFromState(stateObj)
                        val cfg = ModuleConfig.current
                        val owned = IslandTextAlignHook.isOwnedExtras(extras)
                        if (owned) {
                            hasEverActivated = true
                        }
                        val stageColorArgb = if (owned) {
                            GlowPalette.parseHexColorOrNull(extras?.getString(Constants.EXTRA_GLOW_COLOR))
                        } else {
                            null
                        }
                        val effectKey = when (mode) {
                            MODE_STATUS -> Constants.EXTRA_MIUI_BIG_ISLAND_EFFECT_SRC
                            MODE_EXPAND -> Constants.EXTRA_MIUI_EFFECT_SRC
                            else -> null
                        }
                        val requested = mode != MODE_NONE &&
                            cfg.enabled &&
                            cfg.outerGlowLevel > 0 &&
                            owned &&
                            effectKey != null &&
                            extras?.getString(effectKey) == Constants.EFFECT_OUTER_GLOW

                        val colorArgb = if (requested) stageColorArgb else null

                        if (requested && colorArgb != null) {
                            recentTarget = OwnedGlowTarget(
                                mode = mode,
                                colorArgb = colorArgb,
                                createdAtElapsedMs = SystemClock.elapsedRealtime(),
                            )
                        } else if (mode != MODE_NONE && (!owned || cfg.outerGlowLevel <= 0)) {
                            recentTarget = null
                            resolveGlowView(stateObj, mode)?.let { gv ->
                                removeGlowTarget(gv)
                                restoreDefaultGlowAppearance(gv)
                            }
                        }

                        val result = chain.proceed()

                        runCatching {
                            val gv = resolveGlowView(stateObj, mode)
                            if (requested && colorArgb != null) {
                                val target = OwnedGlowTarget(
                                    mode = mode,
                                    colorArgb = colorArgb,
                                    createdAtElapsedMs = SystemClock.elapsedRealtime(),
                                )
                                recentTarget = target
                                if (gv != null) {
                                    putGlowTarget(gv, target)
                                    invokeGlowMethod(gv, "startGlowEffect")
                                }
                            } else if (mode != MODE_NONE && gv != null && (!owned || cfg.outerGlowLevel <= 0)) {
                                removeGlowTarget(gv)
                                restoreDefaultGlowAppearance(gv)
                                if (owned && cfg.outerGlowLevel <= 0) {
                                    invokeGlowMethod(gv, "stopGlowEffect")
                                }
                            } else if (stateName == "Deleted") {
                                invokeGlowMethod(ReflectionCache.invokeNoArg(stateObj, "getBigIslandView"), "stopGlowEffect")
                            }
                            if (owned || hasEverActivated) {
                                IslandInnerAnimHook.onStateChanged(stateObj, stateName, extras, owned, stageColorArgb)
                                IslandTextAlignHook.onStateChanged(stateObj, stateName, owned)
                            }
                        }
                        result
                    } != null
                ) {
                    hookedCount++
                }
            }
        }
        if (hookedCount > 0) {
            hookedTargets.add("AnimCtrl")
        }
    }

    // 4. Tint & dim AGSL uLightColors, shrink spread area, cap alpha, and manage OS4 shared containers
    private fun hookGlowView(module: XposedModule, cl: ClassLoader) {
        val clazz = HookHelper.findClassOrNull(cl, GLOW_VIEW_CLASS) ?: return
        if (!hookedClasses.add(clazz)) return

        val methods = runCatching { clazz.declaredMethods }.getOrNull().orEmpty()
        val usesOs4Shared = methods.any {
            (it.name == "stopGlowEffect" || it.name == "stopGlowEffect\$miui_dynamicisland_release") &&
                it.parameterCount == 1 &&
                it.parameterTypes[0] == Boolean::class.javaPrimitiveType
        }
        val sharedAccess = if (usesOs4Shared) {
            runCatching {
                SharedGlowAccess(clazz).also { hookSharedGlowHandoff(module, clazz, it) }
            }.getOrNull()
        } else {
            null
        }

        // Hook setAlphaOfGlowEffect for BOTH OS3 and OS4 so owned glow brightness is capped cleanly
        methods.forEachIndexed { idx, method ->
            if (
                method.name.substringBefore('$') == "setAlphaOfGlowEffect" &&
                method.parameterTypes.contentEquals(arrayOf(Float::class.javaPrimitiveType))
            ) {
                HookHelper.hookMethod(module, method, "fx:glow:alpha:$idx") { chain ->
                    if (!hasActiveGlowTargets) {
                        return@hookMethod chain.proceed()
                    }
                    val gv = chain.thisObject ?: return@hookMethod chain.proceed()
                    val cfg = ModuleConfig.current
                    val origAlpha = (chain.args.getOrNull(0) as? Number)?.toFloat() ?: 0f
                    val scaledAlpha: Float
                    val ownedGlow = glowTargets.containsKey(gv)
                    val result = if (ownedGlow && cfg.enabled && cfg.outerGlowLevel > 0) {
                        val profile = GlowPalette.profileForLevel(cfg.outerGlowLevel)
                        scaledAlpha = (origAlpha * profile.alphaScale).coerceIn(0f, 1f)
                        val newArgs = chain.args.toTypedArray()
                        newArgs[0] = scaledAlpha
                        chain.proceed(newArgs)
                    } else {
                        scaledAlpha = origAlpha
                        chain.proceed()
                    }
                    if (usesOs4Shared && sharedAccess != null && scaledAlpha > 0f && ownedGlow) {
                        runCatching { restoreSharedGlowContainers(gv, sharedAccess) }
                    }
                    result
                }
            }
        }

        var hookedCount = 0
        methods.forEachIndexed { idx, method ->
            val isStart = (method.name == "startGlowEffect" ||
                method.name == "startGlowEffect\$miui_dynamicisland_release") &&
                method.parameterCount == 0
            val isStop = (method.name == "stopGlowEffect" ||
                method.name == "stopGlowEffect\$miui_dynamicisland_release") &&
                (method.parameterCount == 0 ||
                    (method.parameterCount == 1 && method.parameterTypes[0] == Boolean::class.javaPrimitiveType))
            val isDetach = usesOs4Shared && method.name == "onDetachedFromWindow" && method.parameterCount == 0
            if (!isStart && !isStop && !isDetach) return@forEachIndexed

            val id = "fx:glow:${method.name}:${method.parameterCount}:$idx"
            if (
                HookHelper.hookMethod(module, method, id) { chain ->
                    val glowView = chain.thisObject
                    val cfg = ModuleConfig.current
                    val activeProfile = if (isStart && glowView != null && cfg.enabled && cfg.outerGlowLevel > 0) {
                        val mode = resolveGlowModeFromView(glowView)
                        val target = resolveOwnedTargetForView(glowView, mode)
                        if (target != null) {
                            val profile = GlowPalette.profileForLevel(cfg.outerGlowLevel)
                            runCatching {
                                applyGlowRange(glowView, profile.rangeScale)
                                applyGlowPalette(glowView, target.colorArgb, profile.brightnessScale)
                            }
                            profile
                        } else {
                            runCatching { restoreDefaultGlowAppearance(glowView) }
                            null
                        }
                    } else {
                        if (isStart && glowView != null) {
                            runCatching { restoreDefaultGlowAppearance(glowView) }
                        }
                        null
                    }

                    if (!usesOs4Shared) {
                        val result = chain.proceed()
                        if (activeProfile != null && glowView != null) {
                            runCatching {
                                val container = invokeNoArg(glowView, "getMContainer") as? View
                                if (container != null && container.alpha > activeProfile.alphaScale) {
                                    container.alpha = activeProfile.alphaScale
                                }
                            }
                        }
                        return@hookMethod result
                    }

                    val result = chain.proceed()
                    if (glowView != null) {
                        runCatching {
                            if (isStart) {
                                if (activeProfile != null &&
                                    readField(glowView, "enabledGlowEffect") == true &&
                                    glowTargets.containsKey(glowView)
                                ) {
                                    synchronized(runningGlowViews) {
                                        if (runningGlowViews.size < MAX_RUNNING_GLOW_VIEWS) {
                                            runningGlowViews.add(glowView)
                                        }
                                    }
                                    if (sharedAccess != null) {
                                        capSharedEffectAlpha(glowView, sharedAccess, activeProfile.alphaScale)
                                        restoreSharedGlowContainers(glowView, sharedAccess)
                                    }
                                }
                            } else if (isStop || isDetach) {
                                runningGlowViews.remove(glowView)
                                if (sharedAccess != null) {
                                    restoreOtherRunningOwnedGlow(glowView, sharedAccess)
                                }
                            }
                        }
                    }
                    result
                } != null
            ) {
                hookedCount++
            }
        }
        if (hookedCount > 0) {
            hookedTargets.add("GlowView")
        }
    }

    private fun hookSharedGlowHandoff(
        module: XposedModule,
        clazz: Class<*>,
        access: SharedGlowAccess,
    ) {
        runCatching {
            val lightClass = clazz.getMethod("getMContainer").returnType
            val visMethod = lightClass.getDeclaredMethod(
                "onVisibilityChanged",
                View::class.java,
                Int::class.javaPrimitiveType,
            )
            HookHelper.hookMethod(module, visMethod, "fx:glow:light_vis") { chain ->
                val result = chain.proceed()
                runCatching {
                    val parent = (chain.thisObject as? View)?.parent
                    if (parent != null && clazz.isInstance(parent) && glowTargets.containsKey(parent)) {
                        restoreSharedGlowContainers(parent, access)
                    }
                }
                result
            }
        }
    }

    private fun capSharedEffectAlpha(
        glowView: Any,
        access: SharedGlowAccess,
        maxAlpha: Float,
    ) {
        val upperEffect = access.upperEffect.get(glowView) as? View
        val bottomEffect = access.bottomEffect.get(glowView) as? View
        if (upperEffect != null && upperEffect.alpha > maxAlpha) {
            upperEffect.alpha = maxAlpha
        }
        if (bottomEffect != null && bottomEffect.alpha > maxAlpha) {
            bottomEffect.alpha = maxAlpha
        }
    }

    private fun restoreOtherRunningOwnedGlow(stoppedView: Any, access: SharedGlowAccess) {
        val active = synchronized(runningGlowViews) {
            runningGlowViews.firstOrNull { it !== stoppedView && glowTargets.containsKey(it) }
        } ?: return
        restoreSharedGlowContainers(active, access)
    }

    private fun restoreSharedGlowContainers(glowView: Any, access: SharedGlowAccess) {
        val cfg = ModuleConfig.current
        if (!cfg.enabled || cfg.outerGlowLevel <= 0) return
        if (!access.glowClass.isInstance(glowView) || !access.enabled.getBoolean(glowView)) return
        val host = glowView as? View ?: return
        val rawAlpha = access.alpha.getFloat(glowView)
        if (!rawAlpha.isFinite() || rawAlpha <= 0f || !host.isShown || host.alpha <= 0f) return
        val profile = GlowPalette.profileForLevel(cfg.outerGlowLevel)
        // Avoid double-multiplying (already scaled in setAlphaOfGlowEffect) while preventing spikes
        val effectiveAlpha = rawAlpha.coerceAtMost(profile.alphaScale)
        val upper = access.upperContainer.get(glowView) as? View ?: return
        val bottom = access.bottomContainer.get(glowView) as? View ?: return
        val upperEffect = access.upperEffect.get(glowView) as? View ?: return
        val bottomEffect = access.bottomEffect.get(glowView) as? View ?: return
        if (
            upper.visibility == View.VISIBLE &&
            bottom.visibility == View.VISIBLE &&
            upperEffect.visibility == View.VISIBLE &&
            bottomEffect.visibility == View.VISIBLE &&
            upperEffect.alpha == effectiveAlpha &&
            bottomEffect.alpha == effectiveAlpha
        ) {
            return
        }
        var owner = host.parent
        while (owner is View && !access.contentClass.isInstance(owner)) {
            owner = owner.parent
        }
        if (!access.contentClass.isInstance(owner)) return
        val activeSlot = when (access.state.invoke(owner)?.javaClass?.simpleName) {
            "BigIsland", "ShowOnceBigIsland" -> access.bigIsland.invoke(owner)
            "Expanded" -> access.expanded.invoke(owner)
            else -> null
        }
        if (activeSlot !== glowView) return
        if (upperEffect.parent !== upper || bottomEffect.parent !== bottom) return
        upper.visibility = View.VISIBLE
        bottom.visibility = View.VISIBLE
        upperEffect.visibility = View.VISIBLE
        bottomEffect.visibility = View.VISIBLE
        upperEffect.alpha = effectiveAlpha
        bottomEffect.alpha = effectiveAlpha
        upperEffect.invalidate()
        bottomEffect.invalidate()
    }

    // 5. Keep glow bounds locked to the pill/card during morphs for owned views (zero-alloc per frame)
    private fun hookGlowGeometry(module: XposedModule, cl: ClassLoader) {
        val delegate = HookHelper.findClassOrNull(cl, ANIMATION_DELEGATE_CLASS) ?: return
        val update = runCatching { delegate.getDeclaredMethod("containerScheduleUpdate") }.getOrNull() ?: return
        val snapshot = runCatching {
            delegate.getDeclaredMethod("snapshotProperties").apply { isAccessible = true }
        }.getOrNull() ?: return
        val viewField = runCatching {
            delegate.getDeclaredField("view").apply { isAccessible = true }
        }.getOrNull() ?: return
        val updaterField = runCatching {
            delegate.getDeclaredField("propertyUpdater").apply { isAccessible = true }
        }.getOrNull() ?: return
        val radiusMethod = runCatching {
            updaterField.type.getDeclaredMethod(
                "containerClipRadius",
                Float::class.javaPrimitiveType,
                Float::class.javaPrimitiveType,
            ).apply { isAccessible = true }
        }.getOrNull() ?: return
        val snapCls = snapshot.returnType
        val mX = runCatching { snapCls.getMethod("getContainerX") }.getOrNull() ?: return
        val mTransY = runCatching { snapCls.getMethod("getContainerTransY") }.getOrNull() ?: return
        val mClipStart = runCatching { snapCls.getMethod("getContainerClipStart") }.getOrNull() ?: return
        val mClipTop = runCatching { snapCls.getMethod("getContainerClipTop") }.getOrNull() ?: return
        val mClipEnd = runCatching { snapCls.getMethod("getContainerClipEnd") }.getOrNull() ?: return
        val mClipBottom = runCatching { snapCls.getMethod("getContainerClipBottom") }.getOrNull() ?: return
        val ownerStateMethod = ReflectionCache.findNoArgMethod(viewField.type, "getState")
        val ownerExpandedMethod = ReflectionCache.findNoArgMethod(viewField.type, "getExpandedView")
        val ownerBigMethod = ReflectionCache.findNoArgMethod(viewField.type, "getBigIslandView")

        if (
            HookHelper.hookMethod(module, update, "fx:delegate:glow_geom") { chain ->
                val result = chain.proceed()
                if (!hasEverActivated) return@hookMethod result
                runCatching {
                    val cfg = ModuleConfig.current
                    if (!cfg.enabled || cfg.outerGlowLevel <= 0) return@runCatching
                    val owner = viewField.get(chain.thisObject) as? View ?: return@runCatching
                    if (!IslandTextAlignHook.isOwnedContentView(owner)) return@runCatching
                    val stateObj = if (ownerStateMethod != null) {
                        ownerStateMethod.invoke(owner)
                    } else {
                        ReflectionCache.invokeNoArg(owner, "getState")
                    }
                    val stateName = stateObj?.javaClass?.simpleName
                    val glow = when (stateName) {
                        "Expanded" -> if (ownerExpandedMethod != null) {
                            ownerExpandedMethod.invoke(owner)
                        } else {
                            ReflectionCache.invokeNoArg(owner, "getExpandedView")
                        }
                        "BigIsland", "ShowOnceBigIsland" -> if (ownerBigMethod != null) {
                            ownerBigMethod.invoke(owner)
                        } else {
                            ReflectionCache.invokeNoArg(owner, "getBigIslandView")
                        }
                        else -> null
                    } ?: return@runCatching
                    val posMethod = ReflectionCache.findMethod(
                        glow.javaClass,
                        "updateGlowEffectAnim:5",
                        includePublicInherited = true,
                    ) {
                        it.name.substringBefore('$') == "updateGlowEffectAnim" && it.parameterCount == 5
                    } ?: return@runCatching
                    val snap = snapshot.invoke(chain.thisObject) ?: return@runCatching
                    val b0 = (mX.invoke(snap) as Number).toFloat()
                    val b1 = (mTransY.invoke(snap) as Number).toFloat()
                    val b2 = (mClipStart.invoke(snap) as Number).toFloat()
                    val b3 = (mClipTop.invoke(snap) as Number).toFloat()
                    val b4 = (mClipEnd.invoke(snap) as Number).toFloat()
                    val b5 = (mClipBottom.invoke(snap) as Number).toFloat()
                    val radius = radiusMethod.invoke(updaterField.get(chain.thisObject), b3, b5)
                    posMethod.invoke(glow, b0 + b2, b1 + b3, b0 + b4, b1 + b5, radius)
                }
                result
            } != null
        ) {
            hookedTargets.add("GlowGeom")
        }
    }

    // 6. Native Folme spring expand/collapse morph strictly scoped to Antigravity / self-test views
    private fun hookLivelySpring(module: XposedModule, cl: ClassLoader) {
        val delegate = HookHelper.findClassOrNull(cl, ANIMATION_DELEGATE_CLASS) ?: return
        if (!hookedClasses.add(delegate)) return
        val executor = sequenceOf("ui", "p110ui", "p120ui").mapNotNull { pkg ->
            HookHelper.findClassOrNull(
                cl,
                "miui.systemui.dynamicisland.anim.$pkg.animator.IslandTransitionExecutor",
            )
        }.firstOrNull() ?: return

        runCatching {
            val stateClass = cl.loadClass("miuix.animation.controller.AnimState")
            val cfgClass = cl.loadClass("miuix.animation.base.AnimConfig")
            val propClass = cl.loadClass("miuix.animation.property.FloatProperty")
            val easeClass = cl.loadClass("miuix.animation.utils.EaseManager")
            val easeStyleClass = cl.loadClass("miuix.animation.utils.EaseManager\$EaseStyle")
            val companion = delegate.getDeclaredField("Companion").apply { isAccessible = true }.get(null)
            fun getProp(name: String): Any? = runCatching {
                companion.javaClass.getMethod("get$name").invoke(companion)
            }.getOrNull()

            val springProps = listOfNotNull(
                getProp("CONTAINER_CLIP_TOP_PROGRESS"),
                getProp("CONTAINER_CLIP_BOTTOM_PROGRESS"),
                getProp("CONTAINER_CLIP_START_PROGRESS"),
                getProp("CONTAINER_CLIP_END_PROGRESS"),
                getProp("CONTAINER_WIDTH"),
                getProp("CONTAINER_SCALE_X"),
                getProp("EXPANDED_SCALE_X"),
                getProp("EXPANDED_SCALE_Y"),
                getProp("BIG_ISLAND_SCALE"),
                getProp("CONTAINER_TRANS_Y"),
                getProp("EXPANDED_TRANS_Y"),
                getProp("BIG_ISLAND_TRANS_Y"),
                getProp("SMALL_ISLAND_TRANS_Y"),
            )
            val fadeProps = listOfNotNull(
                getProp("EXPANDED_ALPHA"),
                getProp("EXPANDED_BLUR"),
            )
            val configCopy = cfgClass.getConstructor(cfgClass)
            val special = cfgClass.getMethod("setSpecial", propClass, easeStyleClass, FloatArray::class.java)
            val delayedSpecial = cfgClass.getMethod(
                "setSpecial",
                propClass,
                easeStyleClass,
                Long::class.javaPrimitiveType,
                FloatArray::class.java,
            )
            val getStyle = easeClass.getMethod("getStyle", Int::class.javaPrimitiveType, FloatArray::class.java)
            val execute = executor.declaredMethods.firstOrNull {
                it.name == "execute" && it.parameterCount == 10 && it.parameterTypes[0] == stateClass
            } ?: return@runCatching

            val transitionMap = mapOf(
                "bigIslandToExpandedAnimation" to true,
                "smallIslandToExpandedAnimation" to true,
                "expandedToBigIslandAnimation" to false,
                "expandedToSmallIslandAnimation" to false,
            )
            val sources = delegate.declaredMethods.filter {
                it.name in transitionMap && it.parameterCount == 1
            }
            if (sources.isEmpty()) return@runCatching

            HookHelper.hookMethod(module, execute, "fx:spring:execute") { chain ->
                val expanding = springExpanding.get() ?: return@hookMethod chain.proceed()
                if (chain.args.getOrNull(3) == true) return@hookMethod chain.proceed()
                val args = chain.args.toTypedArray()
                val prepared = runCatching {
                    val config = args.getOrNull(1)?.let { configCopy.newInstance(it) }
                        ?: cfgClass.getConstructor().newInstance()
                    val response = if (expanding) 0.42f else 0.46f
                    val spring = getStyle.invoke(null, -2, floatArrayOf(0.72f, response))
                    springProps.forEach { prop ->
                        special.invoke(config, prop, spring, floatArrayOf())
                    }
                    val fade = getStyle.invoke(null, -2, floatArrayOf(1.0f, 0.30f))
                    val fadeDelay = if (expanding) 45L else 85L
                    fadeProps.forEach { prop ->
                        delayedSpecial.invoke(config, prop, fade, fadeDelay, floatArrayOf())
                    }
                    args[1] = config
                }.isSuccess
                if (prepared) chain.proceed(args) else chain.proceed()
            } ?: return@runCatching

            var sourceCount = 0
            sources.forEachIndexed { idx, method ->
                val isExpanding = transitionMap.getValue(method.name)
                if (
                    HookHelper.hookMethod(module, method, "fx:spring:${method.name}:$idx") { chain ->
                        if (!hasEverActivated) return@hookMethod chain.proceed()
                        val cfg = ModuleConfig.current
                        val view = chain.args.firstOrNull() as? View
                        if (
                            !cfg.enabled ||
                            !cfg.islandAnimations ||
                            view == null ||
                            !IslandTextAlignHook.isOwnedContentView(view)
                        ) {
                            return@hookMethod chain.proceed()
                        }
                        val prev = springExpanding.get()
                        springExpanding.set(isExpanding)
                        try {
                            chain.proceed()
                        } finally {
                            if (prev == null) springExpanding.remove() else springExpanding.set(prev)
                        }
                    } != null
                ) {
                    sourceCount++
                }
            }
            if (sourceCount > 0) {
                hookedTargets.add("FolmeSpring")
            }
        }
    }

    private fun resolveOwnedTargetForView(glowView: Any, mode: Int): OwnedGlowTarget? {
        if (mode == MODE_NONE) return null
        val now = SystemClock.elapsedRealtime()
        val bound = glowTargets[glowView]?.takeIf { it.mode == mode }
        val recent = recentTarget?.takeIf {
            it.mode == mode && (now - it.createdAtElapsedMs) <= RECENT_TTL_MS
        }
        return when {
            recent != null && (bound == null || recent.createdAtElapsedMs >= bound.createdAtElapsedMs) -> recent
            bound != null -> bound
            else -> null
        }
    }

    private fun applyGlowRange(glowView: Any, rangeScale: Float) {
        val container = invokeNoArg(glowView, "getMContainer") ?: return
        val defaultRange = defaultGlowRanges[container] ?: run {
            val stock = (invokeNoArg(container, "getSizeOfGlowArea") as? Number)?.toFloat()
            if (stock != null && stock.isFinite() && stock > 0f) {
                defaultGlowRanges[container] = stock
                stock
            } else {
                null
            }
        } ?: return
        val targetRange = defaultRange * rangeScale.coerceIn(0f, 1f)
        if (invokeFloatSetter(container, "setSizeOfGlowArea", targetRange)) {
            modifiedRangeContainers.add(container)
        }
    }

    private fun restoreDefaultGlowRange(glowView: Any) {
        val container = invokeNoArg(glowView, "getMContainer") ?: return
        if (!modifiedRangeContainers.contains(container)) return
        val defaultRange = defaultGlowRanges[container] ?: return
        if (invokeFloatSetter(container, "setSizeOfGlowArea", defaultRange)) {
            modifiedRangeContainers.remove(container)
        }
    }

    private fun applyGlowPalette(glowView: Any, colorArgb: Int, brightnessScale: Float) {
        val shader = resolveLightBgShader(glowView) ?: return
        val runtimeShader = resolveRuntimeShader(shader) ?: return
        val shaderClass = shader.javaClass
        val base = obtainDefaultLightColors(shaderClass) ?: readInstanceLightColors(shader)
        if (base != null) {
            defaultShaderColors.putIfAbsent(shaderClass, base.copyOf())
        }
        val palette = GlowPalette.buildHarmonicPalette(base, colorArgb, brightnessScale)
        customizedGlowViews.add(glowView)
        setFloatUniform(runtimeShader, "uLightColors", palette)
        setFloatUniform(runtimeShader, "uUseBaseColor", floatArrayOf(0f))
    }

    private fun restoreDefaultGlowAppearance(glowView: Any) {
        restoreDefaultGlowRange(glowView)
        restoreDefaultGlowColor(glowView)
    }

    private fun restoreDefaultGlowColor(glowView: Any) {
        if (!customizedGlowViews.contains(glowView)) return
        val shader = resolveLightBgShader(glowView) ?: return
        val runtimeShader = resolveRuntimeShader(shader) ?: return
        val colors = obtainDefaultLightColors(shader.javaClass) ?: return
        if (setFloatUniform(runtimeShader, "uLightColors", colors)) {
            setFloatUniform(runtimeShader, "uUseBaseColor", floatArrayOf(0f))
            customizedGlowViews.remove(glowView)
        }
    }

    private fun invokeFloatSetter(target: Any, methodName: String, value: Float): Boolean {
        val method = ReflectionCache.findMethod(target.javaClass, "float_setter:$methodName") {
            it.name == methodName &&
                it.parameterCount == 1 &&
                it.parameterTypes[0] == Float::class.javaPrimitiveType
        } ?: return false
        return runCatching {
            method.invoke(target, value)
            true
        }.getOrDefault(false)
    }

    private fun resolveLightBgShader(glowView: Any): Any? {
        val container = invokeNoArg(glowView, "getMContainer") ?: return null
        val getter = ReflectionCache.findMethod(container.javaClass, "contains:getMShader") {
            it.parameterCount == 0 && it.name.contains("getMShader")
        } ?: return null
        return runCatching { getter.invoke(container) }.getOrNull()
    }

    private fun resolveRuntimeShader(shader: Any): Any? {
        val texGetter = ReflectionCache.findMethod(shader.javaClass, "contains:getMTextureShader") {
            it.parameterCount == 0 && it.name.contains("getMTextureShader")
        }
        if (texGetter != null) {
            runCatching { texGetter.invoke(shader) }.getOrNull()?.let { return it }
        }
        invokeNoArg(shader, "getRuntimeShader")?.let { return it }
        invokeNoArg(shader, "getMRuntimeShader")?.let { return it }
        return readField(shader, "mRuntimeShader")
    }

    private fun obtainDefaultLightColors(shaderClass: Class<*>): FloatArray? {
        defaultShaderColors[shaderClass]?.let { return it.copyOf() }
        val exact = ReflectionCache.findField(shaderClass, LIGHT_BG_SHADER_FIELD)
        val candidate = exact ?: shaderClass.declaredFields.firstOrNull {
            it.type == FloatArray::class.java &&
                Modifier.isStatic(it.modifiers) &&
                it.name.contains("LIGHT", ignoreCase = true)
        }?.apply { isAccessible = true }
        val arr = runCatching { (candidate?.get(null) as? FloatArray)?.copyOf() }.getOrNull()
        if (arr != null) {
            defaultShaderColors.putIfAbsent(shaderClass, arr.copyOf())
        }
        return arr
    }

    private fun readInstanceLightColors(shader: Any): FloatArray? {
        val field = shader.javaClass.declaredFields.firstOrNull {
            it.type == FloatArray::class.java && it.name.contains("LIGHT", ignoreCase = true)
        }?.apply { isAccessible = true } ?: return null
        return runCatching { (field.get(shader) as? FloatArray)?.copyOf() }.getOrNull()
    }

    private fun setFloatUniform(runtimeShader: Any, uniform: String, values: FloatArray): Boolean {
        val method = ReflectionCache.findMethod(
            runtimeShader.javaClass,
            "setFloatUniform:str_farr",
            includePublicInherited = true,
        ) {
            it.name == "setFloatUniform" &&
                it.parameterCount == 2 &&
                it.parameterTypes[0] == String::class.java &&
                it.parameterTypes[1] == FloatArray::class.java
        } ?: ReflectionCache.findMethod(runtimeShader.javaClass, "setFloatUniform:decl:str_farr") {
            it.name == "setFloatUniform" &&
                it.parameterCount == 2 &&
                it.parameterTypes[0] == String::class.java &&
                it.parameterTypes[1] == FloatArray::class.java
        } ?: return false
        return runCatching {
            method.invoke(runtimeShader, uniform, values)
            true
        }.getOrDefault(false)
    }

    private fun resolveGlowView(stateObj: Any?, mode: Int): Any? = when (mode) {
        MODE_STATUS -> invokeNoArg(stateObj, "getBigIslandView")
        MODE_EXPAND -> invokeNoArg(stateObj, "getExpandedView")
        else -> null
    }

    private fun resolveGlowModeFromView(glowView: Any): Int {
        val name = glowView.javaClass.name
        return when {
            name.contains("DynamicIslandExpandedView") -> MODE_EXPAND
            name.contains("DynamicIslandBigIslandView") -> MODE_STATUS
            else -> MODE_NONE
        }
    }

    private fun extractExtrasFromState(stateObj: Any?): Bundle? {
        if (stateObj == null) return null
        for (name in listOf("getCurrentIslandData", "getIslandData", "getData")) {
            val data = invokeNoArg(stateObj, name) ?: continue
            IslandTextAlignHook.extractExtrasFromData(data)?.let { return it }
        }
        return null
    }

    private fun invokeGlowMethod(view: Any?, baseName: String) {
        if (view == null) return
        ReflectionCache.findNoArgMethod(view.javaClass, baseName)?.let {
            runCatching { it.invoke(view) }
            return
        }
        ReflectionCache.findNoArgMethod(view.javaClass, "$baseName\$miui_dynamicisland_release")?.let {
            runCatching { it.invoke(view) }
            return
        }
        invokeNoArg(view, "getGlowEffectView")?.let { inner ->
            invokeGlowMethod(inner, baseName)
        }
    }

    private fun invokeNoArg(target: Any?, methodName: String): Any? =
        ReflectionCache.invokeNoArg(target, methodName)

    private fun readField(target: Any, fieldName: String): Any? =
        ReflectionCache.readField(target, fieldName)
}
