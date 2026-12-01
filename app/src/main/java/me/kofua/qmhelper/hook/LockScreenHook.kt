package me.kofua.qmhelper.hook

import android.content.Context
import android.content.SharedPreferences
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.currentContext
import me.kofua.qmhelper.utils.edit
import me.kofua.qmhelper.utils.sPrefs
import java.io.File

/**
 * 强制保持「锁屏图片设置 → 使用QQ音乐锁屏」为关闭。
 *
 * 宿主的开关存在 `qqmusicplayer` 偏好文件的 `enableLockScreen` 键里（默认 true）：
 * 拦掉写入就存不下「开启」，拦掉读取就让开关和锁屏逻辑一律拿到 false。
 *
 * 锚点统一在 [QmLocators] 里，这里只写「拦到之后干什么」。
 */
object LockScreenHook : HostFeatureHook("LockScreenHook") {

    /** 模块设置面板里的开关 key。 */
    private const val KEY_MODULE_SWITCH = "disable_lock_screen"

    private var loggedBlockedWrite = false

    /** 是否允许写宿主偏好；子进程里关掉，避免整份文件回写覆盖主进程的改动。 */
    private var writePrefs = true

    override fun install(host: HostApi): AdapterResult {
        if (!sPrefs.getBoolean(KEY_MODULE_SWITCH, true)) {
            Log.step("锁屏图片：模块开关已关闭，不干预")
            return AdapterResult.skipped()
        }
        // 先复位再装钩子，否则下面那条读取闸门会短路掉复位时的取值。
        if (writePrefs) resetStoredSwitch()

        var installed = 0
        if (host.hookBefore(QmLocators.sharedPrefsPutBoolean) { param ->
                if (param.args.getOrNull(0) != QmLocators.PREF_LOCK_SCREEN_ENABLE) return@hookBefore
                if (param.args.getOrNull(1) != true) return@hookBefore
                if (!isHostPrefs(param.thisObject)) return@hookBefore
                param.args[1] = false
                if (!loggedBlockedWrite) {
                    loggedBlockedWrite = true
                    Log.step("锁屏图片：拦下一次「开启」写入")
                }
            }
        ) installed++

        if (host.hookBefore(QmLocators.sharedPrefsGetBoolean) { param ->
                if (param.args.getOrNull(0) != QmLocators.PREF_LOCK_SCREEN_ENABLE) return@hookBefore
                if (!isHostPrefs(param.thisObject)) return@hookBefore
                param.result = false
            }
        ) installed++

        if (installed > 0) Log.done("锁屏图片：已接管 enableLockScreen")
        return AdapterResult.ok(installed)
    }

    /** 子进程入口：不写 prefs，避免整份文件回写覆盖主进程的改动。 */
    fun hookInChildProcess() {
        writePrefs = false
        install(HostApi(classLoader))
    }

    /** 把已存的「开启」状态改回关闭。 */
    private fun resetStoredSwitch() {
        try {
            val prefs = hostPrefs()
            if (prefs.getBoolean(QmLocators.PREF_LOCK_SCREEN_ENABLE, false) ||
                !prefs.contains(QmLocators.PREF_LOCK_SCREEN_ENABLE)
            ) {
                prefs.edit { putBoolean(QmLocators.PREF_LOCK_SCREEN_ENABLE, false) }
                Log.done("锁屏图片：enableLockScreen 已复位为 false")
            }
        } catch (t: Throwable) {
            Log.w("锁屏图片：复位开关失败 ${t.message}")
        }
    }

    private fun hostPrefs(): SharedPreferences =
        currentContext.getSharedPreferences(QmLocators.PREF_LOCK_SCREEN_FILE, Context.MODE_MULTI_PROCESS)

    /**
     * 判断对象是否属于 `qqmusicplayer` 这份偏好。
     *
     * prefs 实例和它的 Editor 内部类身上都带一个 `File` 字段或指向对方的合成字段，
     * 顺着找几层拿到文件名再比，避免写死字段名。
     */
    private fun isHostPrefs(target: Any?): Boolean {
        var current: Any? = target
        repeat(3) {
            val obj = current ?: return false
            val file = try {
                obj.javaClass.declaredFields
                    .firstOrNull { it.type == File::class.java }
                    ?.apply { isAccessible = true }
                    ?.get(obj) as? File
            } catch (_: Throwable) {
                null
            }
            file?.let { return it.name == "${QmLocators.PREF_LOCK_SCREEN_FILE}.xml" }
            current = try {
                obj.javaClass.declaredFields
                    .firstOrNull { it.type.name == "android.app.SharedPreferencesImpl" }
                    ?.apply { isAccessible = true }
                    ?.get(obj)
            } catch (_: Throwable) {
                null
            }
        }
        return false
    }
}