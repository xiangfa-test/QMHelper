package me.kofua.qmhelper.hook

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.RelativeLayout
import android.widget.TextView
import me.kofua.qmhelper.R
import me.kofua.qmhelper.from
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.setting.ModuleConsent
import me.kofua.qmhelper.setting.MusicEasterEgg
import me.kofua.qmhelper.setting.NativeSettingsPage
import me.kofua.qmhelper.setting.Setting
import me.kofua.qmhelper.setting.SettingPack
import me.kofua.qmhelper.ui.ModuleSettingsDialog
import me.kofua.qmhelper.data.FeatureMethod
import java.lang.reflect.Method
import me.kofua.qmhelper.host.ClassLocator
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.*

/** 设置页 Hook：注入「Q音助手」入口、修正设置行外观、清理红点与快捷入口并转发宿主回调。 */
object SettingsHook : BaseHook("SettingsHook") {

    /** 「更多」页默认隐藏条目；面板保存后以面板结果为准。 */
    val MORE_PAGE_DEFAULT_HIDDEN: Set<String> = linkedSetOf(
        "top:音乐宠物",
        "音乐宠物",
        "青少年模式",
        "小游戏中心",
        "top:歌曲加热",
        "歌曲加热",
        "第三方信息共享清单",
        "已收集个人信息清单",
        "QQ音乐隐私保护指引摘要",
    )

    private const val CLS_TOP_ENTRANCE = "com.tencent.qqmusic.fragment.morefeatures.ui.TopEntranceView"

    private val purifyRedDots get() = drawerPreferences.getBoolean("purify_red_dots", false)
    internal const val PREF_MORE_ITEMS = "purify_more_items"
    private val drawerPreferences by lazy { sPrefs }
    private val purifyMoreItems: Set<String>
        get() = drawerPreferences.getStringSet(PREF_MORE_ITEMS, null) ?: MORE_PAGE_DEFAULT_HIDDEN

    private val settingType by lazy {
        hookInfo.setting.type.name.takeIf { it.isNotEmpty() }?.let { field ->
            hookInfo.setting.clazz.from(classLoader)?.findFieldOrNull(field)?.apply { isAccessible = true }
        }
    }

    private val settingViewTextFields by lazy {
        hookInfo.settingView.clazz.from(classLoader)
            ?.declaredFields.orEmpty().filter { it.type == TextView::class.java }
            .onEach { it.isAccessible = true }
    }

    override fun install(host: HostApi) {
        var installed = 0
        installed += hookAppStarter(host)
        installed += hookSettingView(host)
        tuneMoreList(host)
        installed += installSettingsEntry(host, hookInfo.setting) { purifyMoreItems }
        installed += hideDrawerShortcuts(host)
        installed += hookKolEntry(host)
        installed += hookRedDots(host)

        if (installed > 0) Log.done("设置页：已接管 $installed 处")
    }

    // ------------------------------------------------------------------ 启动与签到

    private fun hookAppStarter(host: HostApi): Int {
        var count = 0
        val appStarter = hookInfo.appStarterActivity.clazz.from(classLoader)
        val doOnCreate = host.methodOf(appStarter, hookInfo.appStarterActivity.doOnCreate)
        if (host.hookAfter(doOnCreate) { param -> onHostCreated(param.thisObject as? Activity) }) count++

        val uiModeOwner = hookInfo.uiModeManager.clazz.from(classLoader)
        if (host.replace(host.methodOf(uiModeOwner, hookInfo.uiModeManager.isThemeForbid)) { false }) count++
        return count
    }

    // 平板的文件选择器由 FragmentActivityWithMinibar 发起，结果只返回发起窗口。
    private val resultMethods = mutableSetOf<Method>()

