package me.kofua.qmhelper.hook

import android.app.Activity
import android.content.Intent
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.RelativeLayout
import android.widget.TextView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import me.kofua.qmhelper.R
import me.kofua.qmhelper.from
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.qmPackage
import me.kofua.qmhelper.setting.NativeSettingsPage
import me.kofua.qmhelper.setting.Setting
import me.kofua.qmhelper.setting.SettingPack
import me.kofua.qmhelper.ui.ModuleSettingsDialog
import me.kofua.qmhelper.data.method
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.ClassLocator
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.host.MethodLocator
import me.kofua.qmhelper.host.RobustReflection
import me.kofua.qmhelper.utils.*
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 设置页相关的一切：
 *  - 往「我的 → 更多」里插「Q音助手」入口（原生设置页 / Dialog 兜底）
 *  - 设置项行高、单行、点击节流等外观修正
 *  - 红点清除、抽屉快捷入口隐藏、创作者中心移除
 *  - 自动签到（每日签到 + 会员星动福利站）
 */
object SettingsHook : HostFeatureHook("SettingsHook") {

    private const val CLS_TOP_ENTRANCE = "com.tencent.qqmusic.fragment.morefeatures.ui.TopEntranceView"

    private val purifyRedDots by lazy { sPrefs.getBoolean("purify_red_dots", false) }
    private val purifyMoreItems by lazy {
        sPrefs.getStringSet("purify_more_items", null) ?: setOf()
    }
    private val settingPack = SettingPack()

    /** 面板里要用的开关，缓存一下避免每次渲染都读盘。 */
    private val settingViewTextFields by lazy {
        hookInfo.settingView.clazz.from(classLoader)
            ?.declaredFields?.filter { it.type == TextView::class.java }
            ?.map { it.name } ?: listOf()
    }

