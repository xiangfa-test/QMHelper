package me.kofua.qmhelper.hook

import android.content.res.Configuration
import android.graphics.Rect
import me.kofua.qmhelper.classLoader
import android.view.Choreographer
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
        val constructor = Class.forName(MORE + "n0", false, classLoader)
            .declaredConstructors.single { it.parameterCount == 3 && it.parameterTypes[0] == List::class.java &&
                it.parameterTypes[2].name == MORE + "MoreFeaturesFragment" }
        constructor.isAccessible = true
        constructor.newInstance(emptyList<Any>(), null, null)
    }

    private fun ready() = pending?.get() === this && parent.isShown && parent.hasWindowFocus() &&
        parent.rootView === window && parent.getGlobalVisibleRect(bounds) && config == parent.resources.configuration

    private var missedFrames = 0
    private val frameBudget by lazy { (1_000_000_000L / (parent.display?.refreshRate ?: 60f).coerceIn(30f, 144f)).toLong() }

    override fun run() {
        if (!ready()) {
            android.util.Log.d("QMHelper.More", "stop visible=${parent.getGlobalVisibleRect(bounds)} rows=${holders.size}")
            return
        }
        Choreographer.getInstance().postFrameCallback { frame ->
            handler.post {
                if (!ready()) return@post
                // Do not compete with a busy frame. Bound retries even under continuous rendering.
                if (System.nanoTime() - frame > frameBudget - 5_000_000L) {
                    if (++missedFrames < 12) handler.postDelayed(this, 80)
                    return@post
                }
                buildOne()
            }
        }
    }

    private fun buildOne() {
        runCatching {
                val start = SystemClock.uptimeMillis()
                val holder = checkNotNull(adapter.callMethod("createViewHolder", parent, 0))
                holders.add(holder)
                val cost = SystemClock.uptimeMillis() - start
                if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.event("moreWarm", "row=${holders.size} ms=$cost")
                if (holders.size == 1) android.util.Log.d("QMHelper.More", "firstMs=$cost")
                if (holders.size < 18 && cost <= 12) handler.postDelayed(this, 64)
        }.onFailure { diagnostic(it) }
    }

    private fun findList(group: ViewGroup): ViewGroup? {
        if (group.javaClass.name == "androidx.recyclerview.widget.RecyclerView" &&
            group.callMethod("getAdapter")?.javaClass == adapter.javaClass) return group
        for (i in 0 until group.childCount) {
            val child = group.getChildAt(i) as? ViewGroup ?: continue
            findList(child)?.let { return it }
        }
        return null
    }

    private fun fill(page: ViewGroup): Int {
        if (config != page.resources.configuration || holders.isEmpty()) return 0
        val list = findList(page) ?: return 0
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
            android.util.Log.d("QMHelper.More", "schedule")
            parent.postDelayed({
                android.util.Log.d("QMHelper.More", "shown=${parent.isShown} focused=${parent.hasWindowFocus()}")
                if (!parent.isShown || !parent.hasWindowFocus() || pending?.get() != null) return@postDelayed
                val visible = generateSequence(parent) { it.parent as? ViewGroup }
                    .firstOrNull { it.width > 0 && it.height > 0 && it.getGlobalVisibleRect(Rect()) }
                    ?: return@postDelayed
                val work = MoreWarmup(visible)
                pending = WeakReference(work)
                handler.postDelayed(work.expire, 20_000)
                handler.post(work)
            }, 900)
        }

        fun consume(page: ViewGroup) {
            val work = pending?.get() ?: return
            pending = null
            handler.removeCallbacks(work)
            handler.removeCallbacks(work.expire)
            runCatching {
                val count = work.fill(page)
                android.util.Log.d("QMHelper.More", "prepared=${work.holders.size} used=$count")
                if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.event("moreWarmUsed", count.toString())
            }.onFailure { diagnostic(it) }
        }

        private fun diagnostic(error: Throwable) {
            android.util.Log.d("QMHelper.More", "failed=" + error.javaClass.simpleName)
            if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.event("moreWarm", error.javaClass.simpleName)
        }
    }
}
