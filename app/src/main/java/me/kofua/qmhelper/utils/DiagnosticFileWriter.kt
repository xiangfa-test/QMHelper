package me.kofua.qmhelper.utils

import android.util.AtomicFile
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Coalesces diagnostic mutations and writes snapshots off the host UI thread. */
internal class DiagnosticFileWriter(private val current: () -> DiagnosticSession?) {
    private val pending = Channel<Unit>(Channel.CONFLATED)
    private val writer by lazy {
        mainScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            for (signal in pending) {
                delay(1_500)
                val session = current() ?: continue
                val file = AtomicFile(session.file)
                runCatching {
                    val stream = file.startWrite()
                    try {
                        stream.write(session.snapshot().toByteArray(Charsets.UTF_8))
                        file.finishWrite(stream)
                    } catch (error: Exception) {
                        file.failWrite(stream)
                        throw error
                    }
                }.onFailure { android.util.Log.w("QMHelperGlass", "写入模块详细日志失败", it) }
            }
        }
    }

    fun start() = writer.start()
    fun signal() { pending.trySend(Unit) }
}
