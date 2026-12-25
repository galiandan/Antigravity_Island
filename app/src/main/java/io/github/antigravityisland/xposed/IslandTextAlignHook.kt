package io.github.antigravityisland.xposed

import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.service.notification.StatusBarNotification
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.antigravityisland.core.Constants
import io.github.antigravityisland.core.GlowPalette
import io.github.antigravityisland.core.ModuleConfig
import io.github.antigravityisland.core.ModuleConfigSnapshot
import io.github.antigravityisland.core.StatusBridge
import io.github.libxposed.api.XposedModule
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Centers the left-side status label in HyperOS 4's Super Island pill (`bigIslandArea.imageTextInfoLeft`)
 * strictly for Antigravity and self-test islands, keeping the Antigravity logo pinned in place and
 * restoring stock layout whenever SystemUI recycles a view for any other app.
 *
 * Performance safeguards:
 *  - Early-returns in `install()` when `DynamicIslandContentView` is absent from a ClassLoader.
 *  - Never creates `TextSlot`s or attaches `OnLayoutChangeListener`s for non-Antigravity views.
 *  - Caches `row`, `textHost`, `textView`, and `lastRowChildCount` to avoid tree walks on layout ticks.
 *  - Uses `ReflectionCache` for all reflection lookups.
 */
object IslandTextAlignHook {

    private const val CONTENT_VIEW_CLASS =
        "miui.systemui.dynamicisland.window.content.DynamicIslandContentView"
    private const val FAKE_CONTENT_VIEW_CLASS =
        "miui.systemui.dynamicisland.window.content.DynamicIslandContentFakeView"

    private val HOLDER_CLASSES = listOf(
        "miui.systemui.dynamicisland.module.IslandIconViewHolder",
        "miui.systemui.dynamicisland.module.IslandImageTextViewHolder",
        "miui.systemui.dynamicisland.module.IslandImageTextView2Holder",
        "miui.systemui.dynamicisland.module.IslandImageTextView3Holder",
        "miui.systemui.dynamicisland.module.IslandImageTextView4Holder",
        "miui.systemui.dynamicisland.module.IslandProgressTextViewHolder",
        "miui.systemui.dynamicisland.module.IslandRightTextViewHolder",
        "miui.systemui.dynamicisland.module.IslandFixedWidthDigitViewHolder",
        "miui.systemui.dynamicisland.module.IslandSameWidthDigitViewHolder",
        "miui.systemui.dynamicisland.module.IslandCombineImageViewHolder",
        "miui.systemui.dynamicisland.module.IslandIconFixedWidthTextHolder",
        "miui.systemui.dynamicisland.module.IslandTextOverIconHolder",
        "miui.systemui.dynamicisland.module.IslandTextViewHolder",
    )

    private val CONTENT_VIEW_METHODS = listOf(
        "initBigIslandView",
        "updateBigIslandView",
        "updateBigIslandViewWidth",
    )

    private class TextSlot(
        val rootRef: WeakReference<View>,
        val areaRef: WeakReference<ViewGroup>,
        var rowRef: WeakReference<ViewGroup>,
        var textHostRef: WeakReference<View>,
        var textViewRef: WeakReference<TextView>?,
        var wrapperRefs: List<WeakReference<View>>,
        var lastRowChildCount: Int,
        val listener: View.OnLayoutChangeListener,
        val attachListener: View.OnAttachStateChangeListener,
        val listenedViews: MutableList<WeakReference<View>> = ArrayList(),
        var applying: Boolean = false,
        var lastDebugSig: String = "",
    )

