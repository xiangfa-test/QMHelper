package me.kofua.qmhelper.hook

import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 播放页的音乐宠物：领养入口、H5 动画和 3D 场景里的宠物模型。
 *
 * 三段锚点互相独立：
 * - 宠物总开关：宿主自己按「用户关掉了播放页宠物」处理，走它的隐藏分支；
 * - 播放样式判定：初始化阶段就不认定当前样式支持宠物，H5 容器不会建；
 * - 3D 状态序号：没有宠物状态，3D 场景不挂宠物模型。
 *
 * 任何一段没命中只影响它自己。「首次命中」打一条日志，用来确认播放页真的问过这些判定。
 */
object MusicPetHook : HostFeatureHook("MusicPetHook") {

    const val PREF_HIDE_MUSIC_PET = "hide_music_pet"
    const val DEFAULT_HIDE_MUSIC_PET = true

    private val hiddenLogged = AtomicBoolean(false)

    override fun install(host: HostApi): AdapterResult {
        val prefs = sPrefs
        val installed = listOf(
            FeatureMethod.PET_ENABLED to false,
            FeatureMethod.PET_STYLE to false,
            FeatureMethod.PET_SCENE to null,
        ).count { (locator, hiddenResult) ->
            host.hookBefore(host.featureMethod(locator)) {
                if (!prefs.getBoolean(PREF_HIDE_MUSIC_PET, DEFAULT_HIDE_MUSIC_PET)) return@hookBefore
                it.result = hiddenResult
                if (hiddenLogged.compareAndSet(false, true)) Log.i("播放页净化：已隐藏音乐宠物")
            }
        }
        if (installed == 0) return AdapterResult.failed("播放页音乐宠物锚点全部未命中")
        return AdapterResult.ok(installed)
    }
}
