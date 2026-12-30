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
    private val moreHook by lazy { MoreSettingsHook(classLoader, hookInfo, { purifyMoreItems }) { host, activity -> openModuleSettings(host, activity) } }

    override fun install(host: HostApi) {
        var installed = 0
        installed += hookAppStarter(host)
        installed += rowsHook.install(host)
        rowsHook.prepareMoreList(host)
        installed += moreHook.install(host, hookInfo.setting) { purifyMoreItems }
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

    internal fun installConsentEntry(host: HostApi, model: me.kofua.qmhelper.data.Setting): Int =
        moreHook.installEntry(host, model)

    internal fun hasDrawerShortcutTarget(host: HostApi) = moreHook.hasDrawerShortcutTarget(host)

    internal fun hasDrawerListTarget(host: HostApi): Boolean = moreHook.hasDrawerListTarget(host)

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
            MusicEasterEgg.remindSecondaryOnSettingsOpen(activity)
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
