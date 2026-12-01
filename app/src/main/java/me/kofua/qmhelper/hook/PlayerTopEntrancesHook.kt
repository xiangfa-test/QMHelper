package me.kofua.qmhelper.hook

import android.view.View
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.utils.sPrefs

object PlayerTopEntrancesHook : HostFeatureHook("PlayerTopEntrancesHook") {
    const val PREF_HIDE_EARNING = "hide_player_earning_entry"
    const val PREF_HIDE_SKIN = "hide_player_skin_entry"

    fun isSupported() = HostProfile.hostVersionCode == QmLocators.PLAYER_TOP_ENTRANCES_HOST_VERSION

    override fun install(host: HostApi): AdapterResult {
        if (!isSupported()) return AdapterResult.skipped()
        val hideEarning = sPrefs.getBoolean(PREF_HIDE_EARNING, false)
        val hideSkin = sPrefs.getBoolean(PREF_HIDE_SKIN, false)
        if (!hideEarning && !hideSkin) return AdapterResult.skipped()

        var installed = 0
        // L5 只处理 EARNING_MODE，共用容器里的听歌计时等入口由其他分支处理。
        if (hideEarning && host.replace(QmLocators.playerEarningEntrance) { false }) installed++
        if (hideSkin) installed += hideSkinEntrance(host)
        return AdapterResult.ok(installed)
    }

    private fun hideSkinEntrance(host: HostApi): Int {
        val entry = host.method(QmLocators.playerSkinView) ?: return 0
        val animation = host.method(QmLocators.playerSkinGuide)
        return QmLocators.playerSkinUpdates.count { update ->
            host.hookAfter(update) { param ->
                val delegate = param.thisObject ?: return@hookAfter
                (entry.invoke(delegate) as? View)?.visibility = View.GONE
                (animation?.invoke(delegate) as? View)?.visibility = View.GONE
            }
        }
    }
}
