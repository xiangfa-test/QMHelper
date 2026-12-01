package me.kofua.qmhelper.hook

import android.view.View
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.utils.sPrefs

object PlayerTopEntrancesHook : HostFeatureHook("PlayerTopEntrancesHook") {
    private val prefs by lazy { sPrefs }

    const val PREF_HIDE_EARNING = "hide_player_earning_entry"
    const val PREF_HIDE_SKIN = "hide_player_skin_entry"

    fun isSupported() = HostProfile.hostVersionCode == QmLocators.PLAYER_TOP_ENTRANCES_HOST_VERSION

    override fun install(host: HostApi): AdapterResult {
        if (!isSupported()) return AdapterResult.skipped()
        var installed = 0
        // 只拦赚钱分支，共用容器里的其他入口保持由宿主处理。
        if (host.hookBefore(QmLocators.playerEarningEntrance) {
                if (prefs.getBoolean(PREF_HIDE_EARNING, false)) it.result = false
            }
        ) installed++
        installed += hideSkinEntrance(host)
        return AdapterResult.ok(installed)
    }

    private fun hideSkinEntrance(host: HostApi): Int {
        val entry = host.method(QmLocators.playerSkinView) ?: return 0
        val animation = host.method(QmLocators.playerSkinGuide)
        return QmLocators.playerSkinUpdates.count { update ->
            host.hookAfter(update) { param ->
                if (!prefs.getBoolean(PREF_HIDE_SKIN, false)) return@hookAfter
                val delegate = param.thisObject ?: return@hookAfter
                (entry.invoke(delegate) as? View)?.visibility = View.GONE
                (animation?.invoke(delegate) as? View)?.visibility = View.GONE
            }
        }
    }
}