    private val todayFormat: String
        get() = SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date())

    override fun install(host: HostApi): AdapterResult {
        var installed = 0
        installed += hookAppStarter(host)
        installed += hookSettingView(host)
        installed += installSettingsEntry(host)
        installed += hideDrawerShortcuts(host)
        installed += hookKolEntry(host)
        installed += hookRedDots(host)

        if (installed > 0) Log.done("设置页：已接管 $installed 处")
        return AdapterResult.ok(installed)
    }

    // ------------------------------------------------------------------ 启动与签到

    private fun hookAppStarter(host: HostApi): Int {
        if (sPrefs.getBoolean("vip_station_sign_in", false)) {
            handler.post(8000L) { mainScope.launch(Dispatchers.IO) { vipStationSignIn() } }
        }

        var count = 0
        val appStarter = hookInfo.appStarterActivity.clazz.from(classLoader)
        val doOnCreate = host.methodOf(appStarter, hookInfo.appStarterActivity.doOnCreate)
        if (host.hookAfter(doOnCreate) { param -> onHostCreated(param.thisObject as? Activity) }) count++

        val starterName = qmPackage.appStarterActivityClass?.name
            ?: hookInfo.appStarterActivity.clazz.name
        if (starterName.isNotEmpty()) {
            val onActivityResult = host.methodOf(
                appStarter,
                method {
                    name = "onActivityResult"
                    paramTypes = arrayOf("int", "int", "android.content.Intent")
                },
            )
            if (host.hookAfter(onActivityResult) { param ->
                    settingPack.onActivityResult(
                        param.args.getOrNull(0) as? Int ?: 0,
                        param.args.getOrNull(1) as? Int ?: 0,
                        param.args.getOrNull(2) as? Intent,
                    )
                }
            ) count++

            val onPermission = host.methodOf(
                appStarter,
                method {
                    name = "onRequestPermissionsResult"
                    paramTypes = arrayOf("int", "[Ljava.lang.String;", "[I")
                },
            )
            if (host.hookAfter(onPermission) { param ->
                    settingPack.onRequestPermissionsResult(
                        param.args.getOrNull(0) as? Int ?: 0,
                        param.args.getOrNull(1) as? Array<String> ?: emptyArray(),
                        param.args.getOrNull(2) as? IntArray ?: IntArray(0),
                    )
                }
            ) count++
        }

        val uiModeOwner = hookInfo.uiModeManager.clazz.from(classLoader)
        if (host.replace(host.methodOf(uiModeOwner, hookInfo.uiModeManager.isThemeForbid)) { false }) count++
        return count
    }

    private fun onHostCreated(activity: Activity?) {
        if (activity == null) return
        activity.addModuleAssets()
        settingPack.activity = activity
        settingPack.checkUpdate(dialog = false)
        if (sPrefs.getBoolean("daily_sign_in", false)) {
            handler.post(8000L) { mainScope.launch(Dispatchers.IO) { dailySignIn() } }
        }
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

    private fun hookSettingView(host: HostApi): Int {
        var count = 0
        val owner = hookInfo.settingView.clazz.from(classLoader)
        val setSetting = host.methodOf(owner, hookInfo.settingView.setSetting)
        if (host.hookAfter(setSetting) { param -> decorateSettingRow(param.thisObject as? ViewGroup) }) count++

        if (hookInfo.settingView.setLastClickTime.name.isNotEmpty()) {
            val setLastClickTime = host.methodOf(owner, hookInfo.settingView.setLastClickTime)
            if (host.hookBefore(setLastClickTime) { param -> param.args[1] = 0L }) count++
        }
        return count
    }

    private fun decorateSettingRow(viewGroup: ViewGroup?) {
        if (viewGroup == null) return
        settingViewTextFields.forEach { name ->
            (viewGroup.getObjectFieldOrNull(name) as? TextView)?.isSingleLine = false
        }
        val typeField = hookInfo.setting.type
        if (typeField.name.isEmpty()) return
        runCatchingOrNull {
            if (viewGroup.getIntField(typeField.name) == Setting.Type.DIVIDER.key) return
            (viewGroup.layoutParams as? RelativeLayout.LayoutParams)?.apply {
                height = RelativeLayout.LayoutParams.WRAP_CONTENT
            }?.let { viewGroup.layoutParams = it }
            if (viewGroup.minimumHeight == 50.dp) viewGroup.setPadding(0, 6.dp, 0, 6.dp)
        }
    }

    // ------------------------------------------------------------------ 「更多」入口

    private fun installSettingsEntry(host: HostApi): Int {
        val drawerPack = hookInfo.setting.drawerSettingPack
        val drawerClass = drawerPack.clazz.name.from(classLoader) ?: run {
            Log.w("设置入口：未定位到「更多」设置包")
            return 0
        }

        fun injectDrawerEntry(target: Any?) {
            if (target == null || target.javaClass != drawerClass) return
            runCatching { injectEntry(target) }
                .onFailure { Log.e("设置入口：注入失败 ${it.message}"); Log.e(it) }
        }

        var count = 0
        if (drawerPack.refresh.name.isNotEmpty()) {
            val drawerOwner = drawerClass
            val refresh = host.methodOf(drawerOwner, drawerPack.refresh)
            if (host.hookAfter(refresh) { param -> injectDrawerEntry(param.thisObject) }) count++
        }

        // 首次读取有时早于刷新。共用方法的兜底也只处理「更多」包。
        val basePackClass = hookInfo.setting.baseSettingPack.clazz.name.ifEmpty {
            "com.tencent.qqmusic.fragment.morefeatures.settings.base.BaseSettingPackage"
        }
        basePackClass.from(classLoader)?.declaredMethods?.firstOrNull {
            it.parameterTypes.isEmpty() && List::class.java.isAssignableFrom(it.returnType)
        }?.let { getSettings ->
            if (host.hookAfter(getSettings) { param -> injectDrawerEntry(param.thisObject) }) count++
        }
        return count
    }

    private fun hideDrawerShortcuts(host: HostApi): Int {
        val hiddenTitles = purifyMoreItems.filter { it.startsWith("top:") }
            .map { it.removePrefix("top:") }.toSet()
        if (hiddenTitles.isEmpty()) return 0

        val hiddenViews = java.util.WeakHashMap<View, Int>()
        val owner = host.clazz(ClassLocator(CLS_TOP_ENTRANCE, "「更多」顶部快捷入口")) ?: return 0
        val setData = host.methodOf(
            owner,
            method {
                name = "setData"
                paramTypes = arrayOf("java.util.List")
            },
        )
        return if (host.hookBefore(setData) { param ->
                val view = param.thisObject as? View ?: return@hookBefore
                val entries = param.args.getOrNull(0) as? List<*> ?: return@hookBefore
                val visible = entries.filterNot { entry ->
                    entry?.getObjectFieldOrNull("title") as? String in hiddenTitles
                }
                if (visible.size != entries.size) param.args[0] = visible
                if (entries.isNotEmpty() && visible.isEmpty()) {
                    hiddenViews.putIfAbsent(view, view.visibility)
                    view.visibility = View.GONE
                } else if (visible.isNotEmpty()) {
                    hiddenViews.remove(view)?.let { view.visibility = it }
                }
            }
        ) 1 else 0
    }

    private fun injectEntry(target: Any) {
        // settings 字段通常声明在 BaseSettingPackage 上，必须沿继承链找（declaredFields 只看本类）
        val settingsField = RobustReflection.fieldOrNull(target, "settings")
            ?: run {
                Log.step("设置入口：宿主包里没有 settings 字段")
                return
            }
        @Suppress("UNCHECKED_CAST")
        val settings = runCatching { settingsField.get(target) as? MutableList<Any?> }.getOrNull()
            ?: return

        val entryTitle = string(R.string.app_name)
        val changed = settings.removeAll { entry ->
            val title = entry?.getObjectFieldOrNull("titleText") as? String
            title != entryTitle && when (title) {
                "未成年模式" -> "青少年模式" in purifyMoreItems
                "铃声专区" -> "百变彩铃" in purifyMoreItems
                else -> title in purifyMoreItems
            }
        }
        val exists = settings.any { it?.getObjectFieldOrNull("titleText") == entryTitle }
        if (exists) {
            if (changed) notifyDrawerChanged(target)
            return
        }

        val entry = Setting.button(
            title = entryTitle,
            summary = string(R.string.module_entry_summary),
            rightDesc = null,
        ) { openModuleSettings() }.toHostSetting() ?: run {
            Log.w("设置入口：构造宿主 Setting 失败（builder 方法不可用）")
            return
        }

        val index = if (settings.isEmpty()) 0 else 1.coerceAtMost(settings.size)
        settings.add(index, entry)
        Log.done("设置入口：已插入「$entryTitle」（当前 ${settings.size} 条）")
        notifyDrawerChanged(target)
    }

    private fun notifyDrawerChanged(target: Any) {
        handler.post {
            runCatching { target.callMethod("notifyEvent", 0) }
                .onFailure { Log.step("设置入口：触发刷新失败 ${it.message}") }
        }
    }

    private fun hookKolEntry(host: HostApi): Int {
        if (!purifyMoreItems.contains("创作者中心")) return 0
        val pack = hookInfo.setting.drawerSettingPack
        if (pack.initKolEnter.name.isEmpty()) return 0
        val owner = pack.clazz.from(classLoader)
        return if (host.replace(host.methodOf(owner, pack.initKolEnter)) { null }) 1 else 0
    }

    // ------------------------------------------------------------------ 红点

    private fun hookRedDots(host: HostApi): Int {
        if (!purifyRedDots) return 0
        var count = 0

        if (hookInfo.personalEntryView.update.name.isNotEmpty()) {
            val owner = hookInfo.personalEntryView.clazz.from(classLoader)
            if (host.hookAfter(host.methodOf(owner, hookInfo.personalEntryView.update)) { param ->
                    runCatchingOrNull {
                        (param.thisObject.getObjectFieldOrNull(hookInfo.personalEntryView.rightDescView.name) as? TextView)
                            ?.text = ""
                        (param.thisObject.getObjectFieldOrNull(hookInfo.personalEntryView.redDotView.name) as? View)
                            ?.visibility = View.GONE
                    }
                }
            ) count++
        }

        if (hookInfo.settingFragment.settingList.name.isNotEmpty()) {
            val owner = hookInfo.settingFragment.clazz.from(classLoader)
            if (host.hookBefore(host.methodOf(owner, hookInfo.settingFragment.resume)) { param ->
                    runCatchingOrNull {
                        (param.thisObject.getObjectFieldOrNull(hookInfo.settingFragment.settingList.name) as? List<*>)
                            ?.forEach { entry -> entry?.setObjectField(hookInfo.setting.redDotListener.name, null) }
                    }
                }
            ) count++
        }
        return count
    }

    // ------------------------------------------------------------------ 打开设置面板

    private fun openModuleSettings() {
        val activity = HookEnv.currentActivity ?: (currentApplication() as? Activity)
        if (activity == null) {
            BannerTips.error(R.string.jump_failed)
            return
        }
        // 首选：Q音 原生设置页（BaseRecyclerSettingFragment 动态子类）
        if (NativeSettingsPage.openInHost(activity, hookInfo.appStarterActivity.addSecondFragment)) return
        // 兜底：自绘 Dialog（宿主框架类缺失时用）
        if (!ModuleSettingsDialog.show(activity)) {
            BannerTips.error(R.string.jump_failed)
        }
    }

    // ------------------------------------------------------------------ 签到

    @Synchronized
    private fun vipStationSignIn() {
        if (!isLogin()) {
            Log.i("会员星动福利站：宿主登录状态尚未就绪")
            return
        }
        val account = uin()
        if (account.isBlank() || account == "0") {
            Log.i("会员星动福利站：未取得登录账号")
            return
        }
        val date = Calendar.getInstance(TimeZone.getTimeZone("Asia/Shanghai"))
        val month = date.get(Calendar.YEAR) * 100 + date.get(Calendar.MONTH) + 1
        val day = date.get(Calendar.DAY_OF_MONTH)
        val dateKey = "$month-$day"
        val recordKey = "${account}_vip_station_sign_in_record"
        if (sCaches.getString(recordKey, null) == dateKey) return

        fun request(method: String, params: Map<String, Any> = emptyMap()): org.json.JSONObject? {
            val response = webJsonPost(
                "https://u6.y.qq.com/cgi-bin/musics.fcg",
                "music.vipcgi.RenewalPlaySignInCgi", method, params,
            )?.toJSONObject()?.optJSONObject("req_0") ?: return null
            val code = response.optInt("code", -1)
            if (code != 0) {
                Log.w("会员星动福利站：$method 返回 $code")
                return null
            }
            return response.optJSONObject("data")
        }

        fun todayStatus(): Int? {
            val days = request("GetMonthSignInData", mapOf("month" to month))
                ?.optJSONArray("days") ?: return null
            return (0 until days.length()).asSequence()
                .mapNotNull { days.optJSONObject(it) }
                .firstOrNull { it.optInt("day") == day }
                ?.optInt("signInStatus", -1)
        }

        runCatching {
            when (todayStatus()) {
                2 -> Log.i("会员星动福利站：今日已签到")
                1 -> {
                    if (!isLogin() || uin() != account) return
                    request("RenewalPlaySignIn") ?: return
                    if (todayStatus() != 2) {
                        Log.w("会员星动福利站：签到后未确认今日状态")
                        return
                    }
                    handler.post { BannerTips.success(R.string.vip_station_sign_in_success) }
                    Log.done("会员星动福利站：今日签到成功")
                }

                else -> {
                    Log.w("会员星动福利站：未能确认今日签到状态")
                    return
                }
            }
            sCaches.edit { putString(recordKey, dateKey) }
        }.onFailure { Log.w("会员星动福利站：签到检查失败（${it.javaClass.simpleName}）") }
    }

    private fun dailySignIn(check: Boolean = true) {
        val recordKey = "${uin()}_daily_sign_in_record"
        if (!isLogin() || sCaches.getString(recordKey, null) == todayFormat) return
        runCatching {
            webJsonPost(
                "https://u.y.qq.com/cgi-bin/musics.fcg?_webcgikey=doSignIn",
                "music.actCenter.DaysignactSvr",
                "doSignIn",
                mapOf("date" to ""),
            )
        }.onFailure {
            Log.e(it)
        }.onSuccess { json ->
            val response = json?.runCatchingOrNull { toJSONObject() } ?: return
            val code = response.optJSONObject("req_0")?.optJSONObject("data")?.optInt("code")
                ?: return
            if (code == 0) {
                if (check) {
                    runCatching {
                        webHtmlGet("https://i.y.qq.com/n2/m/client/day_sign/index.html")
                    }.onFailure {
                        Log.e(it)
                    }.onSuccess {
                        dailySignIn(false)
                    }
                } else {
                    sCaches.edit { putString(recordKey, todayFormat) }
                    BannerTips.success(R.string.daily_sign_in_success)
                }
            } else if (code == 2) {
                sCaches.edit { putString(recordKey, todayFormat) }
            }
        }
    }
}