package me.kofua.qmhelper.hook

import android.view.View
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.utils.getObjectFieldOrNull
import me.kofua.qmhelper.utils.sPrefs
import java.util.WeakHashMap

object SearchPageHook : HostFeatureHook("SearchPageHook") {
    override fun install(host: HostApi): AdapterResult {
        val prefs = sPrefs
        fun enabled(option: String) = option in prefs.getStringSet("purify_search", null).orEmpty()

        val previousVisibility = WeakHashMap<View, Int>()
        fun hideIfEnabled(view: View, option: String): Boolean {
            if (!enabled(option)) {
                previousVisibility.remove(view)?.let { view.visibility = it }
                return false
            }
            previousVisibility.putIfAbsent(view, view.visibility)
            view.visibility = View.GONE
            return true
        }

        var installed = 0
        if (host.hookBefore(QmLocators.searchShortcuts) { param ->
                val shortcuts = param.thisObject as? View ?: return@hookBefore
                if (hideIfEnabled(shortcuts, "shortcuts")) param.result = null
            }
        ) installed++
        if (host.hookBefore(QmLocators.searchYuanbao) { param ->
                val entrance = param.thisObject
                    ?.getObjectFieldOrNull(QmLocators.SEARCH_YUANBAO_VIEW_FIELD) as? View
                    ?: return@hookBefore
                if (hideIfEnabled(entrance, "yuanbao")) param.result = null
            }
        ) installed++
        if (enabled("yuanbao") && host.replace(QmLocators.desktopSearchYuanbao) { null }) installed++
        return AdapterResult.ok(installed)
    }
}
