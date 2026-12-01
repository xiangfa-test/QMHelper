package me.kofua.qmhelper.utils

import java.io.File

object FileLog {
    private var capture: Process? = null
    val rotatedFile: File get() = File("${logFile.absolutePath}.1")

    @Synchronized
    fun setEnabled(enabled: Boolean) {
        if (!enabled) {
            capture?.destroy()
            capture = null
            return
        }
        if (capture != null) return

        runCatching {
            capture = ProcessBuilder(
                "logcat", "--pid=${android.os.Process.myPid()}", "-T", "100",
                "-f", logFile.absolutePath, "-r", "1024", "-n", "1", "QMHelper:V", "*:S",
            ).start()
        }.onFailure { Log.e(it) }
    }
}
