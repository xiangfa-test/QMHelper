package me.kofua.qmhelper.hook

import android.view.View
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.sPrefs

object PlayerTopEntrancesHook : BaseHook("PlayerTopEntrancesHook") {
    private val prefs by lazy { sPrefs }

    const val PREF_HIDE_EARNING = "hide_player_earning_entry"
    const val PREF_HIDE_SKIN = "hide_player_skin_entry"

    fun supportsEarning() = hookInfo.featureMethods.containsKey(FeatureMethod.PLAYER_EARNING)

    fun supportsSkin() = hookInfo.featureMethods.containsKey(FeatureMethod.PLAYER_SKIN_VIEW)

    override fun install(host: HostApi) {
        if (!supportsEarning() && !supportsSkin()) return
        // 只拦赚钱分支，共用容器里的其他入口保持由宿主处理。
        host.hookBefore(host.featureMethod(FeatureMethod.PLAYER_EARNING)) {
            if (prefs.getBoolean(PREF_HIDE_EARNING, false)) it.result = false
        }
        hideSkinEntrance(host)
    }

    private fun hideSkinEntrance(host: HostApi) {
        val entry = host.featureMethod(FeatureMethod.PLAYER_SKIN_VIEW) ?: return
        val animation = host.featureMethod(FeatureMethod.PLAYER_SKIN_GUIDE)
        listOf(FeatureMethod.PLAYER_SKIN_BIND, FeatureMethod.PLAYER_SKIN_UPDATE).forEach { update ->
            host.hookAfter(host.featureMethod(update)) { param ->
                if (!prefs.getBoolean(PREF_HIDE_SKIN, false)) return@hookAfter
                val delegate = param.thisObject ?: return@hookAfter
                val icon = entry.invoke(delegate) as? View
                icon?.visibility = View.GONE
                val animationView = animation?.invoke(delegate) as? View
                animationView?.visibility = View.GONE
                if (me.kofua.qmhelper.utils.ModuleDiagnostics.isRecording()) {
                    if (icon == null) me.kofua.qmhelper.utils.ModuleDiagnostics.state("playerSkin", me.kofua.qmhelper.utils.RuntimeState.UNEXPECTED)
                    else me.kofua.qmhelper.utils.ModuleDiagnostics.checkHidden("playerSkin", icon)
                    if (animationView != null) me.kofua.qmhelper.utils.ModuleDiagnostics.checkHidden("playerSkinAnimation", animationView)
                }
            }
        }
    }
}
