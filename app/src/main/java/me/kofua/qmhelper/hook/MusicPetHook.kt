package me.kofua.qmhelper.hook

import me.kofua.qmhelper.utils.ModuleDiagnostics
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs
import java.util.concurrent.atomic.AtomicBoolean

/** 隐藏播放页音乐宠物：分别接管宠物总开关、播放样式判定和 3D 状态序号，三段互不影响。 */
object MusicPetHook : BaseHook("MusicPetHook") {

    const val PREF_HIDE_MUSIC_PET = "hide_music_pet"
    const val DEFAULT_HIDE_MUSIC_PET = true

    private val hiddenLogged = AtomicBoolean(false)

    override fun install(host: HostApi) {
        val prefs = sPrefs
        val installed = listOf(
            FeatureMethod.PET_ENABLED to false,
            FeatureMethod.PET_STYLE to false,
            FeatureMethod.PET_SCENE to null,
        ).count { (locator, hiddenResult) ->
            host.hookBefore(host.featureMethod(locator)) {
                val hide = prefs.getBoolean(PREF_HIDE_MUSIC_PET, DEFAULT_HIDE_MUSIC_PET)
                if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.result("pet:$locator", if (hide) "BLOCKED" else "DISABLED")
                if (!hide) return@hookBefore
                it.result = hiddenResult
                if (hiddenLogged.compareAndSet(false, true)) Log.i("播放页净化：已隐藏音乐宠物")
            }
        }
        if (installed == 0) return failed("播放页音乐宠物锚点全部未命中")
    }
}
