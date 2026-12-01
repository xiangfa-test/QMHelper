package me.kofua.qmhelper.hook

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

    private val switchHit = AtomicBoolean(false)
    private val styleHit = AtomicBoolean(false)
    private val sceneHit = AtomicBoolean(false)

    override fun install(host: HostApi): AdapterResult {
        val prefs = sPrefs
        var installed = 0

        if (host.hookBefore(QmLocators.musicPetEnabled) {
                if (!prefs.getBoolean("hide_music_pet", true)) return@hookBefore
                if (switchHit.compareAndSet(false, true)) Log.w("音乐宠物：播放页宠物开关已按隐藏处理")
                it.result = false
            }
        ) installed++
        if (host.hookBefore(QmLocators.playerStyleSupportsPet) {
                if (!prefs.getBoolean("hide_music_pet", true)) return@hookBefore
                if (styleHit.compareAndSet(false, true)) Log.w("音乐宠物：当前播放样式按不支持宠物处理")
                it.result = false
            }
        ) installed++
        if (host.hookBefore(QmLocators.musicPetSceneState) {
                if (!prefs.getBoolean("hide_music_pet", true)) return@hookBefore
                if (sceneHit.compareAndSet(false, true)) Log.w("音乐宠物：3D 场景已按无宠物状态处理")
                it.result = null
            }
        ) installed++
        if (installed == 0) return AdapterResult.failed("播放页音乐宠物锚点全部未命中")
        Log.done("音乐宠物：已接管播放页宠物开关（$installed 处）")
        return AdapterResult.ok(installed)
    }
}