@file:Suppress("unused")

package me.kofua.qmhelper.utils

import android.util.Log as ALog

/** 统一日志出口：按级别过滤后写 logcat、文件与（可选）LSPosed 框架日志。 */
object Log {

    const val LEVEL_WARN = 0
    const val LEVEL_NORMAL = 1
    const val LEVEL_FULL = 2

    private const val keyLevel = "log_level"
    internal const val KEY_TO_XPOSED = "log_to_xposed"
    @Volatile
    internal var consentEntryOnly = false

    private const val maxLength = 3000
    internal const val TAG = "QMHelper"

    /** 当前级别；设置改动后调用 [refresh]。 */
    @Volatile
    var level: Int = LEVEL_NORMAL
        private set

    /** 是否同时写进 LSPosed 框架日志。 */
    @Volatile
    var toXposed: Boolean = true
        private set

    fun levelName(value: Int = level): String = when (value) {
        LEVEL_WARN -> "警告"
        LEVEL_FULL -> "完整"
        else -> "正常"
    }

    /** 重新读取偏好中的级别与去向。 */
    fun refresh() {
        if (!tryRefresh()) return
        flushPending()
    }

    /** 偏好就绪前日志先缓存，就绪后再按级别过滤输出。 */
    @Volatile
    private var ready: Boolean = false

    private val pending = ArrayDeque<Pair<Int, String>>()

    private fun tryRefresh(): Boolean {
        val ok = runCatching {
            val prefs = sPrefs
            level = prefs.getInt(keyLevel, LEVEL_NORMAL).coerceIn(LEVEL_WARN, LEVEL_FULL)
            toXposed = prefs.getBoolean(KEY_TO_XPOSED, true)
        }.isSuccess
        if (ok) ready = true
        return ok
    }

    private fun flushPending() {
        while (pending.isNotEmpty()) {
            val (priority, text) = pending.removeFirst()
            if (allowed(priority)) emitChunks(priority, text)
        }
    }

    private fun allowed(priority: Int): Boolean = when (priority) {
        ALog.ERROR, ALog.WARN -> true
        ALog.INFO -> level >= LEVEL_NORMAL
        else -> level >= LEVEL_FULL
    }

    @JvmStatic
    private fun emit(priority: Int, text: String) {
        ALog.println(priority, TAG, text)
        FileLog.append(priority, text)
        // 框架还没挂上时跳过，避免同一行在 logcat 里出现两次
        if (toXposed && HookEnv.module != null) HookEnv.log(priority, TAG, text)
    }

    private fun emitChunks(priority: Int, str: String) {
        if (str.length <= maxLength) {
            emit(priority, str)
            return
        }
        var start = 0
        while (start < str.length) {
            val end = minOf(start + maxLength, str.length)
            emit(priority, str.substring(start, end))
            start = end
        }
    }

    @JvmStatic
    private fun doLog(priority: Int, obj: Any?) {
        if (consentEntryOnly) {
            if (priority >= ALog.INFO) {
                ALog.println(priority, TAG, if (obj is Throwable) ALog.getStackTraceString(obj) else obj.toString())
            }
            return
        }
        ModuleDiagnostics.moduleLog(priority, obj)
        if (ready && !allowed(priority)) return
        val str = if (obj is Throwable) ALog.getStackTraceString(obj) else obj.toString()
        if (!ready && !tryRefresh()) {
            // 级别未知时先缓存（上限 200 条）
            if (pending.size < 200) pending.addLast(priority to str)
            return
        }
        if (!allowed(priority)) return
        emitChunks(priority, str)
    }

    @JvmStatic
    fun done(obj: Any?) = doLog(ALog.INFO, obj)

    @JvmStatic
    fun step(obj: Any?) = doLog(ALog.DEBUG, obj)

    internal inline fun stepWhenEnabled(message: () -> String) {
        if (!ready || allowed(ALog.DEBUG) || ModuleDiagnostics.isRecording()) step(message())
    }

    @JvmStatic
    fun w(obj: Any?) = doLog(ALog.WARN, obj)

    @JvmStatic
    fun e(obj: Any?) = doLog(ALog.ERROR, obj)

    @JvmStatic
    fun i(obj: Any?) = doLog(ALog.INFO, obj)

    @JvmStatic
    fun d(obj: Any?) = doLog(ALog.DEBUG, obj)

    @JvmStatic
    fun v(obj: Any?) = doLog(ALog.VERBOSE, obj)
}
