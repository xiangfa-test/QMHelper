package me.kofua.qmhelper.hook

import android.content.SharedPreferences
import me.kofua.qmhelper.data.FeatureMethod.NETWORK_NEVER_REMIND_CLICK
import me.kofua.qmhelper.data.FeatureMethod.NETWORK_PREFS_INSTANCE
import me.kofua.qmhelper.data.FeatureMethod.NETWORK_REMIND_OFF
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.NETWORK_REMINDER_KEY
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.ModuleDiagnostics
import me.kofua.qmhelper.utils.findFieldOrNull
import me.kofua.qmhelper.utils.handler
import me.kofua.qmhelper.utils.hookAround

/** 仅增强宿主“不再提醒”的保存，原监听器负责广播和续播。 */
object NetworkReminderHook : BaseHook("NetworkReminderHook") {
    override fun install(host: HostApi) {
        val click = host.featureMethod(NETWORK_NEVER_REMIND_CLICK) ?: return missing("不再提醒监听器")
        val instance = host.featureMethod(NETWORK_PREFS_INSTANCE) ?: return missing("播放设置实例")
        val getter = host.featureMethod(NETWORK_REMIND_OFF) ?: return missing("流量提醒读取方法")
        val field = hookInfo.networkReminderPrefs.ifEmpty { return missing("播放设置存储") }
        val prefs = getter.declaringClass.findFieldOrNull(field)
            ?: return missing("播放设置存储")
        val handle = click.hookAround { chain ->
            handleReminderClick(
                save = {
                    instance.invoke(null) // 初始化宿主自己的偏好代理，不缓存实例。
                    val store = prefs.get(null) as? SharedPreferences
                    store?.edit()?.putBoolean(NETWORK_REMINDER_KEY, true)?.commit() == true
                },
                original = { chain.proceed() },
                read = {
                    val owner = instance.invoke(null)
                    // 7858 的读取方法在存储未就绪时也会返回 true。
                    val store = prefs.get(null) as? SharedPreferences
                    if (store == null) null else getter.invoke(owner) == true && store.contains(NETWORK_REMINDER_KEY)
                },
                later = { check -> handler.postDelayed({ check() }, 1000L) },
                record = ::report,
            )
        }
        if (handle == null) {
            report("INSTALL_FAILED", true)
            return failed("流量提醒：监听器安装失败")
        }
        report("INSTALLED")
    }

    private fun missing(target: String) {
        HookReporter.noteMiss(HookStatus.METADATA_INCOMPLETE, "流量提醒：$target")
        report("NOT_FOUND", true)
    }

    private fun report(reason: String, failed: Boolean = false) {
        ModuleDiagnostics.result("networkReminder", reason, failed)
        if (failed) Log.w("流量提醒：$reason") else Log.i("流量提醒：$reason")
    }
}

// 不捕获或重试原回调。延时复查只读，避免覆盖用户在设置页重新开启提醒的操作。
internal fun handleReminderClick(
    save: () -> Boolean,
    original: () -> Any?,
    read: () -> Boolean?,
    later: (() -> Unit) -> Unit,
    record: (String, Boolean) -> Unit,
): Any? {
    fun report(reason: String, failed: Boolean) {
        runCatching { record(reason, failed) }
    }

    report("TRIGGERED", false)
    if (!runCatching(save).getOrDefault(false)) report("WRITE_FAILED", true)
    val result = original()
    val initial = runCatching(read).getOrNull()
    when (initial) {
        null -> report("READ_FAILED", true)
        false -> report("NOT_APPLIED", true)
        true -> report("APPLIED", false)
    }
    val verify = {
        when (runCatching(read).getOrNull()) {
            null -> report("READ_FAILED", true)
            false -> report(if (initial == true) "REVERTED" else "NOT_APPLIED", true)
            true -> report("CONFIRMED", false)
        }
    }
    runCatching { later(verify) }.onFailure { report("CHECK_FAILED", true) }
    return result
}
