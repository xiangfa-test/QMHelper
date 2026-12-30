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


    private val purifyRedDots get() = drawerPreferences.getBoolean("purify_red_dots", false)
    internal const val PREF_MORE_ITEMS = "purify_more_items"
    private val drawerPreferences by lazy { sPrefs }
    private val purifyMoreItems: Set<String>
        get() = drawerPreferences.getStringSet(PREF_MORE_ITEMS, null) ?: MORE_PAGE_DEFAULT_HIDDEN
    private val rowsHook by lazy { SettingsRowsHook(classLoader, hookInfo) }

    override fun install(host: HostApi) {
        var installed = 0
        installed += hookAppStarter(host)
        installed += rowsHook.install(host)
        rowsHook.prepareMoreList(host)
        installed += installSettingsEntry(host, hookInfo.setting) { purifyMoreItems }
        installed += hideDrawerShortcuts(host)
        installed += hookKolEntry(host)
        installed += SettingsBadgeHook(classLoader, hookInfo) { purifyRedDots }.install(host)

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
        if (hidden != null && titleField != null) MorePlaceholder.install(titleField, hookInfo.moreSettingsAdapter)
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
        hookInfo.hostClasses["topEntranceView"]?.from(classLoader)
            ?.let { findMethodExactOrNull(it, "setData", List::class.java) }

    internal fun hasDrawerShortcutTarget(host: HostApi) = drawerShortcutTarget(host) != null

    internal fun hasDrawerListTarget(host: HostApi): Boolean {
        val pack = hookInfo.setting.drawerSettingPack
        val drawer = pack.clazz.from(classLoader) ?: return false
        if (host.locator.field(drawer, "settings") == null) return false
        return (pack.refresh.name.isNotEmpty() && host.methodOf(drawer, pack.refresh) != null) ||
            drawerListTarget(hookInfo.setting.baseSettingPack.clazz.name) != null
    }

    private fun drawerListTarget(baseClassName: String) = (baseClassName.ifEmpty {
        hookInfo.hostClasses["baseSettingPackage"].orEmpty()
    }).from(classLoader)?.declaredMethods?.filter {
        it.parameterCount == 0 && !java.lang.reflect.Modifier.isAbstract(it.modifiers) &&
            List::class.java.isAssignableFrom(it.returnType)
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

// 消息信封是独立入口，不能替代设置行和 7858 测试宿主的旧分隔行。
internal fun isSettingSpacer(type: Int?, version: Int = HostProfile.hostVersionCode) =
    type == Setting.Type.DIVIDER.key || (version == 7858 && (type == 8 || type == 9))

internal fun reportSettingsBadgeCoverage(installed: Int) {
    if (installed == 0) {
        HookReporter.noteMiss(HookStatus.TARGET_NOT_FOUND, "设置红点：SettingView / MsgEntryView / 旧版回退均未安装")
    }
}
