package me.kofua.qmhelper.hook

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import me.kofua.qmhelper.R
import me.kofua.qmhelper.data.FeatureMethod.*
import me.kofua.qmhelper.host.*
import me.kofua.qmhelper.setting.HotfixGate
import me.kofua.qmhelper.setting.ModuleConsent
import me.kofua.qmhelper.setting.Setting
import me.kofua.qmhelper.setting.SettingsDiagnostics
import me.kofua.qmhelper.ui.ModuleSettingsDialog
import me.kofua.qmhelper.utils.*
import java.util.concurrent.atomic.AtomicBoolean

/** 小米音乐在同一个进程内切换客户端。每次干预前都按宿主当前的客户端判断。 */
internal object MiMusicHost {
    const val PACKAGE = "com.miui.player"
    private const val HELPER = "com.miui.player.app.ApplicationHelper"
    private const val MANAGER = "com.miui.player.client.MusicClientManager"
    private const val SETTINGS = "com.miui.player.client.ui.QQMusicSettingsFragmentDelegate"
    private val started = AtomicBoolean()
    @Volatile private var current: () -> Any? = { null }

    fun active(): Boolean = isLiteClient(runCatching(current).getOrNull()?.javaClass?.name)

    private var observesSwitches = false
    private lateinit var settingsEntry: HookResult

    fun canRestorePlaylist() = observesSwitches && HookReporter.lastResults.any {
        it.feature == LITE_PAUSE.name && it.installed > 0
    }

    private fun unavailable(name: String) {
        Log.w("QQMusicLite：无法定位 $name，保留原有行为")
    }

    fun attach(host: HostApi) {
        val helper = host.method(MethodLocator(HELPER, "instance")) ?: return unavailable("ApplicationHelper")
        val manager = host.method(MethodLocator(HELPER, "getMusicClientManager")) ?: return unavailable("getMusicClientManager")
        val client = host.method(MethodLocator(MANAGER, "getCurrentClient")) ?: return unavailable("getCurrentClient")
        current = { client.invoke(manager.invoke(helper.invoke(null))) }

        observesSwitches = host.hookAfter(MethodLocator(MANAGER, "setCurrentClientInternal", listOf("com.xiaomi.music.opensdk.MusicClient"))) {
            if (started.get() && !active()) {
                if (isMainThread()) LitePlaylist.restore() else handler.post { LitePlaylist.restore() }
                if (ModuleDiagnostics.isRecording()) {
                    ModuleDiagnostics.setEnabled(currentContext, false)
                }
            }
        }
        val entry = host.hookBefore(MethodLocator(LITE + "activity.MainActivity", "onCreate", listOf("android.os.Bundle"))) {
            val activity = it.thisObject as? Activity ?: return@hookBefore
            if (active()) initialize(activity)
        }
        val settingsInfo = MiLiteDiscovery.settingsEntry(host.classLoader ?: return unavailable("ClassLoader"))
        settingsEntry = LiteFeatureHook(liteSettingsTarget, settingsInfo).hook()
        if (settingsEntry.installed == 0) unavailable(liteSettingsTarget.method)
        // 保留旧版独立设置页。4.51 的日常入口在 NormalSettingFragment 的原生设置行。
        val panel = host.hookAfter(MethodLocator(SETTINGS, "onCreateView", listOf(
            "android.view.LayoutInflater", "android.view.ViewGroup", "android.os.Bundle",
        ))) { call ->
            if (!active()) return@hookAfter
            val root = call.result as? ScrollView ?: return@hookAfter
            val body = root.getChildAt(0) as? LinearLayout ?: return@hookAfter
            insertSettings(body, minOf(1, body.childCount))
        }
        if (!entry) unavailable("MainActivity.onCreate")
        if (!panel) unavailable("QQMusicSettingsFragmentDelegate.onCreateView")
        if (!observesSwitches) unavailable("setCurrentClientInternal")
    }

    fun bindGeneralSettings(view: View?) {
        val body = view as? LinearLayout
        if (body == null || body.orientation != LinearLayout.VERTICAL) {
            ModuleDiagnostics.result("liteSettings", "UNEXPECTED_CONTAINER", true)
            return
        }
        val rows = List(body.childCount) { index ->
            val child = body.getChildAt(index)
            if (child.javaClass.name != "com.miui.player.client.ui.QQSettingsItemLayout" || child.id == View.NO_ID) null
            else runCatching { child.resources.getResourceEntryName(child.id) }.getOrNull()
        }
        val index = liteSettingsIndex(rows)
        if (index == null) {
            ModuleDiagnostics.result("liteSettings", "MISSING_ROWS", true)
            return
        }
        insertSettings(body, index)
    }

