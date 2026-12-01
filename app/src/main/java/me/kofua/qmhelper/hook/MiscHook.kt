package me.kofua.qmhelper.hook

import me.kofua.qmhelper.data.StorageVolume.Companion.toMockVolume
import me.kofua.qmhelper.data.StorageVolume.Companion.toRealVolume
import me.kofua.qmhelper.from
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.runCatchingOrNull
import me.kofua.qmhelper.utils.sPrefs
import me.kofua.qmhelper.utils.toValidFatFilename

/**
 * 杂项：下载文件名修正、强制允许存到扩展 SD 卡。
 *
 * 两个子功能各自有开关，分别计数；都不开时整体 SKIPPED，不会被误判成失效。
 */
object MiscHook : HostFeatureHook("MiscHook") {

    private const val KEY_FILENAME = "fix_song_filename"
    private const val KEY_SDCARD = "allow_save_to_sdcard_extern"

    /** 下载文件名上限（宿主原本是 60 字符，这里放宽到 250 字节）。 */
    private const val MAX_NAME_BYTES = 250

    override fun install(host: HostApi): AdapterResult {
        val fixFilename = sPrefs.getBoolean(KEY_FILENAME, false)
        val allowSdCard = sPrefs.getBoolean(KEY_SDCARD, false)
        if (!fixFilename && !allowSdCard) return AdapterResult.skipped()

        var installed = 0

        if (fixFilename) {
            val owner = hookInfo.fileUtils.clazz.from(classLoader)
            val method = host.methodOf(owner, hookInfo.fileUtils.toValidFilename)
            if (host.hookBefore(method) { param ->
                    val name = param.args.getOrNull(0) as? String
                    var extra = param.args.getOrNull(1) as? String
                    val ext = param.args.getOrNull(2) as? String
                    extra = if (extra.orEmpty().startsWith(" [mqms")) "" else extra
                    param.result = (name + extra + ext).toValidFatFilename(MAX_NAME_BYTES)
                }
            ) installed++
        }

        if (allowSdCard) {
            val owner = hookInfo.storageUtils.clazz.from(classLoader)
            val method = host.methodOf(owner, hookInfo.storageUtils.getVolumes)
            if (host.hookAfter(method) { param -> forceRemovableOff(param) }) installed++
        }

        if (installed > 0) Log.done("杂项：已接管 $installed 处")
        return AdapterResult.ok(installed)
    }

    /** 把可移除卷伪装成不可移除，宿主就不会拒绝写到扩展 SD 卡。 */
    private fun forceRemovableOff(param: me.kofua.qmhelper.utils.MethodHookParam) {
        val volumes = param.result as? Set<*> ?: return
        val newVolumes = hashSetOf<Any>()
        var changed = false
        runCatchingOrNull {
            for (v in volumes) {
                val mockVolume = v?.toMockVolume() ?: break
                if (!mockVolume.removable) {
                    newVolumes.add(v!!)
                } else {
                    mockVolume.copy(removable = false).toRealVolume()?.let {
                        changed = true
                        newVolumes.add(it)
                    }
                }
            }
        }
        if (changed) param.result = newVolumes
    }
}