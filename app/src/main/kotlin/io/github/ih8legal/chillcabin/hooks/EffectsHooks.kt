package io.github.ih8legal.chillcabin.hooks

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CompoundButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import io.github.ih8legal.chillcabin.BuildConfig
import io.github.ih8legal.chillcabin.Log
import io.github.ih8legal.chillcabin.resolve.MethodRef
import io.github.ih8legal.chillcabin.resolve.ResolvedTargets
import io.github.ih8legal.chillcabin.ui.ChimneyIcon
import io.github.ih8legal.chillcabin.ui.SmokeRowBinder
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.HookHandle
import io.github.libxposed.api.XposedModule
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Proxy

/**
 * Adds a "Chimney Smoke" switch and a "Smoke intensity" slider to the app's Effects screen, right
 * after the Contrails row (anchors.md 6).
 *
 * Native look: the new views are not built by hand. The Effects fragment's own layout and the
 * scenes layout are inflated again into throwaway trees (with the host's themed context), and the
 * ready-styled Contrails row, the slider header row and the slider are lifted out of them. So the
 * row background, padding, label appearance, icon size and tint, the switch style and the slider
 * style all come from the app's own XML. Only ids, label, icon, listeners and the slider range
 * are changed.
 *
 * Material classes are NEVER referenced at compile time: the module's class loader does not see the
 * host's classes. The switch is used as a plain `CompoundButton`; the slider is driven by
 * reflection on its own class (the host's), including a `java.lang.reflect.Proxy` for its listener.
 *
 * Timing: an after-hook on the fragment's view-created method (or create-view if that one did not
 * resolve), so the app has already bound its own rows. The fragment's root is the argument (or the
 * result for create-view).
 *
 * Late install: after a module update the DexKit cache key changes, so the targets are resolved
 * again on a background thread and the hooks can arrive after the Effects screen was already
 * created (the row then only showed after reopening the app). So once the hooks are in, the window
 * roots that are already showing are scanned on the main thread ([injectIntoShowing]) and any
 * Effects screen among them gets the row now. The same duplicate guard applies.
 */
object EffectsHooks {
    private const val TAG_ROW = "chillcabin_smoke_row"
    private const val TAG_HEADER = "chillcabin_smoke_header"
    private const val TAG_SLIDER = "chillcabin_smoke_slider"
    private const val TAG_STYLE = "chillcabin_smoke_style" // TEMPORARY style picker
    private const val LABEL = "Chimney Smoke"
    private const val SLIDER_LABEL = "Smoke intensity"

    /** Weak refs to the views themselves (the view tree holds them); this list is held strongly. */
    private class Injected(sw: CompoundButton, slider: View?) {
        val sw = WeakReference(sw)
        val slider = WeakReference(slider)
    }

    private val injected = ArrayList<Injected>()

