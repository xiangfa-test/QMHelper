package me.kofua.qmhelper.hook

import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.data.StorageVolume.Companion.toMockVolume
import me.kofua.qmhelper.data.StorageVolume.Companion.toRealVolume
import me.kofua.qmhelper.from
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.hookAround
import me.kofua.qmhelper.utils.runCatchingOrNull
import me.kofua.qmhelper.utils.sPrefs
import me.kofua.qmhelper.utils.toValidFatFilename

/** 下载文件名修正与扩展 SD 卡选项。 */
object MiscHook : HostFeatureHook("MiscHook") {

    const val PREF_FIX_FILENAME = "fix_song_filename"
    var supportsFilename = false
        private set
    private const val KEY_SDCARD = "allow_save_to_sdcard_extern"

    /** 下载文件名上限（宿主原本是 60 字符，这里放宽到 250 字节）。 */
    private const val MAX_NAME_BYTES = 250

    override fun install(host: HostApi): AdapterResult {
        val prefs = sPrefs
        var installed = 0
        supportsFilename = hookSongFilename(host, prefs)
        if (supportsFilename) installed++

        val storageOwner = hookInfo.storageUtils.clazz.from(classLoader)
        if (host.hookAfter(host.methodOf(storageOwner, hookInfo.storageUtils.getVolumes)) { param ->
                if (prefs.getBoolean(KEY_SDCARD, false)) forceRemovableOff(param)
            }
        ) installed++
        if (installed > 0) Log.done("杂项：已接管 $installed 处")
        return AdapterResult.ok(installed)
    }

    private fun hookSongFilename(host: HostApi, prefs: android.content.SharedPreferences): Boolean {
        val formatter = host.featureMethod(FeatureMethod.DOWNLOAD_FILENAME_FORMAT) ?: return false
        val entry = host.featureMethod(FeatureMethod.DOWNLOAD_SONG_NAME) ?: return false
        val formattingSong = ThreadLocal<Boolean>()
        if (!host.hookBefore(formatter) { param ->
                if (formattingSong.get() != true) return@hookBefore
                val name = param.args[0] as? String ?: return@hookBefore
                val extra = (param.args[1] as? String).orEmpty().takeUnless { it.startsWith(" [mqms") }.orEmpty()
                val extension = (param.args[2] as? String).orEmpty()
                param.result = (name + extra + extension).toValidFatFilename(MAX_NAME_BYTES)
            }
        ) return false

        // The host also uses the formatter for ringtones. Scope the change to song downloads.
        val handle = entry.hookAround { chain ->
            if (!prefs.getBoolean(PREF_FIX_FILENAME, false) || formattingSong.get() == true) {
                chain.proceed()
            } else {
                formattingSong.set(true)
                try {
                    chain.proceed()
                } finally {
                    formattingSong.remove()
                }
            }
        }
        if (handle != null) Log.done("下载文件名：已接管歌曲下载命名")
        return handle != null
    }

    /** 把可移除卷伪装成不可移除，宿主就不会拒绝写到扩展 SD 卡。 */
    private fun forceRemovableOff(param: me.kofua.qmhelper.utils.HookCall) {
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