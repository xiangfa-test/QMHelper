package me.kofua.qmhelper.setting

import android.app.Activity
import android.content.Context
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import java.lang.ref.WeakReference
import android.widget.ImageView
import me.kofua.qmhelper.classLoader
import me.kofua.qmhelper.from
import me.kofua.qmhelper.hook.QmLocators
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.qmPackage
import me.kofua.qmhelper.utils.*
import java.lang.reflect.Constructor
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Proxy
import java.util.WeakHashMap
import java.util.concurrent.CopyOnWriteArrayList

// 两参数重载可能把页名传给新 Activity，其 PathClassLoader 无法加载 DexMaker 代理。
internal fun openLocalSettingsPage(host: Any, method: String?, page: Class<*>) {
    host.javaClass.getMethod(requireNotNull(method), Class::class.java, Bundle::class.java, Boolean::class.javaPrimitiveType)
        .invoke(host, page, null, true)
}

/** 使用宿主的 Fragment、设置包和条目渲染模块设置。 */
object NativeSettingsPage {

    private const val PAGE_TITLE = "Q音助手"

    private data class Proxies(
        val fragmentClass: Class<*>,
        val packConstructor: Constructor<*>,
        val providerConstructor: Constructor<*>,
        val eventClass: Class<*>,
    )

    private var proxies: Proxies? = null
    private var subpageFragmentClass: Class<*>? = null
    internal fun isModulePage(fragment: Any?) = fragment != null &&
        (fragment.javaClass == proxies?.fragmentClass || fragment.javaClass == subpageFragmentClass)
    private val providerHandler = ThreadLocal<InvocationHandler>()
    private val packHandler = ThreadLocal<InvocationHandler>()
    private val fragmentHandler = ThreadLocal<InvocationHandler>()

    // Native rows can be recycled. Restore the original appearance before the next binding.
    private val dependentSettings = WeakHashMap<Any, WeakReference<Setting>>()
    private val boundRows = WeakHashMap<ViewGroup, WeakReference<Setting>>()
    private val originalEnabled = WeakHashMap<View, Boolean>()

    private fun setRowBlocked(view: View, blocked: Boolean) {
        if (blocked) {
            if (!originalEnabled.containsKey(view)) originalEnabled[view] = view.isEnabled
            view.isEnabled = false
        } else {
            originalEnabled.remove(view)?.let { view.isEnabled = it }
        }
        if (view is ViewGroup) view.children.forEach { setRowBlocked(it, blocked) }
    }