    fun install(module: XposedModule, cl: ClassLoader, t: ResolvedTargets, app: Application): List<HookHandle> {
        if (!t.effectsReady) {
            Log.w("effects row off: unresolved ${t.missingRequired().filter { it == "effectsCreateView" }}")
            return emptyList()
        }
        fun load(name: String, r: MethodRef?): Method? =
            try {
                r?.resolve(cl)
            } catch (e: Throwable) {
                Log.w("effects target $name not loadable: ${e.javaClass.simpleName}: ${e.message}")
                null
            }
        val viewCreated = load("effectsViewCreated", t.effectsViewCreated)
        val createView = if (viewCreated == null) load("effectsCreateView", t.effectsCreateView) else null
        val tint = load("switchTint", t.switchTint)
        val target = viewCreated ?: createView
        if (target == null) {
            Log.w("effects row off: no hookable Effects method")
            return emptyList()
        }
        val fromArg = viewCreated != null
        val handles = ArrayList<HookHandle>()
        try {
            handles += module.hook(target).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                val result = chain.proceed()
                try {
                    val root = (if (fromArg) chain.getArg(0) else result) as? View
                    if (root != null) inject(root, app)
                } catch (e: Throwable) {
                    Log.w("effects row injection failed", e)
                }
                result
            }
            if (tint != null) {
                handles += module.hook(tint).setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE).intercept { chain ->
                    val result = chain.proceed()
                    try {
                        retint(chain.getArg(0) as? Array<*>, app)
                    } catch (e: Throwable) {
                        Log.w("effects row re-tint failed", e)
                    }
                    result
                }
            }
        } catch (e: Throwable) {
            Log.w("effects hooks failed to install; removing the ones that went in", e)
            handles.forEach { runCatching { it.unhook() } }
            return emptyList()
        }
        Log.i("effects hooks installed (${handles.size}, on ${if (fromArg) "view-created" else "create-view"})")
        try {
            Handler(Looper.getMainLooper()).post {
                try {
                    injectIntoShowing(app)
                } catch (e: Throwable) {
                    Log.w("late effects row injection failed", e)
                }
            }
        } catch (e: Throwable) {
            Log.w("late effects row injection not scheduled", e)
        }
        return handles
    }

    /**
     * Main thread. Injects into every window root that already shows the Effects screen (the hooks
     * went in after its view-created ran). Roots come from WindowManagerGlobal (hidden API, read by
     * reflection; any failure just means no late injection: the row then appears the next time the
     * screen is created).
     */
    private fun injectIntoShowing(app: Application) {
        val roots = showingRoots()
        val res = app.resources
        val contrailsId = id(res, "toggle_contrails", "id")
        val titleId = id(res, "toggle_contrails_title", "string")
        val title = if (titleId != 0) runCatching { res.getString(titleId) }.getOrNull() else null
        var hits = 0
        for (root in roots) {
            if (!root.isAttachedToWindow) continue
            if (findContrailsRow(root, contrailsId, title) == null) continue
            hits++
            try {
                inject(root, app)
            } catch (e: Throwable) {
                Log.w("late effects row injection failed for a window", e)
            }
        }
        Log.i("late effects scan: ${roots.size} window roots, $hits with an Effects screen")
    }

    @android.annotation.SuppressLint("PrivateApi", "DiscouragedPrivateApi")
    private fun showingRoots(): List<View> {
        val wmg = Class.forName("android.view.WindowManagerGlobal")
        val inst = wmg.getMethod("getInstance").invoke(null)
        try {
            val f = wmg.getDeclaredField("mViews").apply { isAccessible = true }
            val lock = runCatching { wmg.getDeclaredField("mLock").apply { isAccessible = true }.get(inst) }.getOrNull()
            val list = if (lock != null) synchronized(lock) { ArrayList(f.get(inst) as List<*>) } else ArrayList(f.get(inst) as List<*>)
            return list.filterIsInstance<View>()
        } catch (e: Throwable) {
            Log.d("window roots via mViews unavailable (${e.javaClass.simpleName}); trying getViewRootNames")
        }
        @Suppress("UNCHECKED_CAST")
        val names = wmg.getMethod("getViewRootNames").invoke(inst) as Array<String>
        val get = wmg.getMethod("getRootView", String::class.java)
        return names.mapNotNull { get.invoke(inst, it) as? View }
    }

    private fun id(res: android.content.res.Resources, name: String, type: String) =
        res.getIdentifier(name, type, BuildConfig.TARGET_PACKAGE)

    private fun inject(root: View, app: Application) {
        val res = root.context.resources
        val contrailsId = id(res, "toggle_contrails", "id")
        val switchId = id(res, "contrail_switch", "id")
        val titleId = id(res, "toggle_contrails_title", "string")
        val effectsLayout = id(res, "effects_layout", "layout")
        val scenesLayout = id(res, "scenes_layout", "layout")
        val sliderId = id(res, "advanced_settings_tree_amount_slider", "id")
        if (effectsLayout == 0 || scenesLayout == 0 || sliderId == 0) {
            Log.w("effects row skipped: layout or slider resources not found ($effectsLayout/$scenesLayout/$sliderId)")
            return
        }

        val real = findContrailsRow(root, contrailsId, if (titleId != 0) res.getString(titleId) else null)
        val parent = real?.parent as? ViewGroup
        if (real == null || parent == null) {
            Log.w("effects row skipped: Contrails row not found in the Effects screen")
            return
        }
        for (i in 0 until parent.childCount) {
            if (parent.getChildAt(i).tag == TAG_ROW) { // already injected (same view tree)
                addStyleRowToExisting(parent, app) // an earlier build's rows may lack the style row
                return
            }
        }

        // The row's own (themed) context: the root may be a window's decor view (late injection).
        val ctx = real.context
        val inflater = LayoutInflater.from(ctx)
        // Throwaway trees: take ready-styled views out of them. Ids are replaced below.
        val effects = inflater.inflate(effectsLayout, null, false)
        val row = findContrailsRow(effects, contrailsId, null)
            ?: throw IllegalStateException("Contrails row missing in a fresh effects layout")
        val sw = (if (switchId != 0) row.findViewById<View>(switchId) else null) as? CompoundButton
            ?: firstOfType(row) { it is CompoundButton } as? CompoundButton
            ?: throw IllegalStateException("switch missing in the Contrails row")
        val scenes = inflater.inflate(scenesLayout, null, false)
        val slider = scenes.findViewById<View>(sliderId)
            ?: throw IllegalStateException("slider missing in a fresh scenes layout")
        val sliderParent = slider.parent as? ViewGroup
            ?: throw IllegalStateException("slider has no parent")
        val header = sliderParent.getChildAt(sliderParent.indexOfChild(slider) - 1)
            ?: throw IllegalStateException("slider header row missing")

        val density = res.displayMetrics.density
        val iconPx = ((real.let { firstOfType(it) { v -> v is ImageView } } as? ImageView)?.drawable?.intrinsicWidth
            ?.takeIf { it > 0 }) ?: (24 * density).toInt()

        // Detach from the throwaway parents, then dress up.
        (row.parent as? ViewGroup)?.removeView(row)
        sliderParent.removeView(header)
        sliderParent.removeView(slider)

        row.id = View.generateViewId()
        row.tag = TAG_ROW
        row.isSaveEnabled = false
        sw.id = View.generateViewId()
        sw.isSaveEnabled = false
        (firstOfType(row) { it is TextView } as? TextView)?.text = LABEL
        (firstOfType(row) { it is ImageView } as? ImageView)?.setImageDrawable(ChimneyIcon(iconPx))
        (real.layoutParams as? LinearLayout.LayoutParams)?.let { row.layoutParams = LinearLayout.LayoutParams(it) }

        header.id = View.generateViewId()
        header.tag = TAG_HEADER
        header.isSaveEnabled = false
        (firstOfType(header) { it is TextView } as? TextView)?.text = SLIDER_LABEL
        (firstOfType(header) { it is ImageView } as? ImageView)?.setImageDrawable(ChimneyIcon(iconPx))
        header.layoutParams = (header.layoutParams as? LinearLayout.LayoutParams)
            ?.let { LinearLayout.LayoutParams(it) }
            ?: LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

        slider.id = View.generateViewId()
        slider.tag = TAG_SLIDER
        slider.isSaveEnabled = false
        slider.layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        ).also {
            it.marginStart = (35 * density).toInt() // as in scenes_layout
            it.marginEnd = (14 * density).toInt()
        }

        val binder = SmokeRowBinder(prefsOf(app))
        val checked = binder.initialChecked()
        val intensity = binder.initialIntensity()
        val sliderOk = try {
            configureSlider(slider, intensity) { binder.onIntensity(it) }
            true
        } catch (e: Throwable) {
            Log.w("slider setup failed; adding the switch row without the slider", e)
            false
        }
        sw.isChecked = checked
        // TEMPORARY style picker: a tappable label under the slider, same text style as its header.
        val styleRow = if (sliderOk) {
            try {
                buildStyleRow(inflater, scenesLayout, sliderId, iconPx, binder)
            } catch (e: Throwable) {
                Log.w("smoke style row not built", e); null
            }
        } else null
        val showSlider = { on: Boolean ->
            if (sliderOk) {
            val vis = if (binder.sliderVisible(on)) View.VISIBLE else View.GONE
            header.visibility = vis
            slider.visibility = vis
            styleRow?.visibility = vis
            }
        }
        showSlider(checked)
        sw.setOnCheckedChangeListener { _, c ->
            binder.onChecked(c)
            showSlider(c)
        }
        row.setOnClickListener { sw.toggle() }

        val at = parent.indexOfChild(real) + 1
        parent.addView(row, at)
        if (sliderOk) {
            parent.addView(header, at + 1)
            parent.addView(slider, at + 2)
            styleRow?.let { parent.addView(it, at + 3) }
        }

        synchronized(injected) {
            injected.removeAll { it.sw.get() == null }
            injected += Injected(sw, if (sliderOk) slider else null)
        }
        // The app may already have tinted its switches; follow the Contrails switch now, and again
        // whenever the app's own re-tint method runs.
        (if (switchId != 0) real.findViewById<View>(switchId) else null)?.let { applyTint(it, sw, slider) }
        Log.i("effects row injected after Contrails (on=$checked intensity=$intensity style=${binder.initialStyle()} styleRow=${styleRow != null})")
    }

    /**
     * TEMPORARY style picker. A fresh copy of the scenes layout's slider header (icon + title, the
     * app's own ListItem style), relabelled "Smoke style: B — billowy"; a tap cycles A -> B -> C -> A
     * and writes the pref (read live by the renderer). Throws if the layout is not as expected.
     */
    private fun buildStyleRow(inflater: LayoutInflater, scenesLayout: Int, sliderId: Int, iconPx: Int, binder: SmokeRowBinder): View {
        val scenes = inflater.inflate(scenesLayout, null, false)
        val slider = scenes.findViewById<View>(sliderId) ?: throw IllegalStateException("slider missing in a fresh scenes layout")
        val sp = slider.parent as? ViewGroup ?: throw IllegalStateException("slider has no parent")
        val row = sp.getChildAt(sp.indexOfChild(slider) - 1) ?: throw IllegalStateException("slider header row missing")
        val label = firstOfType(row) { it is TextView } as? TextView ?: throw IllegalStateException("no label in the header row")
        sp.removeView(row)
        row.id = View.generateViewId()
        row.tag = TAG_STYLE
        row.isSaveEnabled = false
        (firstOfType(row) { it is ImageView } as? ImageView)?.setImageDrawable(ChimneyIcon(iconPx))
        row.layoutParams = (row.layoutParams as? LinearLayout.LayoutParams)
            ?.let { LinearLayout.LayoutParams(it) }
            ?: LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        label.text = SmokeRowBinder.styleLabel(binder.initialStyle())
        row.isClickable = true
        row.setOnClickListener {
            val st = binder.cycleStyle()
            label.text = SmokeRowBinder.styleLabel(st)
            Log.i("smoke style picked: ${SmokeRowBinder.styleName(st)}")
        }
        return row
    }

    /**
     * TEMPORARY style picker. The Effects screen already has rows from an earlier module build (hot
     * reload) without the style row: add it after that build's slider and take over the switch so
     * the new row follows it. Main thread.
     */
    private fun addStyleRowToExisting(parent: ViewGroup, app: Application) {
        if (parent.findViewWithTag<View>(TAG_STYLE) != null) return
        val row = parent.findViewWithTag<View>(TAG_ROW) ?: return
        val slider = parent.findViewWithTag<View>(TAG_SLIDER) ?: return
        val header = parent.findViewWithTag<View>(TAG_HEADER)
        val sw = firstOfType(row) { it is CompoundButton } as? CompoundButton ?: return
        val res = row.context.resources
        val scenesLayout = id(res, "scenes_layout", "layout")
        val sliderId = id(res, "advanced_settings_tree_amount_slider", "id")
        if (scenesLayout == 0 || sliderId == 0) return
        val iconPx = ((firstOfType(row) { it is ImageView } as? ImageView)?.drawable?.intrinsicWidth?.takeIf { it > 0 })
            ?: (24 * res.displayMetrics.density).toInt()
        val binder = SmokeRowBinder(prefsOf(app))
        val style = try {
            buildStyleRow(LayoutInflater.from(row.context), scenesLayout, sliderId, iconPx, binder)
        } catch (e: Throwable) {
            Log.w("smoke style row not built (existing rows)", e); return
        }
        style.visibility = if (binder.sliderVisible(sw.isChecked)) View.VISIBLE else View.GONE
        parent.addView(style, parent.indexOfChild(slider) + 1)
        sw.setOnCheckedChangeListener { _, c ->
            binder.onChecked(c)
            val vis = if (binder.sliderVisible(c)) View.VISIBLE else View.GONE
            header?.visibility = vis
            slider.visibility = vis
            style.visibility = vis
        }
        Log.i("smoke style row added to rows from an earlier module build")
    }

    private fun prefsOf(app: Application): SharedPreferences =
        app.getSharedPreferences(app.packageName + "_preferences", Context.MODE_PRIVATE)

    private fun findContrailsRow(root: View, rowId: Int, title: String?): View? {
        if (rowId != 0) root.findViewById<View>(rowId)?.let { return it }
        if (title == null) return null
        val label = firstOfType(root) { it is TextView && it.text?.toString() == title } ?: return null
        var v: View? = label
        while (v != null && v.parent is ViewGroup) {
            // The row is the horizontal LinearLayout that holds the label and the switch.
            if (v is LinearLayout && v.orientation == LinearLayout.HORIZONTAL &&
                firstOfType(v) { it is CompoundButton } != null
            ) {
                return v
            }
            v = v.parent as? View
        }
        return null
    }

    private fun firstOfType(v: View, test: (View) -> Boolean): View? {
        if (test(v)) return v
        if (v is ViewGroup) {
            for (i in 0 until v.childCount) firstOfType(v.getChildAt(i), test)?.let { return it }
        }
        return null
    }

    /** The slider is the host's Material Slider, so it is configured by reflection on its own class. */
    private fun configureSlider(slider: View, value: Int, onChange: (Int) -> Unit) {
        val c = slider.javaClass
        // Order matters: widen the range before setting the value.
        c.getMethod("setValueFrom", Float::class.javaPrimitiveType).invoke(slider, 0f)
        c.getMethod("setValueTo", Float::class.javaPrimitiveType).invoke(slider, 100f)
        c.getMethod("setStepSize", Float::class.javaPrimitiveType).invoke(slider, 1f)
        c.getMethod("setValue", Float::class.javaPrimitiveType).invoke(slider, value.toFloat())
        // R8 renames the adder and its interface and strips the Slider argument: find them by shape.
        val found = ListenerFinder.find(c) ?: throw NoSuchMethodException("slider change-listener adder not found")
        Log.i("slider listener adder: ${found.adder.declaringClass.name}.${found.adder.name}(${found.iface.name})")
        val iface = found.iface
        val listener = Proxy.newProxyInstance(iface.classLoader, arrayOf(iface)) { proxy, m, args ->
            if (m.declaringClass == iface) {
                (args?.firstOrNull { it is Float } as? Float)?.let { onChange(it.toInt()) }
                null
            } else {
                when (m.name) {
                    "hashCode" -> System.identityHashCode(proxy)
                    "equals" -> proxy === args?.getOrNull(0)
                    "toString" -> "ChillCabin slider listener"
                    else -> null
                }
            }
        }
        found.adder.invoke(slider, listener)
    }

    private fun retint(array: Array<*>?, app: Application) {
        if (array == null) return
        val res = app.resources
        val switchId = id(res, "contrail_switch", "id")
        if (switchId == 0) return
        val src = array.firstOrNull { (it as? View)?.id == switchId } as? View ?: return
        synchronized(injected) {
            adopt(src.rootView)
            for (i in injected) i.sw.get()?.let { applyTint(src, it, i.slider.get()) }
        }
    }

    /**
     * After a hot reload [injected] starts empty while an open Effects screen still shows rows the
     * old code added: take them over by their tags so a re-tint reaches them. Caller holds the lock.
     */
    private fun adopt(root: View?) {
        if (root == null) return
        val row = root.findViewWithTag<View>(TAG_ROW) ?: return
        val sw = firstOfType(row) { it is CompoundButton } as? CompoundButton ?: return
        injected.removeAll { it.sw.get() == null }
        if (injected.any { it.sw.get() === sw }) return
        injected += Injected(sw, root.findViewWithTag<View>(TAG_SLIDER))
        Log.i("effects row from an earlier module build adopted for re-tint")
    }

    /** Copies the Contrails switch's colours to ours, and derives the slider colours from its accent. */
    private fun applyTint(from: View, to: CompoundButton, slider: View?) {
        for (name in listOf("TrackTintList", "ThumbTintList", "TrackDecorationTintList")) {
            try {
                val tint = from.javaClass.getMethod("get$name").invoke(from) as? ColorStateList ?: continue
                to.javaClass.getMethod("set$name", ColorStateList::class.java).invoke(to, tint)
            } catch (_: Throwable) {
                // Not every Material version has every tint; the style's own colours stay.
            }
        }
        try {
            val track = from.javaClass.getMethod("getTrackTintList").invoke(from) as? ColorStateList ?: return
            val accent = track.getColorForState(
                intArrayOf(android.R.attr.state_enabled, android.R.attr.state_checked),
                track.defaultColor,
            )
            val inactive = (accent and 0x00FFFFFF) or (0x40 shl 24)
            if (slider == null) return
            val sc = slider.javaClass
            sc.getMethod("setTrackActiveTintList", ColorStateList::class.java).invoke(slider, ColorStateList.valueOf(accent))
            sc.getMethod("setThumbTintList", ColorStateList::class.java).invoke(slider, ColorStateList.valueOf(accent))
            sc.getMethod("setTrackInactiveTintList", ColorStateList::class.java).invoke(slider, ColorStateList.valueOf(inactive))
        } catch (e: Throwable) {
            Log.d("slider tint not applied: ${e.javaClass.simpleName}")
        }
    }
}
