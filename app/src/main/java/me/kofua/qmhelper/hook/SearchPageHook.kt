package me.kofua.qmhelper.hook

import android.view.View
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.utils.from
import me.kofua.qmhelper.utils.getObjectFieldOrNull
import me.kofua.qmhelper.utils.hookBeforeMethod
import me.kofua.qmhelper.utils.sPrefs

object SearchPageHook : HostFeatureHook("SearchPageHook") {
    override fun install(host: HostApi): AdapterResult {
        val options = sPrefs.getStringSet("purify_search", null).orEmpty()
        val hideShortcuts = "shortcuts" in options
        val hideYuanbao = "yuanbao" in options
        if (!hideShortcuts && !hideYuanbao) return AdapterResult.skipped()

        var installed = 0
        if (hideShortcuts) {
            val owner = "com.tencent.qqmusic.fragment.search.view.SearchFunctionView".from(host.classLoader)
            val handle = owner?.hookBeforeMethod("setData", List::class.java) { param ->
                val shortcuts = param.thisObject as? View ?: return@hookBeforeMethod
                shortcuts.visibility = View.GONE
                param.result = null
            }
            if (handle != null) installed++
        }
        if (hideYuanbao) {
            val owner = "com.tencent.qqmusic.fragment.search.OnlineSearchFragment".from(host.classLoader)
            // 21.0.5.5/21.0.5.8 的 initAiAssistant 会显示并初始化搜索页的元宝入口。
            val handle = owner?.hookBeforeMethod("U4") { param ->
                val entrance = param.thisObject?.getObjectFieldOrNull("C0") as? View
                    ?: return@hookBeforeMethod
                entrance.visibility = View.GONE
                param.result = null
            }
            if (handle != null) installed++

            // 「我的」等页面的搜索栏通过独立方法加载元宝图标。
            val header = "com.tencent.qqmusic.ui.desktopheader.BaseDesktopHeaderNew".from(host.classLoader)
            val headerHandle = header?.hookBeforeMethod("S", Boolean::class.javaPrimitiveType) { param ->
                param.result = null
            }
            if (headerHandle != null) installed++
        }
        return AdapterResult.ok(installed)
    }
}