    private fun insertSettings(body: LinearLayout, index: Int) {
        if (body.findViewWithTag<View>("qmhelper.lite") != null) return
        val activity = body.context.activity() ?: run {
            ModuleDiagnostics.result("liteSettings", "NO_ACTIVITY", true)
            return
        }
        initialize(activity)
        if (HookEnv.moduleResources == null) {
            ModuleDiagnostics.result("liteSettings", "NO_RESOURCES", true)
            return
        }
        val row = TextView(activity).apply {
            tag = "qmhelper.lite"
            text = string(R.string.lite_settings_title)
            textSize = 16f
            gravity = Gravity.CENTER_VERTICAL
            setPadding(18.dp, 0, 18.dp, 0)
            setOnClickListener {
                if (!active() || activity.isFinishing || activity.isDestroyed) return@setOnClickListener
                when {
                    HotfixGate.blocked -> HotfixGate.show(activity)
                    !started.get() -> ModuleConsent.showRequired(activity) {
                        if (active()) {
                            initialize(activity)
                            if (started.get()) settings(activity)
                        }
                    }
                    else -> settings(activity)
                }
            }
        }
        body.addView(row, index, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 50.dp))
        ModuleDiagnostics.result("liteSettings", "INSERTED")
    }

    private fun Context.activity(): Activity? {
        var context = this
        while (context is ContextWrapper) {
            if (context is Activity) return context
            context = context.baseContext
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun initialize(activity: Activity) {
        val app = activity.application
        HookEnv.appContext = app
        HookEnv.recordActivity(activity)
        if (HookEnv.moduleResources == null) HookEnv.moduleResources = HookEnv.loadModuleResources(app)
        if (!started.get()) {
            val dir = app.applicationInfo.dataDir
            if (!ModuleConsent.isAccepted(dir) || HotfixGate.load(dir)) return
        }
        if (sPrefs.getBoolean(ModuleDiagnostics.KEY, false) && !ModuleDiagnostics.isRecording()) {
            ModuleDiagnostics.setEnabled(app, true)
        }
        if (started.get()) return
        val pkg = app.packageManager.getPackageInfo(PACKAGE, 0)
        HostProfile.hostVersionCode = pkg.versionCode
        HostProfile.hostVersionName = pkg.versionName.orEmpty()
        HostProfile.targetVersionCode = 4510001
        val info = MiLiteDiscovery.load(app)
        if (!active() || !started.compareAndSet(false, true)) return
        val results = liteTargets.map {
            if (it.id == LITE_SETTINGS) settingsEntry else LiteFeatureHook(it, info).hook()
        }
        HookReporter.remember(results)
        if (ModuleDiagnostics.isRecording()) {
            results.forEach { ModuleDiagnostics.event("hookPlan", it.toLogLine(pkg.versionCode, HostProfile.targetVersionCode)) }
        }
        Log.i("QQMusicLite：" + HookReporter.counts())
    }

    private fun settings(activity: Activity) {
        val installed = HookReporter.lastResults.filter { it.installed > 0 }.map { it.feature }.toSet()
        ModuleSettingsDialog.showSubpage(activity, string(R.string.lite_settings_title)) {
            buildList {
                add(Setting.category("仅影响 QQ 音乐服务，修改后重新进入对应页面"))
                for (target in liteTargets) {
                    if (target.title.isEmpty()) continue
                    when (target.id) {
                        LITE_SPLASH -> add(Setting.category("启动与首页"))
                        LITE_MINE_BANNER -> add(Setting.category("我的与收藏"))
                        LITE_HOT_WORDS -> add(Setting.category("搜索"))
                        LITE_PLAYER_AD -> add(Setting.category("播放与引导"))
                        LITE_PLAYLIST -> add(Setting.category("歌单"))
                        else -> Unit
                    }
                    val playlist = target.id == LITE_PLAYLIST
                    val supported = target.id.name in installed && (!playlist || canRestorePlaylist())
                    val summary = if (playlist) "仅在歌单详情页请求同分辨率高刷，实际刷新率由系统决定，可能增加耗电。" else null
                    add(Setting.switch(target.key, target.title, summary, target.enabledByDefault).requiresHost(supported))
                }
                addAll(SettingsDiagnostics { activity }.liteSettings(liteTargets.associate { it.id.name to it.feature }))
                add(Setting.button("使用声明") { ModuleConsent.showAbout(activity) })
            }
        }
    }
}

internal fun isLiteClient(className: String?): Boolean = className == LITE + "api.QQMusicClient"

internal fun liteSettingsIndex(rows: List<String?>): Int? {
    val other = rows.indices.singleOrNull { rows[it] == "other_page" } ?: return null
    val switch = rows.indices.singleOrNull { rows[it] == "switch_client" } ?: return null
    return other.takeIf { it < switch }
}