    private fun installWindowResults(host: HostApi, owner: Class<*>) {
        fun bind(name: String, types: Array<Class<*>>, deliver: (SettingPack, Array<out Any?>) -> Unit) {
            val method = runCatching { windowCallback(owner, name, types) }.getOrNull()
            if (method == null) {
                Log.w("设置回调：未找到 $owner.$name")
                return
            }
            if (method in resultMethods) return
            val installed = host.hookAfter(method) { param ->
                val window = param.thisObject as? Activity ?: return@hookAfter
                val pack = SettingPack.existing(window) ?: return@hookAfter
                // 子类调用 super 时，只由最具体的实现分发一次。
                if (windowCallback(window.javaClass, name, types) == method) deliver(pack, param.args)
            }
            if (installed) resultMethods.add(method)
            ModuleDiagnostics.event("settingsCallback", "$method installed=$installed")
        }
        bind("onActivityResult", arrayOf(Integer.TYPE, Integer.TYPE, Intent::class.java)) { pack, args ->
            pack.onActivityResult(args[0] as Int, args[1] as Int, args[2] as? Intent)
        }
        bind("onRequestPermissionsResult", arrayOf(Integer.TYPE, Array<String>::class.java, IntArray::class.java)) { pack, args ->
            @Suppress("UNCHECKED_CAST")
            pack.onRequestPermissionsResult(args[0] as Int, args[1] as? Array<String> ?: emptyArray(),
                args[2] as? IntArray ?: intArrayOf())
        }
    }

