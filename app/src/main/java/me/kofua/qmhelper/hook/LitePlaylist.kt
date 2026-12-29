package me.kofua.qmhelper.hook

import android.app.Activity
import android.content.Context
import android.os.PowerManager
import android.view.FrameMetrics
import android.view.Window
import me.kofua.qmhelper.utils.ModuleDiagnostics
import me.kofua.qmhelper.utils.handler
import java.lang.ref.WeakReference

/** 详情页用 Compose LazyColumn。保留宿主滚动和手势，仅在前台请求同分辨率高刷。 */
internal object LitePlaylist {
    private const val TAG = "litePlaylist"

    private class Request(fragment: Any, window: Window, val hz: Float?) {
        val owner = WeakReference(fragment)
        val target = WeakReference(window)
        var frames = 0
        var slow = 0
        var totalNs = 0L
        var droppedReports = 0
        val listener = Window.OnFrameMetricsAvailableListener { _, metrics, dropped ->
            droppedReports += dropped
            val duration = metrics.getMetric(FrameMetrics.TOTAL_DURATION)
            if (duration > 0) {
                frames++
                totalNs += duration
                if (duration > 16_666_667L) slow++
            }
        }
        var recording = false
    }

    private var pending: Request? = null

    fun request(fragment: Any, activity: Activity, enabled: Boolean) {
        restore()
        val window = activity.window ?: return
        val display = window.decorView.display ?: return ModuleDiagnostics.result(TAG, "NO_DISPLAY", true)
        val attrs = window.attributes
        val hz = if (enabled) {
            val power = activity.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val mode = display.mode
            val rates = display.supportedModes.filter {
                it.physicalWidth == mode.physicalWidth && it.physicalHeight == mode.physicalHeight
            }.map { it.refreshRate }
            playlistRate(rates, attrs.preferredRefreshRate, attrs.preferredDisplayModeId,
                power?.isPowerSaveMode == true, mode.refreshRate)
        } else null
        val recording = ModuleDiagnostics.isRecording()
        if (hz != null) {
            window.attributes = attrs.apply { preferredRefreshRate = hz }
            ModuleDiagnostics.result(TAG, "REQUESTED")
        } else {
            if (!recording) return
            ModuleDiagnostics.result(TAG, if (enabled) "SYSTEM_POLICY" else "BASELINE")
        }
        val request = Request(fragment, window, hz)
        pending = request
        // 开启详细日志时，关闭高刷也可采同一页面基线。仅离开时汇总，避免逐帧写日志。
        if (recording) {
            window.addOnFrameMetricsAvailableListener(request.listener, handler)
            request.recording = true
        }
    }

    fun release(fragment: Any?) {
        if (pending?.owner?.get() === fragment) restore()
    }

    fun restore() {
        val request = pending ?: return
        pending = null
        val window = request.target.get() ?: return
        if (request.recording) {
            runCatching { window.removeOnFrameMetricsAvailableListener(request.listener) }
            val avgUs = request.totalNs / request.frames.coerceAtLeast(1) / 1000
            ModuleDiagnostics.event(TAG, "requestedHz=${request.hz} displayHz=${window.decorView.display?.refreshRate} " +
                "frames=${request.frames} avgUs=$avgUs over16ms=${request.slow} droppedReports=${request.droppedReports}")
        }
        val attrs = window.attributes
        if (request.hz != null && attrs.preferredRefreshRate == request.hz) {
            window.attributes = attrs.apply { preferredRefreshRate = 0f }
            ModuleDiagnostics.result(TAG, "RESTORED")
        }
    }
}

internal fun playlistRate(
    rates: List<Float>, preferred: Float, modeId: Int, powerSave: Boolean, current: Float,
): Float? {
    if (powerSave || preferred != 0f || modeId != 0) return null
    return rates.filter { it > 60.5f && it <= 120.5f && it > current + 0.5f }.maxOrNull()
}
