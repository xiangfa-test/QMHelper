package me.kofua.qmhelper.hook

import android.os.Bundle
import android.text.SpannableString
import android.view.View
import me.kofua.qmhelper.R
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.utils.getObjectFieldOrNull
import me.kofua.qmhelper.utils.sPrefs
import me.kofua.qmhelper.utils.string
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
        val desktopHint by lazy { string(R.string.search_input_default_hint) }
        val searchPageHint by lazy { string(R.string.search_page_default_hint) }
        if (host.hookBefore(QmLocators.searchAnimatedHint) { param ->
                val blank = enabled("blank_hint")
                if (!blank && !enabled("scroll")) return@hookBefore
                // An empty string can trigger the host's built-in placeholder.
                // This is display-only; initData below strips the suggested query.
                param.args[0] = if (blank) "\u200B" else desktopHint
                param.args[1] = null
                param.args[2] = false
            }
        ) installed++
        if (host.hookBefore(QmLocators.searchInitialData) { param ->
                if (!enabled("scroll") && !enabled("blank_hint")) return@hookBefore
                val args = param.args[0] as? Bundle ?: return@hookBefore
                // 防止入口传入的推荐词成为空输入时提交的查询。
                param.args[0] = Bundle(args).apply {
                    remove("BUNDLE_CURRENT_INPUT_HINTS")
                    remove("BUNDLE_AI_AGENT_SEARCH_HINT")
                }
            }
        ) installed++
        if (host.hookBefore(host.featureMethod(FeatureMethod.SEARCH_HINT)) { param ->
                if (enabled("blank_hint")) param.result = SpannableString("")
                else if (enabled("scroll")) param.result = SpannableString(searchPageHint)
            }
        ) installed++
        if (host.hookBefore(QmLocators.searchShortcuts) { param ->
                val shortcuts = param.thisObject as? View ?: return@hookBefore
                if (hideIfEnabled(shortcuts, "shortcuts")) param.result = null
            }
        ) installed++
        if (host.hookBefore(host.featureMethod(FeatureMethod.SEARCH_YUANBAO)) { param ->
                val entrance = param.thisObject
                    ?.getObjectFieldOrNull(hookInfo.searchYuanbaoView) as? View
                    ?: return@hookBefore
                if (hideIfEnabled(entrance, "yuanbao")) param.result = null
            }
        ) installed++
        if (enabled("yuanbao") && host.replace(host.featureMethod(FeatureMethod.DESKTOP_YUANBAO)) { null }) installed++
        return AdapterResult.ok(installed)
    }
}
