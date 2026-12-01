package me.kofua.qmhelper.hook

import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.host.MethodLocator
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

    private const val CLS_PET = "com.tencent.qqmusic.business.musicpet.x"
    private const val CLS_PLAYER_STYLE =
        "com.tencent.qqmusic.business.playernew.interactor.playerstyle.d5"
    private const val CLS_STYLE_ENUM =
        "com.tencent.qqmusic.business.playernew.interactor.playerstyle.PlayerStyle"
    private const val CLS_3D_MODEL =
        "com.tencent.qqmusic.business.playernew.view.playersong.tme3dplayer.Tme3dPlayerViewModel"

    private val switchHit = AtomicBoolean(false)
    private val styleHit = AtomicBoolean(false)
    private val sceneHit = AtomicBoolean(false)

    override fun install(host: HostApi): AdapterResult {
        if (!sPrefs.getBoolean("hide_music_pet", true)) return AdapterResult.skipped()

        var installed = 0

        // 播放页宠物总开关。
        if (host.replace(
                MethodLocator(CLS_PET, "r0", emptyList(), "播放页宠物显示开关"),
            ) {
                if (switchHit.compareAndSet(false, true)) Log.w("音乐宠物：播放页宠物开关已按隐藏处理")
                false
            }
        ) installed++

        // 播放样式判定。
        if (host.replace(
                MethodLocator(CLS_PLAYER_STYLE, "Z0", listOf(CLS_STYLE_ENUM), "播放样式是否支持宠物"),
            ) {
                if (styleHit.compareAndSet(false, true)) Log.w("音乐宠物：当前播放样式按不支持宠物处理")
                false
            }
        ) installed++

        // 3D 场景宠物状态。
        if (host.replace(
                MethodLocator(CLS_3D_MODEL, "j7", emptyList(), "3D 场景宠物状态序号"),
            ) {
                if (sceneHit.compareAndSet(false, true)) Log.w("音乐宠物：3D 场景已按无宠物状态处理")
                null
            }
        ) installed++

        if (installed == 0) return AdapterResult.failed("播放页音乐宠物锚点全部未命中")
        Log.done("音乐宠物：已屏蔽播放页宠物动画（$installed 处）")
        return AdapterResult.ok(installed)
    }
}