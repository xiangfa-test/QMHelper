package me.kofua.qmhelper.hook

import android.os.Build
import android.view.View
import android.view.ViewGroup
import android.widget.RelativeLayout
import android.widget.TextView
import me.kofua.qmhelper.from
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.setting.NativeSettingsPage
import me.kofua.qmhelper.utils.*

/** Owns RecyclerView row styling and the short-lived more-page recycling pool. */
internal class SettingsRowsHook(
    private val classLoader: ClassLoader,
    private val info: me.kofua.qmhelper.data.HookInfo,
) {
    private val settingType by lazy {
        info.setting.type.name.takeIf { it.isNotEmpty() }?.let { field ->
            info.setting.clazz.from(classLoader)?.findFieldOrNull(field)?.apply { isAccessible = true }
        }
    }

    private val settingViewTextFields by lazy {
        info.settingView.clazz.from(classLoader)
            ?.declaredFields.orEmpty().filter { it.type == TextView::class.java }
            .onEach { it.isAccessible = true }
    }

    fun install(host: HostApi): Int = hookSettingView(host)
    fun prepareMoreList(host: HostApi) = tuneMoreList(host)

    // Resolve against the host RecyclerView, not the module's class loader.
    private val recycler by lazy(LazyThreadSafetyMode.NONE) {
        Class.forName("androidx.recyclerview.widget.RecyclerView", false, classLoader)
    }

    private class PoolMethods(private val recycler: Class<*>) {
        private val pool by lazy { recycler.getMethod("getRecycledViewPool") }
        private val limit by lazy { pool.returnType.getMethod("setMaxRecycledViews", Integer.TYPE, Integer.TYPE) }
        private val take by lazy { pool.returnType.getMethod("getRecycledView", Integer.TYPE) }
        private val put by lazy { pool.returnType.getMethod("putRecycledView", take.returnType) }

        fun prepare(list: ViewGroup, kind: Int, capacity: Int): Any? {
            val target = invokeReflectively(list, pool, emptyArray()) ?: return null
            invokeReflectively(target, limit, arrayOf(kind, capacity))
            return target
        }

        fun move(from: Any, to: Any, kind: Int, capacity: Int): Int {
            if (from === to) return 0
            val input = arrayOf(kind)
            val output = arrayOfNulls<Any>(1)
            var moved = 0
            while (moved < capacity) {
                output[0] = invokeReflectively(from, take, input) ?: break
                invokeReflectively(to, put, output)
                moved++
            }
            return moved
        }
    }

    // 同一窗口短时复用已退出页面的设置行。仅缓存一个回收池，窗口销毁或超时即释放。
    private inner class MoreRows(list: ViewGroup, val adapter: Class<*>, val kind: Int, val capacity: Int,
                           val from: Any) : View.OnAttachStateChangeListener, Runnable {
        private val window = list.rootView
        private val id = list.id
        private val owner = list.context
        private val type = list.javaClass
        fun remember() {
            moreRows?.get()?.run()
            moreRows = java.lang.ref.WeakReference(this)
            window.addOnAttachStateChangeListener(this)
            handler.postDelayed(this, 60_000)
        }
        override fun onViewAttachedToWindow(v: View) = Unit
        override fun onViewDetachedFromWindow(v: View) = run()
        override fun run() {
            if (moreRows?.get() === this) moreRows = null
            window.removeOnAttachStateChangeListener(this)
            handler.removeCallbacks(this)
        }

        val previous = java.lang.ref.WeakReference(list)
        val config = android.content.res.Configuration(list.resources.configuration)

        fun reuse(page: ViewGroup): Int {
            val old = previous.get()
            if (old?.isAttachedToWindow == true || id == View.NO_ID || !window.isAttachedToWindow) return 0
            val list = page.findViewById<ViewGroup>(id) ?: return 0
            if (list === old || list.javaClass != type || list.context !== owner ||
                config != list.resources.configuration || list.callMethod("getAdapter")?.javaClass != adapter) return 0
            val to = poolMethods.prepare(list, kind, capacity) ?: return 0
            return poolMethods.move(from, to, kind, capacity)
        }
    }

    private var moreRows: java.lang.ref.WeakReference<MoreRows>? = null
    private val poolMethods by lazy(LazyThreadSafetyMode.NONE) { PoolMethods(recycler) }
    private fun tuneMoreList(host: HostApi) {
        val type = info.settingView.clazz.from(classLoader) ?: return
        val created = info.hostClasses["moreFeaturesFragment"]?.from(classLoader)
            ?.declaredMethods?.firstOrNull { it.name == "onViewCreated" && it.parameterTypes.firstOrNull() == View::class.java }
            ?: return
        host.hookAfter(created) { call ->
            val page = call.args.firstOrNull() as? ViewGroup ?: return@hookAfter
            val previous = moreRows?.get()
            if (previous != null) {
                previous.run()
                val reused = runCatching { previous.reuse(page) }
                if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.event("moreReuse",
                    reused.getOrNull()?.toString() ?: reused.exceptionOrNull()?.javaClass?.simpleName.orEmpty())
            }
            page.viewTreeObserver.addOnPreDrawListener(object : android.view.ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    page.viewTreeObserver.removeOnPreDrawListener(this)
                    val result = runCatching { prepareSettingRows(page, type) }
                    if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.event("morePool",
                        result.getOrNull()?.toString() ?: result.exceptionOrNull()?.javaClass?.simpleName ?: "noList")
                    return true
                }
            })
        }
    }

    private fun prepareSettingRows(group: ViewGroup, rowClass: Class<*>): Int? {
        if (group.childCount == 0) return null
        if (recycler.isInstance(group)) {
            var first: View? = null
            var capacity = 0
            for (i in 0 until group.childCount) {
                val child = group.getChildAt(i)
                if (!rowClass.isInstance(child)) continue
                if (first == null) first = child
                if (++capacity == 32) break
            }
            if (capacity > 5) {
                val holder = group.callMethod("getChildViewHolder", first) ?: return null
                val kind = holder.callMethod("getItemViewType") as? Int ?: return null
                val pool = poolMethods.prepare(group, kind, capacity) ?: return null
                val adapter = group.callMethod("getAdapter") ?: return capacity
                val manager = group.callMethod("getLayoutManager") ?: return capacity
                manager.callMethod("setRecycleChildrenOnDetach", true)
                MoreRows(group, adapter.javaClass, kind, capacity, pool).remember()
                return capacity
            }
        }
        for (index in 0 until group.childCount) {
            val child = group.getChildAt(index) as? ViewGroup ?: continue
            prepareSettingRows(child, rowClass)?.let { return it }
        }
        return null
    }

    private fun hookSettingView(host: HostApi): Int {
        var count = 0
        val owner = info.settingView.clazz.from(classLoader)
        val setSetting = host.methodOf(owner, info.settingView.setSetting)
        val restore = host.hookBefore(setSetting) { param ->
            (param.thisObject as? ViewGroup)?.let(NativeSettingsPage::restoreRowAppearance)
        }
        val render = host.hookAfter(setSetting) { param ->
            val row = param.thisObject as? ViewGroup ?: return@hookAfter
            decorateSettingRow(row, param.args.firstOrNull())
            NativeSettingsPage.renderAvailability(row, param.args.firstOrNull())
        }
        NativeSettingsPage.rendersDisabledRows = restore && render
        if (restore) count++
        if (render) count++

        if (info.settingView.setLastClickTime.name.isNotEmpty()) {
            val setLastClickTime = host.methodOf(owner, info.settingView.setLastClickTime)
            if (host.hookBefore(setLastClickTime) { param -> param.args[1] = 0L }) count++
        }
        return count
    }

    private fun decorateSettingRow(viewGroup: ViewGroup, model: Any?) {
        // type belongs to Setting, not the recycled SettingView. Never probe the view for it.
        // The same SettingView is also used by QQ Music's own settings page. Restrict
        // layout changes to objects created by NativeSettingsPage so host rows retain
        // their original section spacing and card geometry.
        if (!NativeSettingsPage.isManagedSetting(model)) return
        val type = model?.let { runCatchingOrNull { settingType?.getInt(it) } }
        if (isSettingSpacer(type)) {
            if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.result("settingStyle", "SPACER")
            return
        }
        settingViewTextFields.forEach { field ->
            val text = runCatchingOrNull { field.get(viewGroup) as? TextView } ?: return@forEach
            if (Build.VERSION.SDK_INT < 29 || text.isSingleLine || text.maxLines != Int.MAX_VALUE ||
                text.isHorizontallyScrollable || text.transformationMethod != null
            ) {
                text.isSingleLine = false
            }
        }
        if (type == null) return
        runCatchingOrNull {
            val params = viewGroup.layoutParams as? RelativeLayout.LayoutParams
            if (params != null && params.height != RelativeLayout.LayoutParams.WRAP_CONTENT) {
                params.height = RelativeLayout.LayoutParams.WRAP_CONTENT
                viewGroup.layoutParams = params
            }
            val padding = 6.dp
            if (viewGroup.minimumHeight == 50.dp && (viewGroup.paddingLeft != 0 ||
                    viewGroup.paddingTop != padding || viewGroup.paddingRight != 0 ||
                    viewGroup.paddingBottom != padding)
            ) {
                viewGroup.setPadding(0, padding, 0, padding)
            }
        }
    }

}