    private val hookedClasses = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<Class<*>, Boolean>())
    )
    private val ownedContentViews = Collections.synchronizedMap(WeakHashMap<View, Boolean>())
    private val slots = Collections.synchronizedMap(WeakHashMap<View, TextSlot>())
    private val pendingAttachRoots = Collections.synchronizedSet(
        Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    )
    private val originalWidths = Collections.synchronizedMap(WeakHashMap<View, Int>())
    private val originalGravities = Collections.synchronizedMap(WeakHashMap<TextView, Int>())
    private val reported = AtomicBoolean(false)
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var hasActiveSlots = false

    @Volatile
    private var contentViewClassRef: WeakReference<Class<*>>? = null

    @Volatile
    private var fakeContentViewClassRef: WeakReference<Class<*>>? = null

    fun install(module: XposedModule, cl: ClassLoader) {
        // Fast probe: skip probing 14 extra classes on unrelated ClassLoaders
        val contentClass = HookHelper.findClassOrNull(cl, CONTENT_VIEW_CLASS) ?: return
        contentViewClassRef = WeakReference(contentClass)
        var newlyHooked = 0

        if (hookedClasses.add(contentClass)) {
            for (methodName in CONTENT_VIEW_METHODS) {
                val count = HookHelper.hookAllMethods(
                    module = module,
                    clazz = contentClass,
                    methodName = methodName,
                    idPrefix = "align:content:$methodName",
                ) { chain ->
                    val contentView = chain.thisObject as? View
                    var preExtras: Bundle? = null
                    var preOwned = false
                    var hasExtras = false
                    if (contentView != null) {
                        runCatching {
                            preExtras = resolveExtrasFromArgsOrOwner(chain.args, contentView)
                            if (preExtras != null) {
                                val sbn = extractSbn(preExtras)
                                preOwned = isOwnedExtras(preExtras, sbn)
                                ownedContentViews[contentView] = preOwned
                                hasExtras = true
                            }
                        }
                    }
                    val result = chain.proceed()
                    if (contentView != null) {
                        runCatching {
                            syncFromContentView(contentView, ModuleConfig.current)
                            if (hasExtras) {
                                val colorArgb = if (preOwned) {
                                    GlowPalette.parseHexColorOrNull(preExtras?.getString(Constants.EXTRA_GLOW_COLOR))
                                } else {
                                    null
                                }
                                IslandInnerAnimHook.onBigIslandUpdated(contentView, preOwned, colorArgb)
                            }
                        }
                    }
                    result
                }
                newlyHooked += count
            }
        }

        HookHelper.findClassOrNull(cl, FAKE_CONTENT_VIEW_CLASS)?.let { clazz ->
            fakeContentViewClassRef = WeakReference(clazz)
            if (hookedClasses.add(clazz)) {
                val count = HookHelper.hookAllMethods(
                    module = module,
                    clazz = clazz,
                    methodName = "updateBigIslandView",
                    idPrefix = "align:fake:updateBig",
                ) { chain ->
                    val fakeView = chain.thisObject as? View
                    if (fakeView != null) {
                        runCatching {
                            val extras = resolveExtrasFromArgsOrOwner(chain.args, fakeView)
                            if (extras != null) {
                                val sbn = extractSbn(extras)
                                ownedContentViews[fakeView] = isOwnedExtras(extras, sbn)
                            } else {
                                val realView = ReflectionCache.invokeNoArg(fakeView, "getRealView") as? View
                                if (realView != null) {
                                    ownedContentViews[fakeView] = isOwnedContentView(realView)
                                }
                            }
                        }
                    }
                    val result = chain.proceed()
                    if (fakeView != null) {
                        runCatching {
                            syncFromContentView(fakeView, ModuleConfig.current)
                        }
                    }
                    result
                }
                newlyHooked += count
            }
        }

        for (className in HOLDER_CLASSES) {
            HookHelper.findClassOrNull(cl, className)?.let { clazz ->
                if (!hookedClasses.add(clazz)) return@let
                val methods = runCatching { clazz.declaredMethods }.getOrNull().orEmpty()
                var classHooked = 0
                methods.forEachIndexed { idx, method ->
                    val match = when (method.name) {
                        "bind", "updatePartial" -> method.parameterTypes.size == 2
                        "updateWidth" -> method.parameterTypes.size == 1 &&
                            method.parameterTypes[0] == Int::class.javaPrimitiveType
                        else -> false
                    }
                    if (!match) return@forEachIndexed
                    val id = "align:${clazz.simpleName}:${method.name}:${method.parameterTypes.size}:$idx"
                    if (
                        HookHelper.hookMethod(module, method, id) { chain ->
                            val result = chain.proceed()
                            runCatching {
                                val holder = chain.thisObject ?: return@runCatching
                                onHolderUpdated(holder, ModuleConfig.current)
                            }
                            result
                        } != null
                    ) {
                        classHooked++
                    }
                }
                newlyHooked += classHooked
            }
        }

        if (newlyHooked > 0 && reported.compareAndSet(false, true)) {
            val msg = "左侧文字居中钩子已挂载 (hooks=$newlyHooked)"
            module.log(Log.INFO, Constants.LOG_TAG, "ALIGN-01 $msg")
            StatusBridge.report(
                stage = Constants.STAGE_HOOK_OK,
                code = "ALIGN-01",
                message = msg,
            )
        }
    }

    fun onStateChanged(stateObj: Any?, stateName: String?, owned: Boolean) {
        if (stateObj !is View) return
        ownedContentViews[stateObj] = owned
        if (stateName == "BigIsland" || stateName == "ShowOnceBigIsland") {
            if (!owned && !hasActiveSlots) return
            runOnMain {
                runCatching { syncFromContentView(stateObj, ModuleConfig.current) }
                if (owned) {
                    stateObj.post {
                        runCatching { syncFromContentView(stateObj, ModuleConfig.current) }
                    }
                }
            }
        } else if (stateName == "Deleted" || stateName == "SmallIsland") {
            if (!owned && hasActiveSlots) {
                runOnMain { restoreSlotsUnder(stateObj) }
            }
        }
    }

    fun onConfigChanged(cfg: ModuleConfigSnapshot) {
        if (!hasActiveSlots) return
        val snapshot = synchronized(slots) { slots.values.toList() }
        if (snapshot.isEmpty()) return
        runOnMain {
            snapshot.forEach { slot ->
                runCatching { applySlot(slot, cfg) }
            }
        }
    }

    fun clear() {
        val snapshot = synchronized(slots) {
            val list = slots.values.toList()
            slots.clear()
            hasActiveSlots = false
            list
        }
        runOnMain {
            snapshot.forEach(::cleanupSlot)
        }
        ownedContentViews.clear()
        pendingAttachRoots.clear()
        originalWidths.clear()
        originalGravities.clear()
        hookedClasses.clear()
        reported.set(false)
        contentViewClassRef = null
        fakeContentViewClassRef = null
    }

    fun isOwnedContentView(view: View?): Boolean {
        var current: View? = view
        while (current != null) {
            val cached = ownedContentViews[current]
            if (cached != null) return cached
            val contentCls = contentViewClassRef?.get()
            val fakeCls = fakeContentViewClassRef?.get()
            val isContentView = (contentCls != null && contentCls.isInstance(current)) ||
                (fakeCls != null && fakeCls.isInstance(current)) ||
                current.javaClass.name == CONTENT_VIEW_CLASS ||
                current.javaClass.name == FAKE_CONTENT_VIEW_CLASS
            if (isContentView) {
                val extras = extractExtrasFromOwner(current)
                if (extras != null) {
                    val sbn = extractSbn(extras)
                    val owned = isOwnedExtras(extras, sbn)
                    ownedContentViews[current] = owned
                    return owned
                }
                if (current.javaClass.name == FAKE_CONTENT_VIEW_CLASS ||
                    (fakeCls != null && fakeCls.isInstance(current))
                ) {
                    val realView = ReflectionCache.invokeNoArg(current, "getRealView") as? View
                    if (realView != null && realView !== current) {
                        val owned = isOwnedContentView(realView)
                        ownedContentViews[current] = owned
                        return owned
                    }
                }
                return false
            }
            current = current.parent as? View
        }
        return false
    }

    fun isOwnedSbn(sbn: StatusBarNotification?): Boolean {
        if (sbn == null) return false
        val pkg = sbn.packageName ?: return false
        if (pkg == Constants.ANTIGRAVITY_PKG) return true
        if (pkg == Constants.MODULE_PKG) {
            return sbn.notification?.extras?.getBoolean(Constants.EXTRA_SELF_TEST_FLAG, false) == true
        }
        return sbn.notification?.extras?.getString(Constants.EXTRA_OWNER_KEY) == Constants.OWNER_VALUE
    }

    fun isOwnedExtras(extras: Bundle?, sbn: StatusBarNotification? = null): Boolean {
        if (sbn != null && isOwnedSbn(sbn)) return true
        if (extras == null) return false
        if (extras.getString(Constants.EXTRA_OWNER_KEY) == Constants.OWNER_VALUE) return true
        val nestedSbn = extractSbn(extras)
        if (nestedSbn != null && isOwnedSbn(nestedSbn)) return true
        return false
    }

    private fun resolveExtrasFromArgsOrOwner(args: List<Any?>, owner: View): Bundle? {
        for (i in args.indices) {
            val arg = args[i] ?: continue
            extractExtrasFromData(arg)?.let { return it }
        }
        return extractExtrasFromOwner(owner)
    }

    private fun syncFromContentView(contentView: View, cfg: ModuleConfigSnapshot) {
        val shouldCenter = cfg.enabled && cfg.centerLeftText && isOwnedContentView(contentView)
        if (!shouldCenter) {
            if (hasActiveSlots) {
                restoreSlotsUnder(contentView)
            }
            return
        }
        val areaLeft = resolveAreaLeft(contentView) ?: return
        val root = findContentRootInArea(areaLeft) ?: return
        bindAndApplySlot(root, areaLeft, cfg)
    }

    private fun resolveAreaLeft(contentView: View): ViewGroup? {
        val direct = ReflectionCache.invokeNoArg(contentView, "getBigIslandAreaLeft") as? ViewGroup
        if (direct != null) return direct
        val bigView = ReflectionCache.invokeNoArg(contentView, "getBigIslandView") as? View ?: contentView
        return findLeftPillArea(bigView)
    }

    private fun findLeftPillArea(root: View): ViewGroup? {
        if (root !is ViewGroup) return null
        if (root is LinearLayout && root.childCount == 3) {
            val cutout = root.getChildAt(1)
            if (cutout is FrameLayout && cutout.childCount == 0) {
                return root.getChildAt(0) as? ViewGroup
            }
        }
        for (i in 0 until root.childCount) {
            findLeftPillArea(root.getChildAt(i))?.let { return it }
        }
        return null
    }

    private fun findContentRootInArea(areaLeft: ViewGroup): View? {
        for (i in 0 until areaLeft.childCount) {
            val child = areaLeft.getChildAt(i)
            if (child.visibility == View.VISIBLE && countTextViews(child, 0) > 0) {
                return child
            }
        }
        return null
    }

    private fun restoreSlotsUnder(ancestor: View) {
        if (!hasActiveSlots) return
        val matching = synchronized(slots) {
            slots.entries.filter { (root, _) -> isDescendantOf(root, ancestor) }.map { it.key }
        }
        matching.forEach(::removeAndCleanupSlot)
    }

    private fun onHolderUpdated(holder: Any, cfg: ModuleConfigSnapshot) {
        val root = ReflectionCache.invokeNoArg(holder, "getView") as? View ?: return
        if (root.parent == null) {
            if (cfg.enabled && cfg.centerLeftText && pendingAttachRoots.add(root)) {
                root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        v.removeOnAttachStateChangeListener(this)
                        pendingAttachRoots.remove(v)
                        runCatching { handleHolderRoot(v, ModuleConfig.current) }
                    }

                    override fun onViewDetachedFromWindow(v: View) = Unit
                })
            }
            return
        }
        handleHolderRoot(root, cfg)
    }

    private fun handleHolderRoot(root: View, cfg: ModuleConfigSnapshot) {
        // Ownership check FIRST: never create slots or layout listeners for non-Antigravity views
        if (!cfg.enabled || !cfg.centerLeftText || !isOwnedContentView(root)) {
            if (hasActiveSlots) {
                removeAndCleanupSlot(root)
            }
            return
        }
        if (!isLeftBigIslandArea(root)) {
            if (hasActiveSlots) {
                removeAndCleanupSlot(root)
            }
            return
        }
        val area = root.parent as? ViewGroup ?: return
        bindAndApplySlot(root, area, cfg)
    }

    private fun bindAndApplySlot(root: View, area: ViewGroup, cfg: ModuleConfigSnapshot) {
        val existing = synchronized(slots) { slots[root] }
        if (existing != null && existing.areaRef.get() === area) {
            applySlot(existing, cfg)
            return
        }

        if (existing != null) {
            removeAndCleanupSlot(root)
        }

        val (wrappers, row) = resolveWrapperChainAndRow(root)
        val textHost = findTextChild(row) ?: return
        val textView = findFirstTextView(textHost)
        val rootRef = WeakReference(root)

        val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            val r = rootRef.get() ?: return@OnLayoutChangeListener
            val slot = synchronized(slots) { slots[r] } ?: return@OnLayoutChangeListener
            runCatching { applySlot(slot, ModuleConfig.current) }
        }
        val attachListener = object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) = Unit

            override fun onViewDetachedFromWindow(view: View) {
                removeAndCleanupSlot(view)
            }
        }
        val slot = TextSlot(
            rootRef = rootRef,
            areaRef = WeakReference(area),
            rowRef = WeakReference(row),
            textHostRef = WeakReference(textHost),
            textViewRef = textView?.let(::WeakReference),
            wrapperRefs = wrappers.map(::WeakReference),
            lastRowChildCount = row.childCount,
            listener = listener,
            attachListener = attachListener,
        )
        registerLayoutListeners(slot, listOf(area, root, row, textHost))
        root.addOnAttachStateChangeListener(attachListener)
        synchronized(slots) {
            slots[root] = slot
            hasActiveSlots = true
        }
        applySlot(slot, cfg)
    }

    private fun registerLayoutListeners(slot: TextSlot, targets: List<View>) {
        for (i in targets.indices) {
            val target = targets[i]
            val alreadyListening = slot.listenedViews.any { it.get() === target }
            if (!alreadyListening) {
                target.addOnLayoutChangeListener(slot.listener)
                slot.listenedViews.add(WeakReference(target))
            }
        }
    }

    private fun removeAndCleanupSlot(root: View) {
        val removed = synchronized(slots) {
            val entry = slots.remove(root)
            hasActiveSlots = slots.isNotEmpty()
            entry
        }
        if (removed != null) {
            cleanupSlot(removed)
        } else {
            restoreFill(root)
        }
    }

    private fun cleanupSlot(slot: TextSlot) {
        for (i in slot.listenedViews.indices) {
            slot.listenedViews[i].get()?.let { v ->
                runCatching { v.removeOnLayoutChangeListener(slot.listener) }
            }
        }
        slot.listenedViews.clear()
        slot.rootRef.get()?.let { root ->
            runCatching { root.removeOnAttachStateChangeListener(slot.attachListener) }
        }
        restoreWrapperChain(slot)
        slot.textHostRef.get()?.let { th ->
            if (th.translationX != 0f) th.translationX = 0f
        }
        slot.textViewRef?.get()?.let(::restoreTextView)
    }

    private fun restoreWrapperChain(slot: TextSlot) {
        for (i in slot.wrapperRefs.indices) {
            slot.wrapperRefs[i].get()?.let(::restoreFill)
        }
        slot.rootRef.get()?.let(::restoreFill)
    }

    private fun restoreTextView(tv: TextView) {
        if (tv.translationX != 0f) {
            tv.translationX = 0f
        }
        val origGravity = synchronized(originalGravities) { originalGravities.remove(tv) }
        if (origGravity != null && tv.gravity != origGravity) {
            tv.gravity = origGravity
        }
    }

    private fun applySlot(slot: TextSlot, cfg: ModuleConfigSnapshot) {
        if (slot.applying) return
        slot.applying = true
        try {
            val root = slot.rootRef.get() ?: return
            val area = slot.areaRef.get() ?: return
            val shouldCenter = cfg.enabled && cfg.centerLeftText && isOwnedContentView(root)
            if (!shouldCenter) {
                removeAndCleanupSlot(root)
                return
            }

            val cachedRow = slot.rowRef.get()
            val cachedHost = slot.textHostRef.get()
            val cachedTv = slot.textViewRef?.get()
            val cacheValid = cachedRow != null &&
                cachedHost != null &&
                cachedRow.isAttachedToWindow &&
                cachedHost.parent === cachedRow &&
                cachedRow.childCount == slot.lastRowChildCount &&
                cachedHost.visibility == View.VISIBLE

            val row: ViewGroup
            val textHost: View
            val textView: TextView?
            val wrappers: List<View>

            if (cacheValid) {
                row = cachedRow!!
                textHost = cachedHost!!
                textView = if (cachedTv != null && cachedTv.isAttachedToWindow) cachedTv else findFirstTextView(textHost)
                slot.textViewRef = textView?.let(::WeakReference)
                wrappers = slot.wrapperRefs.mapNotNull { it.get() }
            } else {
                val resolved = resolveWrapperChainAndRow(root)
                wrappers = resolved.first
                row = resolved.second
                textHost = findTextChild(row) ?: return
                textView = findFirstTextView(textHost)
                slot.wrapperRefs = wrappers.map(::WeakReference)
                slot.rowRef = WeakReference(row)
                slot.textHostRef = WeakReference(textHost)
                slot.textViewRef = textView?.let(::WeakReference)
                slot.lastRowChildCount = row.childCount
                registerLayoutListeners(slot, listOf(area, root, row, textHost))
            }

            ensureFillChain(wrappers)
            applyThreeTierOffset(slot, area, root, row, textHost, textView)
        } finally {
            slot.applying = false
        }
    }

    private fun resolveWrapperChainAndRow(root: View): Pair<List<View>, ViewGroup> {
        val wrappers = ArrayList<View>(4)
        var current = root
        var depth = 0
        while (current is ViewGroup && depth < 6) {
            wrappers.add(current)
            var visibleCount = 0
            var singleVisible: View? = null
            for (i in 0 until current.childCount) {
                val child = current.getChildAt(i)
                if (child.visibility == View.VISIBLE) {
                    visibleCount++
                    if (visibleCount == 1) singleVisible = child else break
                }
            }
            if (visibleCount == 1 && singleVisible is ViewGroup) {
                current = singleVisible
                depth++
            } else {
                return wrappers to current
            }
        }
        return wrappers to (current as? ViewGroup ?: (root as ViewGroup))
    }

    private fun ensureFillChain(wrappers: List<View>) {
        for (i in wrappers.indices) {
            val wrapper = wrappers[i]
            val params = wrapper.layoutParams ?: continue
            if (params is FrameLayout.LayoutParams) {
                val absHoriz = Gravity.getAbsoluteGravity(params.gravity, wrapper.layoutDirection) and
                    Gravity.HORIZONTAL_GRAVITY_MASK
                if (absHoriz == Gravity.CENTER_HORIZONTAL) continue
            }
            synchronized(originalWidths) { originalWidths.getOrPut(wrapper) { params.width } }
            if (params.width != ViewGroup.LayoutParams.MATCH_PARENT) {
                params.width = ViewGroup.LayoutParams.MATCH_PARENT
                wrapper.layoutParams = params
                wrapper.requestLayout()
            }
        }
    }

    private fun applyThreeTierOffset(
        slot: TextSlot,
        area: ViewGroup,
        root: View,
        row: ViewGroup,
        textHost: View,
        textView: TextView?,
    ) {
        if (row.width <= 0 || textHost.width <= 0) return

        var spanLeft = row.paddingLeft.toFloat()
        var spanRight = (row.width - row.paddingRight).toFloat()
        for (index in 0 until row.childCount) {
            val sibling = row.getChildAt(index)
            if (sibling === textHost) continue
            if (sibling.visibility != View.VISIBLE || sibling.width <= 0) continue
            if (sibling.right <= textHost.left) {
                if (sibling.right > spanLeft) spanLeft = sibling.right.toFloat()
            } else if (sibling.left >= textHost.right) {
                if (sibling.left < spanRight) spanRight = sibling.left.toFloat()
            }
        }

        val room = spanRight - spanLeft
        val hostWidth = textHost.width.toFloat()
        val tvWidth = textView?.width?.toFloat() ?: 0f

        var tier = 0
        var appliedOffset = 0f

        when {
            room > hostWidth + 2f -> {
                tier = 1
                val target = spanLeft + (room - hostWidth) / 2f
                appliedOffset = target - textHost.left
                if (textHost.translationX != appliedOffset) {
                    textHost.translationX = appliedOffset
                }
                if (textView != null && textView !== textHost) {
                    restoreTextView(textView)
                }
            }
            textView != null && textView !== textHost && tvWidth > 0f && room > tvWidth + 2f -> {
                tier = 2
                if (textHost.translationX != 0f) {
                    textHost.translationX = 0f
                }
                val tvLeftInRow = computeUntranslatedLeftInAncestor(textView, row)
                val target = spanLeft + (room - tvWidth) / 2f
                appliedOffset = target - tvLeftInRow
                val origGravity = synchronized(originalGravities) { originalGravities.remove(textView) }
                if (origGravity != null && textView.gravity != origGravity) {
                    textView.gravity = origGravity
                }
                if (textView.translationX != appliedOffset) {
                    textView.translationX = appliedOffset
                }
            }
            textView != null && textView.width > 0 -> {
                val drawnW = (
                    textView.layout?.getLineWidth(0)
                        ?: textView.paint.measureText(textView.text?.toString().orEmpty())
                    ).coerceAtMost(room)
                if (room > drawnW + 2f) {
                    tier = 3
                    if (textHost.translationX != 0f) {
                        textHost.translationX = 0f
                    }
                    if (textView.translationX != 0f) {
                        textView.translationX = 0f
                    }
                    val targetGravity = (textView.gravity and Gravity.VERTICAL_GRAVITY_MASK) or
                        Gravity.CENTER_HORIZONTAL
                    synchronized(originalGravities) {
                        originalGravities.getOrPut(textView) { textView.gravity }
                    }
                    if (textView.gravity != targetGravity) {
                        textView.gravity = targetGravity
                    }
                } else {
                    if (textHost.translationX != 0f) textHost.translationX = 0f
                    restoreTextView(textView)
                }
            }
            else -> {
                if (textHost.translationX != 0f) textHost.translationX = 0f
            }
        }

        val cutoutGap = (area.parent as? ViewGroup)?.takeIf { it.childCount == 3 }?.getChildAt(1)?.width ?: -1
        val sig = "areaW=${area.width}|gap=$cutoutGap|rootW=${root.width}|rowW=${row.width}|" +
            "span=${spanLeft.toInt()}..${spanRight.toInt()}|host=${textHost.javaClass.simpleName}" +
            "(L=${textHost.left},W=${textHost.width})|tvW=${tvWidth.toInt()}|tier=$tier|off=${appliedOffset.toInt()}"
        if (sig != slot.lastDebugSig) {
            slot.lastDebugSig = sig
            val msg = "对齐: areaW=${area.width} cutoutGap=$cutoutGap root=${root.javaClass.simpleName}(${root.width}) " +
                "row=${row.javaClass.simpleName}(${row.width}) span=${spanLeft.toInt()}..${spanRight.toInt()} " +
                "host=${textHost.javaClass.simpleName}(L=${textHost.left},W=${textHost.width}) " +
                "tvW=${tvWidth.toInt()} tier=$tier offset=${appliedOffset.toInt()}"
            Log.i(Constants.LOG_TAG, "ALIGN-02 $msg")
            StatusBridge.report(
                stage = Constants.STAGE_HOOK_OK,
                code = "ALIGN-02",
                message = msg,
                contextOverride = area.context,
            )
        }
    }

    private fun computeUntranslatedLeftInAncestor(view: View, ancestor: View): Float {
        var left = 0f
        var current: View? = view
        while (current != null && current !== ancestor) {
            left += current.left.toFloat()
            val parent = current.parent as? View ?: break
            left -= parent.scrollX.toFloat()
            current = parent
        }
        return left
    }

    private fun restoreFill(view: View) {
        val original = synchronized(originalWidths) { originalWidths.remove(view) } ?: return
        val params = view.layoutParams ?: return
        if (params.width != original) {
            params.width = original
            view.layoutParams = params
        }
    }

    private fun findTextChild(row: ViewGroup): View? {
        var bestTextOnly: View? = null
        var bestTextOnlyCount = 0
        var bestAny: View? = null
        var bestAnyCount = 0
        for (index in 0 until row.childCount) {
            val child = row.getChildAt(index)
            if (child.visibility != View.VISIBLE) continue
            val textCount = countTextViews(child, 0)
            if (textCount <= 0) continue
            if (textCount > bestAnyCount) {
                bestAnyCount = textCount
                bestAny = child
            }
            val imageCount = countImageViews(child, 0)
            if (imageCount == 0 && textCount > bestTextOnlyCount) {
                bestTextOnlyCount = textCount
                bestTextOnly = child
            }
        }
        return bestTextOnly ?: bestAny
    }

    private fun findFirstTextView(view: View, depth: Int = 0): TextView? {
        if (depth > 6 || view.visibility != View.VISIBLE) return null
        if (view is TextView && !view.text.isNullOrBlank()) return view
        if (view !is ViewGroup) return null
        for (i in 0 until view.childCount) {
            findFirstTextView(view.getChildAt(i), depth + 1)?.let { return it }
        }
        return null
    }

    private fun countTextViews(view: View, depth: Int): Int {
        if (depth > 5) return 0
        if (view is TextView) return 1
        if (view !is ViewGroup) return 0
        var count = 0
        for (index in 0 until view.childCount) {
            count += countTextViews(view.getChildAt(index), depth + 1)
        }
        return count
    }

    private fun countImageViews(view: View, depth: Int): Int {
        if (depth > 5) return 0
        if (view is ImageView) return 1
        if (view !is ViewGroup) return 0
        var count = 0
        for (index in 0 until view.childCount) {
            count += countImageViews(view.getChildAt(index), depth + 1)
        }
        return count
    }

    private fun isLeftBigIslandArea(root: View): Boolean {
        val parent = root.parent as? ViewGroup ?: return false
        val container = parent.parent as? LinearLayout ?: return false
        if (container.childCount != 3) return false
        val cutout = container.getChildAt(1)
        if (cutout !is FrameLayout || cutout.childCount != 0) return false
        return container.indexOfChild(parent) == 0
    }

    private fun isDescendantOf(view: View, ancestor: View): Boolean {
        var current: Any? = view
        while (current is View) {
            if (current === ancestor) return true
            current = current.parent
        }
        return false
    }

    private fun extractExtrasFromOwner(owner: Any): Bundle? {
        for (name in listOf("getCurrentIslandData", "getIslandData", "getData")) {
            val data = ReflectionCache.invokeNoArg(owner, name) ?: continue
            extractExtrasFromData(data)?.let { return it }
        }
        return null
    }

    internal fun extractExtrasFromData(data: Any): Bundle? {
        ReflectionCache.invokeNoArg(data, "getExtras")?.let { if (it is Bundle) return it }
        ReflectionCache.readField(data, "extras")?.let { if (it is Bundle) return it }
        ReflectionCache.readField(data, "mExtras")?.let { if (it is Bundle) return it }
        return null
    }

    @Suppress("DEPRECATION")
    internal fun extractSbn(extras: Bundle?): StatusBarNotification? {
        if (extras == null) return null
        return runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                extras.getParcelable("miui.sbn", StatusBarNotification::class.java)
            } else {
                extras.getParcelable("miui.sbn") as? StatusBarNotification
            }
        }.getOrNull()
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post { runCatching(block) }
        }
    }
}