    private val disabledSettings = WeakHashMap<Any, Unit>()
    /** Host Setting objects created by the module's native pages. */
    private val managedSettings = WeakHashMap<Any, Unit>()
    private val originalOpacity = WeakHashMap<ViewGroup, Float>()
    private val originalIconFilters = WeakHashMap<ImageView, ColorFilter?>()
    private val grayscale by lazy { ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }) }
    internal var rendersDisabledRows = false

    internal fun restoreRowAppearance(row: ViewGroup) {
        if (boundRows.remove(row) != null) setRowBlocked(row, false)
        val alpha = originalOpacity.remove(row) ?: return
        row.alpha = alpha
        row.children.filterIsInstance<ImageView>().forEach { icon ->
            if (originalIconFilters.containsKey(icon)) icon.colorFilter = originalIconFilters.remove(icon)
        }
    }

    internal fun renderAvailability(row: ViewGroup, setting: Any?) {
        if (setting == null) return
        val spec = dependentSettings[setting]?.get()
        if (spec != null) {
            bindDependent(row, spec)
            return
        }
        if (disabledSettings.containsKey(setting)) dimRow(row)
    }

    internal fun isManagedSetting(setting: Any?): Boolean =
        setting != null && managedSettings.containsKey(setting)

    private fun bindDependent(row: ViewGroup, spec: Setting) {
        boundRows[row] = WeakReference(spec)
        if (!spec.enabled) {
            setRowBlocked(row, true)
            dimRow(row)
        }
    }

    private fun dimRow(row: ViewGroup) {
        originalOpacity[row] = row.alpha
        row.alpha *= 0.60f
        row.children.filterIsInstance<ImageView>().forEach { icon ->
            originalIconFilters[icon] = icon.colorFilter
            icon.colorFilter = grayscale
        }
    }

    fun isAvailable(): Boolean = hookInfo.setting.nativeUi.fragmentClass.isNotEmpty()

    /** 在宿主当前窗口打开原生设置页；返回 false 时调用方退回当前窗口的 Dialog。 */
    fun openInHost(
        activity: Activity,
        addSecondFragment: me.kofua.qmhelper.data.Method,
        title: String = PAGE_TITLE,
        settings: ((() -> Unit) -> List<Setting>)? = null,
    ): Boolean {
        if (!isAvailable()) return false
        return runCatching {
            val (mainFragmentClass, packConstructor, providerConstructor, eventClass) =
                ensureProxies() ?: return false
            val fragClass = if (settings == null) mainFragmentClass else ensureSubpageFragment()
            val nativeUi = hookInfo.setting.nativeUi
            var eventTarget: Any? = null
            val event = Proxy.newProxyInstance(classLoader, arrayOf(eventClass)) { _, method, args ->
                eventTarget?.let { method.invoke(it, *(args ?: emptyArray())) }
            }
            var refresh: () -> Unit = {}
            fun currentRows() = settings?.invoke { refresh() } ?: SettingPack.forActivity(activity).getSettings()
            val settingsToDisplay = currentRows()
            if (!rendersDisabledRows && settingsToDisplay.any { !it.enabled || it.disabledBy != null }) return false
            settingsToDisplay.forEach { spec ->
                spec.disabledBy?.refreshDependents = {
                    spec.refreshSwitch?.invoke()
                    // 宿主重建数据后可能跳过相同条目的重绑，直接更新仍绑定此项的行。
                    boundRows.filterValues { it.get() === spec }.keys.forEach { row ->
                        restoreRowAppearance(row)
                        bindDependent(row, spec)
                    }
                }
            }
            var providers = buildProviders(activity, event, providerConstructor, settingsToDisplay)
            check(providers.isNotEmpty()) { "未能构建任何原生设置项" }

            // 先验证宿主 Pack 构造成功，再导航，失败时调用方仍可打开 Dialog。
            val pack = withHandler(packHandler, InvocationHandler { _, method, _ ->
                when (method.name) {
                    nativeUi.createSettingProviderMethod -> providers
                    else -> null
                }
            }) {
                packConstructor.newInstance(activity, event, Bundle())
            }

            refresh = {
                providers = buildProviders(activity, event, providerConstructor, currentRows())
                pack.callMethod("rebuildSetting")
                pack.callMethod("notifyEvent", 0)
                Unit
            }
            withHandler(fragmentHandler, InvocationHandler { fragment, method, _ ->
                when (method.name) {
                    nativeUi.titleMethod -> title
                    nativeUi.settingPackageMethod -> {
                        ModuleDiagnostics.event("settingsPackage", "requested page=" + fragment.javaClass.name)
                        activity.window.decorView.post {
                            RestartAction.attach(activity, fragment, title)
                        }
                        if (eventClass.isInstance(fragment)) eventTarget = fragment
                        pack
                    }
                    else -> null
                }
            }) {
                ModuleDiagnostics.event("settingsRoute", "local activity=" + System.identityHashCode(activity) + " page=" + fragClass.name)
                openLocalSettingsPage(activity, addSecondFragment.name, fragClass)
            }
            Log.d("模块设置：原生设置页跳转调用已返回（${fragClass.name}）")
            true
        }.onFailure {
            ModuleDiagnostics.event("settingsRoute", "fallback=" + (it.cause ?: it).javaClass.name)
            Log.e("模块设置：原生页打开失败")
            Log.e(it)
        }.getOrDefault(false)
    }

    /** 开关回调代理（SettingView$d 接口）：读/写配置。 */
    fun switchListenerProxy(
        builder: Any? = null,
        isSwitchOn: () -> Boolean,
        onChange: (Boolean) -> Unit,
    ): Any? {
        // Prefer the parameter type declared by this host Builder. 7903 moved the
        // listener out of Setting's nested classes, so the cached discovery role
        // can be empty even though Builder.switcher is still usable.
        val viewD = builder?.let { target ->
            generateSequence(target.javaClass) { it.superclass }
                .flatMap { it.declaredMethods.asSequence() }
                .firstOrNull { it.name == "switcher" && it.parameterCount == 1 }
                ?.parameterTypes?.firstOrNull()
        } ?: qmPackage.switchListenerClass ?: return null
        if (!viewD.isInterface) return null
        return Proxy.newProxyInstance(classLoader, arrayOf(viewD)) { _, method, args ->
            when {
                method.name == hookInfo.setting.switchListener.isSwitchOn.name ||
                    method.name == "isSwitchOn" -> isSwitchOn()
                method.name == hookInfo.setting.switchListener.onSwitchStatusChange.name ||
                    method.name == "onSwitchStatusChange" -> {
                    onChange(args?.getOrNull(0) as? Boolean ?: false)
                    null
                }
                else -> null
            }
        }
    }

    // ------------------------------------------------------------------ 内部

    private fun ensureProxies(): Proxies? = synchronized(this) {
        proxies?.let { return@synchronized it }
        val nativeUi = hookInfo.setting.nativeUi
        val baseFrag = nativeUi.fragmentClass.from(classLoader) ?: return@synchronized null
        val basePack = nativeUi.packageClass.from(classLoader) ?: return@synchronized null
        val eventClassName = nativeUi.eventClass.ifEmpty { QmLocators.settingEvent.anchor }
        val providerClassName = nativeUi.providerClass.ifEmpty { QmLocators.settingProvider.anchor }
        val eventClass = checkNotNull(eventClassName.from(classLoader))
        val providerClass = checkNotNull(providerClassName.from(classLoader)).proxy("create")
        val packClass = basePack.proxy(nativeUi.createSettingProviderMethod)
        val fragClass = baseFrag.proxy(nativeUi.titleMethod, nativeUi.settingPackageMethod)
        val providerConstructor = providerClass.getDeclaredConstructor(Context::class.java, eventClass)
        val packConstructor = packClass.getDeclaredConstructor(Context::class.java, eventClass, Bundle::class.java)
        val fragConstructor = fragClass.getDeclaredConstructor()
        // Provider 和 Pack 都会在基类构造器中调用覆写方法。
        val providerHook = installHandler(providerConstructor, providerHandler)
        try {
            val packHook = installHandler(packConstructor, packHandler)
            try {
                installHandler(fragConstructor, fragmentHandler)
            } catch (t: Throwable) {
                packHook.unhook()
                throw t
            }
        } catch (t: Throwable) {
            providerHook.unhook()
            throw t
        }
        Proxies(fragClass, packConstructor, providerConstructor, eventClass).also { proxies = it }
    }

    private fun ensureSubpageFragment(): Class<*> = synchronized(this) {
        subpageFragmentClass?.let { return@synchronized it }
        val nativeUi = hookInfo.setting.nativeUi
        val base = checkNotNull(nativeUi.fragmentClass.from(classLoader))
        // QQ 音乐会按 Fragment 类名去重。使用系统标记接口生成独立的代理类。
        val subpageClass = base.proxy(
            nativeUi.titleMethod, nativeUi.settingPackageMethod,
            markerInterface = java.io.Serializable::class.java,
        )
        installHandler(subpageClass.getDeclaredConstructor(), fragmentHandler)
        subpageClass.also { subpageFragmentClass = it }
    }

    private fun installHandler(constructor: Constructor<*>, slot: ThreadLocal<InvocationHandler>) =
        checkNotNull(constructor.hookBefore { call ->
            val handler = slot.get()
            if (slot === fragmentHandler) {
                ModuleDiagnostics.event("settingsConstructor", "handler=" + (handler != null))
            }
            handler?.let { call.thisObject?.invocationHandler(it) }
        })

    private fun <T> withHandler(
        slot: ThreadLocal<InvocationHandler>,
        handler: InvocationHandler,
        create: () -> T,
    ): T {
        val previous = slot.get()
        slot.set(handler)
        return try {
            create()
        } finally {
            if (previous == null) slot.remove() else slot.set(previous)
        }
    }

    private fun rebindSwitch(row: ViewGroup, item: Any) {
        val parent = row.parent ?: return
        val original = row.layoutParams ?: return
        try {
            row.callMethod(hookInfo.settingView.setSetting.name, item)
        } finally {
            // 7858 setSetting replaces the live row's params. Only RecyclerView's
            // own binding path normally restores its holder and decoration data.
            if (row.parent === parent && row.layoutParams !== original) {
                row.layoutParams = original
                if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.result("settingRow", "RESTORED_PARAMS")
            }
        }
    }

    private fun buildProviders(
        activity: Activity,
        event: Any,
        constructor: Constructor<*>,
        settings: List<Setting>,
    ): CopyOnWriteArrayList<Any> {
        val list = CopyOnWriteArrayList<Any>()
        for (spec in settings) {
            val hostSetting = checkNotNull(spec.toHostSetting(activity)) { "无法构建设置项：${spec.title}" }
            managedSettings[hostSetting] = Unit
            if (spec.confirmEnable != null || spec.disabledBy?.confirmEnable != null) {
                val target = WeakReference(hostSetting)
                spec.refreshSwitch = {
                    // Rebind after the host finishes its own switch animation and callback.
                    boundRows.filterValues { it.get() === spec }.keys.forEach { row ->
                        row.post {
                            if (boundRows[row]?.get() === spec) target.get()?.let { item ->
                                runCatching { rebindSwitch(row, item) }.onFailure { Log.e(it) }
                            }
                        }
                    }
                }
            }
            if (spec.disabledBy != null || spec.confirmEnable != null) dependentSettings[hostSetting] = WeakReference(spec)
            else if (!spec.enabled) disabledSettings[hostSetting] = Unit
            list.add(withHandler(providerHandler, InvocationHandler { _, _, _ -> hostSetting }) {
                constructor.newInstance(activity, event)
            })
        }
        Log.d("原生设置页：已构建 ${list.size} 条设置项")
        return list
    }
}
