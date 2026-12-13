package me.kofua.qmhelper.hook

import android.os.Bundle
import android.text.Editable
import android.text.SpannableString
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import me.kofua.qmhelper.R
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.utils.getObjectFieldOrNull
import me.kofua.qmhelper.utils.sPrefs
import me.kofua.qmhelper.utils.string
import java.lang.reflect.Modifier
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

        var installed = clearSearchInputHint(host) { enabled("blank_hint") }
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

    internal fun hasSearchInput(host: HostApi): Boolean =
        host.method(QmLocators.searchInitView)?.declaringClass?.let(::searchInputField) != null

    private fun searchInputField(owner: Class<*>) = owner.declaredFields.singleOrNull {
        EditText::class.java.isAssignableFrom(it.type) && !Modifier.isStatic(it.modifiers)
    }

    private fun clearSearchInputHint(host: HostApi, enabled: () -> Boolean): Int {
        val initView = host.method(QmLocators.searchInitView) ?: return 0
        val inputField = searchInputField(initView.declaringClass)?.apply { isAccessible = true } ?: return 0
        val boundInputs = WeakHashMap<EditText, Unit>()

        fun clearHint(input: EditText) {
            if (enabled() && !input.hint.isNullOrEmpty()) input.hint = null
        }

        val initHook = host.hookAfter(initView) { call ->
            val input = inputField.get(call.thisObject) as? EditText ?: return@hookAfter
            clearHint(input)
            if (boundInputs.put(input, Unit) == null) {
                input.addTextChangedListener(object : TextWatcher {
                    override fun beforeTextChanged(text: CharSequence?, start: Int, count: Int, after: Int) = Unit
                    override fun onTextChanged(text: CharSequence?, start: Int, before: Int, count: Int) = Unit
                    override fun afterTextChanged(text: Editable?) {
                        // The fragment restores its hint when the query becomes empty.
                        if (text.isNullOrEmpty()) clearHint(input)
                    }
                })
            }
        }
        if (!initHook) return 0
        val skinHook = host.hookAfter(QmLocators.searchFitSkin) { call ->
            (inputField.get(call.thisObject) as? EditText)?.let(::clearHint)
        }
        return if (skinHook) 2 else 1
    }
}
