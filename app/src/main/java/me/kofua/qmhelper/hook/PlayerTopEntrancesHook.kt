package me.kofua.qmhelper.hook

import android.view.View
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.host.MethodLocator
import me.kofua.qmhelper.utils.sPrefs

object PlayerTopEntrancesHook : HostFeatureHook("PlayerTopEntrancesHook") {
    override fun install(host: HostApi): AdapterResult {
        if (HostProfile.hostVersionCode != HostAnchors.TARGET_VERSION_CODE) return AdapterResult.skipped()
        val hideEarning = sPrefs.getBoolean("hide_player_earning_entry", false)
        val hideSkin = sPrefs.getBoolean("hide_player_skin_entry", false)
        if (!hideEarning && !hideSkin) return AdapterResult.skipped()

        var installed = 0
        // L5 只处理 EARNING_MODE，共用容器里的听歌计时等入口由其他分支处理。
        if (hideEarning && host.replace(earningEntrance) { false }) installed++
        if (hideSkin) installed += hideSkinEntrance(host)
        return AdapterResult.ok(installed)
    }

    private val earningEntrance = MethodLocator(
        "com.tencent.qqmusic.business.playernew.view.v4", "L5", listOf("int"), "播放页赚钱入口",
    )
    private fun hideSkinEntrance(host: HostApi): Int {
        val entry = host.method(skinView) ?: return 0
        val animation = host.method(skinGuide)
        return skinUpdates.count { update ->
            host.hookAfter(update) { param ->
                val delegate = param.thisObject ?: return@hookAfter
                (entry.invoke(delegate) as? View)?.visibility = View.GONE
                (animation?.invoke(delegate) as? View)?.visibility = View.GONE
            }
        }
    }

    private const val TOP_AREA = "com.tencent.qqmusic.business.playernew.view.do"
    private val skinView = MethodLocator(TOP_AREA, "w5", emptyList(), "播放页换肤图标容器")
    private val skinGuide = MethodLocator(TOP_AREA, "r5", emptyList(), "播放页换肤引导动画")
    private val skinUpdates = listOf(
        MethodLocator(TOP_AREA, "n4", emptyList(), "绑定播放页顶部控件"),
        MethodLocator(TOP_AREA, "Q7", emptyList(), "更新播放页换肤入口"),
    )
}
