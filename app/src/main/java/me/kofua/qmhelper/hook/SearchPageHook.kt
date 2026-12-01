package me.kofua.qmhelper.hook

import android.view.View
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.utils.getObjectFieldOrNull
import me.kofua.qmhelper.utils.sPrefs

object SearchPageHook : HostFeatureHook("SearchPageHook") {
    override fun install(host: HostApi): AdapterResult {
        val options = sPrefs.getStringSet("purify_search", null).orEmpty()
        val hideShortcuts = "shortcuts" in options
        val hideYuanbao = "yuanbao" in options
        if (!hideShortcuts && !hideYuanbao) return AdapterResult.skipped()

        var installed = 0
        if (hideShortcuts && host.hookBefore(QmLocators.searchShortcuts) { param ->
                val shortcuts = param.thisObject as? View ?: return@hookBefore
                shortcuts.visibility = View.GONE
                param.result = null
            }
        ) installed++
        if (hideYuanbao) {
            if (host.hookBefore(QmLocators.searchYuanbao) { param ->
                    val entrance = param.thisObject
                        ?.getObjectFieldOrNull(QmLocators.SEARCH_YUANBAO_VIEW_FIELD) as? View
                        ?: return@hookBefore
                    entrance.visibility = View.GONE
                    param.result = null
                }
            ) installed++
            if (host.replace(QmLocators.desktopSearchYuanbao) { null }) installed++
        }
        return AdapterResult.ok(installed)
    }
}
