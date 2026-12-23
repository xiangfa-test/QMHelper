package me.kofua.qmhelper.hook

import android.content.res.Configuration
import android.graphics.Rect
import android.os.Looper
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import me.kofua.qmhelper.utils.ModuleDiagnostics
import me.kofua.qmhelper.utils.callMethod
import me.kofua.qmhelper.utils.handler
import java.lang.ref.WeakReference

/** 7858 的类型 0 只创建 SettingView，不会读取列表、页面或用户信息。 */
internal class MoreWarmup private constructor(private val parent: ViewGroup) : Runnable {
    private val config = Configuration(parent.resources.configuration)
    private val holders = ArrayList<Any>()
    private val bounds = Rect()
    private val window = parent.rootView
    private val expire = Runnable { if (pending?.get() === this) pending = null }
    private val adapter by lazy {
        val constructor = Class.forName(MORE + "n0", false, parent.context.classLoader)
            .declaredConstructors.single { it.parameterCount == 3 && it.parameterTypes[0] == List::class.java &&
                it.parameterTypes[2].name == MORE + "MoreFeaturesFragment" }
        constructor.isAccessible = true
        constructor.newInstance(emptyList<Any>(), null, null)
    }

    private fun ready() = pending?.get() === this && parent.isShown && parent.hasWindowFocus() &&
        parent.rootView === window && parent.getGlobalVisibleRect(bounds) && config == parent.resources.configuration

    override fun run() {
        if (!ready()) return
        Looper.myQueue().addIdleHandler {
            if (ready()) runCatching {
                val start = SystemClock.uptimeMillis()
                val holder = adapter.callMethod("createViewHolder", parent, 0) ?: return@runCatching
                holders.add(holder)
                val cost = SystemClock.uptimeMillis() - start
                if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.event("moreWarm", "row=${holders.size} ms=$cost")
                if (holders.size < 18 && cost <= 12) handler.postDelayed(this, 48)
            }.onFailure { diagnostic(it) }
            false
        }
    }

    private fun fill(page: ViewGroup): Int {
        if (page.context !== parent.context || config != page.resources.configuration || holders.isEmpty()) return 0
        val list = page.findViewById<ViewGroup>(0x7f0942eb) ?: return 0
        if (list.context !== parent.context || list.callMethod("getAdapter")?.javaClass != adapter.javaClass) return 0
        val pool = list.callMethod("getRecycledViewPool") ?: return 0
        pool.callMethod("setMaxRecycledViews", 0, holders.size)
        holders.forEach { pool.callMethod("putRecycledView", it) }
        return holders.size
    }

    companion object {
        private const val MORE = "com.tencent.qqmusic.fragment.morefeatures."
        private var pending: WeakReference<MoreWarmup>? = null

        fun schedule(parent: ViewGroup) {
            if (HostProfile.hostVersionCode != 7858 || pending?.get() != null) return
            parent.postDelayed({
                if (!parent.isShown || !parent.hasWindowFocus() || pending?.get() != null) return@postDelayed
                val work = MoreWarmup(parent)
                pending = WeakReference(work)
                handler.postDelayed(work.expire, 20_000)
                work.run()
            }, 900)
        }

        fun consume(page: ViewGroup) {
            val work = pending?.get() ?: return
            pending = null
            handler.removeCallbacks(work)
            handler.removeCallbacks(work.expire)
            runCatching {
                val count = work.fill(page)
                if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.event("moreWarmUsed", count.toString())
            }.onFailure { diagnostic(it) }
        }

        private fun diagnostic(error: Throwable) {
            if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.event("moreWarm", error.javaClass.simpleName)
        }
    }
}