    private fun onHostCreated(activity: Activity?) {
        if (activity == null) return
        runCatching { CrashReport.install(activity) }.onFailure { Log.e(it) }
        activity.addModuleAssets()
        SettingPack.forActivity(activity).checkUpdate(dialog = false)
        if (uiMode == UiMode.NORMAL && !sPrefs.getBoolean("ui_mode_hint", false)) {
            handler.post(2000L) {
                activity.showMessageDialog(
                    string(R.string.tips_title),
                    string(R.string.tips_open_clean_mode),
                    string(R.string.go_to_mode_setting),
                    string(R.string.i_know),
                    { sPrefs.edit { putBoolean("ui_mode_hint", true) } },
                ) {
                    sPrefs.edit { putBoolean("ui_mode_hint", true) }
                    val modeFragmentClass = hookInfo.modeFragment.from(classLoader)
                    if (modeFragmentClass == null) {
                        BannerTips.error(R.string.jump_failed)
                        return@showMessageDialog
                    }
                    activity.callMethod(
                        hookInfo.appStarterActivity.addSecondFragment,
                        modeFragmentClass,
                        null,
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------------ 设置项外观

    // Resolve against the host RecyclerView, not the module's class loader.
    private val recycler by lazy(LazyThreadSafetyMode.NONE) {
        Class.forName("androidx.recyclerview.widget.RecyclerView", false, classLoader)
    }

    private object PoolMethods {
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
    private class MoreRows(list: ViewGroup, val adapter: Class<*>, val kind: Int, val capacity: Int,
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
            val to = PoolMethods.prepare(list, kind, capacity) ?: return 0
            return PoolMethods.move(from, to, kind, capacity)
        }
    }

    private var moreRows: java.lang.ref.WeakReference<MoreRows>? = null
    private fun tuneMoreList(host: HostApi) {
        val type = hookInfo.settingView.clazz.from(classLoader) ?: return
        val created = host.clazz(ClassLocator("com.tencent.qqmusic.fragment.morefeatures.MoreFeaturesFragment", "更多页"))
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
                val pool = PoolMethods.prepare(group, kind, capacity) ?: return null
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
        val owner = hookInfo.settingView.clazz.from(classLoader)
        val setSetting = host.methodOf(owner, hookInfo.settingView.setSetting)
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

        if (hookInfo.settingView.setLastClickTime.name.isNotEmpty()) {
            val setLastClickTime = host.methodOf(owner, hookInfo.settingView.setLastClickTime)
            if (host.hookBefore(setLastClickTime) { param -> param.args[1] = 0L }) count++
        }
        return count
    }

    private fun decorateSettingRow(viewGroup: ViewGroup, model: Any?) {
        // type belongs to Setting, not the recycled SettingView. Never probe the view for it.
        val type = model?.let { runCatchingOrNull { settingType?.getInt(it) } }
        if (isSettingSpacer(type, HostProfile.hostVersionCode)) {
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

    // ------------------------------------------------------------------ 「更多」入口

    internal fun installConsentEntry(host: HostApi, model: me.kofua.qmhelper.data.Setting): Int =
        installSettingsEntry(host, model)

    private fun installSettingsEntry(
        host: HostApi, model: me.kofua.qmhelper.data.Setting, hidden: (() -> Set<String>)? = null,
    ): Int {
        val drawerPack = model.drawerSettingPack
        val drawerClass = drawerPack.clazz.name.from(classLoader) ?: run {
            Log.w("设置入口：未定位到「更多」设置包")
            return 0
        }

        val settingsField = host.locator.field(drawerClass, "settings") ?: return 0
        val settingClass = model.clazz.from(classLoader) ?: return 0
        val titleName = model.title.name.ifEmpty { "titleText" }
        val titleField = settingClass.findFieldOrNull(titleName)
        if (hidden != null && titleField != null) MorePlaceholder.install(titleField)
        val entryTitle = string(R.string.app_name)
        val cache = MoreDrawerCache(entryTitle, { row ->
            if (row != null && titleField?.declaringClass?.isInstance(row) == true) {
                titleField.get(row) as? String
            } else {
                row?.getObjectFieldOrNull(titleName) as? String
            }
        }) {
            Setting.button(entryTitle) { view ->
                val activity = view?.context?.findActivity() ?: HookEnv.currentActivity
                if (activity == null) {
                    if (hidden != null) BannerTips.error(R.string.jump_failed)
                } else if (hidden == null) {
                    ModuleConsent.showRequired(activity)
                } else {
                    openModuleSettings(host, activity)
                }
            }.toHostEntry(settingClass, model.with).also {
                if (it == null) Log.w("设置入口：构造宿主 Setting 失败（builder 方法不可用）")
            }
        }

        fun injectDrawerEntry(target: Any?, notify: Boolean) {
            if (target == null || target.javaClass != drawerClass) return
            @Suppress("UNCHECKED_CAST")
            try {
                val settings = settingsField.get(target) as? MutableList<Any?> ?: return
                val recording = hidden != null && ModuleDiagnostics.isRecording()
                val started = if (recording) SystemClock.elapsedRealtimeNanos() else 0L
                val update = cache.apply(settings, hidden?.invoke().orEmpty())
                if (update.addedEntry) Log.done("设置入口：已插入「$entryTitle」（当前 ${settings.size} 条）")
                if (update.changed && notify) notifyDrawerChanged(target)
                if (recording) {
                    val elapsedUs = (SystemClock.elapsedRealtimeNanos() - started) / 1_000L
                    ModuleDiagnostics.event("moreSettings", "rows=${settings.size} changed=${update.changed}" +
                        " cacheHit=${update.cacheHit} durationUs=$elapsedUs")
                }
            } catch (error: Exception) {
                Log.e("设置入口：注入失败 ${error.message}")
                Log.e(error)
            }
        }

        var count = 0
        // The recycler reads this same list before rendering. It already knows when to refresh.
        val updatesOnRead = host.hookAfter(drawerListTarget(model.baseSettingPack.clazz.name)) { call ->
            injectDrawerEntry(call.thisObject, notify = false)
        }
        if (updatesOnRead) count++
        if (drawerPack.refresh.name.isNotEmpty()) {
            val refresh = host.methodOf(drawerClass, drawerPack.refresh)
            if (host.hookAfter(refresh) { call ->
                    injectDrawerEntry(call.thisObject, notify = !updatesOnRead)
                }) count++
        }
        return count
    }

    private fun drawerShortcutTarget(host: HostApi) =
        host.clazz(ClassLocator(CLS_TOP_ENTRANCE, "「更多」顶部快捷入口"))
            ?.let { findMethodExactOrNull(it, "setData", List::class.java) }

    internal fun hasDrawerShortcutTarget(host: HostApi) = drawerShortcutTarget(host) != null

    internal fun hasDrawerListTarget(host: HostApi): Boolean {
        val pack = hookInfo.setting.drawerSettingPack
        val drawer = pack.clazz.from(classLoader) ?: return false
        if (host.locator.field(drawer, "settings") == null) return false
        return (pack.refresh.name.isNotEmpty() && host.methodOf(drawer, pack.refresh) != null) ||
            drawerListTarget(hookInfo.setting.baseSettingPack.clazz.name) != null
    }

    private fun drawerListTarget(baseClassName: String) = baseClassName.ifEmpty {
        "com.tencent.qqmusic.fragment.morefeatures.settings.base.BaseSettingPackage"
    }.from(classLoader)?.declaredMethods?.filter {
        it.parameterCount == 0 && List::class.java.isAssignableFrom(it.returnType)
    }?.let { getters -> getters.firstOrNull { it.name == "getSettings" } ?: getters.singleOrNull() }

    private fun hideDrawerShortcuts(host: HostApi): Int {
        val hiddenViews = java.util.WeakHashMap<View, Int>()
        val setData = drawerShortcutTarget(host) ?: return 0
        return if (host.hookBefore(setData) { param ->
                val view = param.thisObject as? View ?: return@hookBefore
                val entries = param.args.getOrNull(0) as? List<*> ?: return@hookBefore
                val hidden = purifyMoreItems
                if (entries.isEmpty() || (hiddenViews[view] == null && hidden.none { it.startsWith("top:") })) return@hookBefore
                val visible = entries.filterNot { entry ->
                    val title = entry?.getObjectFieldOrNull("title") as? String
                    title != null && "top:$title" in hidden
                }
                if (visible.size != entries.size) param.args[0] = visible
                if (entries.isNotEmpty() && visible.isEmpty()) {
                    hiddenViews.putIfAbsent(view, view.visibility)
                    view.visibility = View.GONE
                    if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.checkHidden("settingEntries", view)
                } else if (visible.isNotEmpty()) {
                    hiddenViews.remove(view)?.let { view.visibility = it }
                }
            }
        ) 1 else 0
    }

    private fun notifyDrawerChanged(target: Any) {
        handler.post {
            runCatching { target.callMethod("notifyEvent", 0) }
                .onFailure { Log.step("设置入口：触发刷新失败 ${it.message}") }
        }
    }

    private fun hookKolEntry(host: HostApi): Int {
        val pack = hookInfo.setting.drawerSettingPack
        if (pack.initKolEnter.name.isEmpty()) return 0
        val owner = pack.clazz.from(classLoader)
        return if (host.hookBefore(host.methodOf(owner, pack.initKolEnter)) { call ->
                if ("创作者中心" in purifyMoreItems) call.result = null
            }) 1 else 0
    }

    // ------------------------------------------------------------------ 红点

    private fun hookRedDots(host: HostApi): Int {
        val mineBadge = host.featureMethod(FeatureMethod.MINE_MESSAGE_BADGE_UPDATE)
        val mineInstalled = if (mineBadge != null && host.hookBefore(mineBadge) { call ->
                if (!purifyRedDots) return@hookBefore
                call.args[0] = 0
                call.args[1] = false
                ModuleDiagnostics.result("badge:mine", "CLEARED")
            }) 1 else 0
        val installed = listOf(FeatureMethod.SETTING_BADGE_BIND, FeatureMethod.MESSAGE_BADGE_BIND)
            .count { hookSettingBadges(host, it) }
        if (installed == 2) return installed + mineInstalled

        var count = installed + mineInstalled

        if (hookInfo.personalEntryView.update.name.isNotEmpty()) {
            val owner = hookInfo.personalEntryView.clazz.from(classLoader)
            if (host.hookAfter(host.methodOf(owner, hookInfo.personalEntryView.update)) { param ->
                    if (!purifyRedDots) return@hookAfter
                    runCatchingOrNull {
                        (param.thisObject?.getObjectFieldOrNull(hookInfo.personalEntryView.rightDescView.name) as? TextView)
                            ?.text = ""
                        (param.thisObject?.getObjectFieldOrNull(hookInfo.personalEntryView.redDotView.name) as? View)
                            ?.visibility = View.GONE
                    }
                }
            ) count++
        }

        if (hookInfo.settingFragment.settingList.name.isNotEmpty() && hookInfo.settingFragment.resume.name.isNotEmpty()
            && hookInfo.setting.redDotListener.name.isNotEmpty()) {
            val owner = hookInfo.settingFragment.clazz.from(classLoader)
            if (host.hookBefore(host.methodOf(owner, hookInfo.settingFragment.resume)) { param ->
                    if (!purifyRedDots) return@hookBefore
                    runCatchingOrNull {
                        (param.thisObject?.getObjectFieldOrNull(hookInfo.settingFragment.settingList.name) as? List<*>)
                            ?.forEach { entry -> entry?.setObjectField(hookInfo.setting.redDotListener.name, null) }
                    }
                }
            ) count++
        }
        reportSettingsBadgeCoverage(count - mineInstalled)
        return count
    }

    private fun hookSettingBadges(host: HostApi, target: FeatureMethod): Boolean {
        val key = "badge:${target.name}"
        val method = host.featureMethod(target) ?: run {
            ModuleDiagnostics.result(key, "NO_METHOD")
            return false
        }
        val fields = hookInfo.settingsBadgeFields[target].orEmpty().mapNotNull { name ->
            host.locator.field(method.declaringClass, name)?.takeIf { View::class.java.isAssignableFrom(it.type) }
        }
        if (fields.isEmpty()) {
            ModuleDiagnostics.result(key, "NO_FIELDS", true)
            return false
        }
        return host.hookAfter(method) { param ->
            if (!purifyRedDots) return@hookAfter ModuleDiagnostics.result(key, "DISABLED")
            val row = param.thisObject ?: return@hookAfter ModuleDiagnostics.result(key, "NO_ROW", true)
            val session = ModuleDiagnostics.sessionId()
            var valid = 0
            var hidden = 0
            fields.forEach { field ->
                val view = field.get(row) as? View ?: return@forEach
                valid++
                if (view.visibility == View.GONE) {
                    if (session != 0L) ModuleDiagnostics.checkHidden("settingEntries", view)
                    return@forEach
                }
                if (session != 0L) {
                    hidden++
                    view.postOnAnimation {
                        if (session == ModuleDiagnostics.sessionId() && view.isAttachedToWindow) {
                            val visible = view.visibility == View.VISIBLE
                            ModuleDiagnostics.result(key, if (visible) "VISIBLE_NEXT_FRAME" else "STILL_HIDDEN", visible)
                        }
                    }
                }
                view.visibility = View.GONE
                if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.checkHidden("settingEntries", view)
            }
            if (session != 0L) ModuleDiagnostics.result(key, "fields=${fields.size}/valid=$valid/hidden=$hidden", valid == 0)
        }
    }

    // ------------------------------------------------------------------ 打开设置面板

    private fun Context.findActivity(): Activity? {
        var context = this
        while (context is ContextWrapper) {
            if (context is Activity) return context
            val base = context.baseContext ?: return null
            if (base === context) return null
            context = base
        }
        return null
    }

    internal fun openFromSearch(host: HostApi, input: View): Boolean {
        val activity = input.context.findActivity() ?: HookEnv.currentActivity ?: return false
        if (activity.isFinishing || activity.isDestroyed || activity.window.decorView.rootView !== input.rootView) return false
        return openModuleSettings(host, activity)
    }

    private fun openModuleSettings(host: HostApi, activity: Activity): Boolean {
        installWindowResults(host, activity.javaClass)
        if (NativeSettingsPage.openInHost(activity, hookInfo.appStarterActivity.addSecondFragment) ||
            ModuleSettingsDialog.show(activity)
        ) {
            MusicEasterEgg.remindOnSettingsOpen(activity)
            return true
        }
        BannerTips.error(R.string.jump_failed)
        return false
    }
}

internal fun windowCallback(owner: Class<*>, name: String, types: Array<Class<*>>): Method? =
    generateSequence(owner) { it.superclass }.firstNotNullOfOrNull {
        try {
            it.getDeclaredMethod(name, *types)
        } catch (_: NoSuchMethodException) {
            null
        }
    }

// 消息信封是独立入口，不能替代设置行和旧版红点回退。
internal fun isSettingSpacer(type: Int?, version: Int) =
    type == Setting.Type.DIVIDER.key || (version == 7858 && (type == 8 || type == 9))

internal fun reportSettingsBadgeCoverage(installed: Int) {
    if (installed == 0) {
        HookReporter.noteMiss(HookStatus.TARGET_NOT_FOUND, "设置红点：SettingView / MsgEntryView / 旧版回退均未安装")
    }
}
