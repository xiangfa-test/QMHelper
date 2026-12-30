package me.kofua.qmhelper.hook

import me.kofua.qmhelper.utils.ModuleDiagnostics
import android.os.Bundle
import android.text.Editable
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.InputMethodManager
import me.kofua.qmhelper.setting.HotfixGate
import me.kofua.qmhelper.utils.Log
import android.text.SpannableString
import android.text.TextWatcher
import android.view.View
import android.widget.EditText
import me.kofua.qmhelper.R
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.data.Class as HostClassInfo
import me.kofua.qmhelper.data.Method as HostMethod
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.MethodLocator
import me.kofua.qmhelper.utils.getObjectFieldOrNull
import me.kofua.qmhelper.utils.sPrefs
import me.kofua.qmhelper.utils.string
import java.lang.reflect.Modifier
import java.util.WeakHashMap

internal fun matchesSettingsShortcut(query: CharSequence?) =
    query?.length == 4 && query.regionMatches(0, "Q音助手", 0, 4, ignoreCase = true)

object SearchPageHook : BaseHook("SearchPageHook") {
    private fun located(host: HostApi, owner: HostClassInfo, target: HostMethod, fallback: MethodLocator): java.lang.reflect.Method? {
        if (owner.name.isNotEmpty() && target.name.isNotEmpty()) {
            return host.method(MethodLocator(owner.name, target.name, target.paramTypes.toList()))
        }
        return host.method(fallback)
    }

    internal fun hasAnimatedHint(host: HostApi) = located(
        host, hookInfo.searchPage.inputView, hookInfo.searchPage.animatedHint, QmLocators.searchAnimatedHint,
    ) != null

    internal fun hasInitialData(host: HostApi) = located(
        host, hookInfo.searchPage.fragment, hookInfo.searchPage.initialData, QmLocators.searchInitialData,
    ) != null

    internal fun hasShortcuts(host: HostApi) = located(
        host, hookInfo.searchPage.shortcutsView, hookInfo.searchPage.shortcuts, QmLocators.searchShortcuts,
    ) != null

    override fun install(host: HostApi) {
        val prefs = sPrefs
        fun enabled(option: String) = option in prefs.getStringSet("purify_search", null).orEmpty()

        val previousVisibility = WeakHashMap<View, Int>()
        fun hideIfEnabled(view: View, option: String): Boolean {
            if (!enabled(option)) {
                if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.state("search$option", me.kofua.qmhelper.utils.RuntimeState.DISABLED)
                val previous = previousVisibility.remove(view)
                if (previous != null) view.visibility = previous
                if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.result("search:$option", if (previous == null) "DISABLED" else "RESTORED")
                return false
            }
            previousVisibility.putIfAbsent(view, view.visibility)
            view.visibility = View.GONE
            if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.checkHidden("search$option", view)
            if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.result("search:$option", "HIDDEN")
            return true
        }

        bindSearchInput(host) { enabled("blank_hint") }
        val desktopHint by lazy { string(R.string.search_input_default_hint) }
        val searchPageHint by lazy { string(R.string.search_page_default_hint) }
        host.hookBefore(located(host, hookInfo.searchPage.inputView, hookInfo.searchPage.animatedHint, QmLocators.searchAnimatedHint)) { param ->
            val blank = enabled("blank_hint")
            if (!blank && !enabled("scroll")) return@hookBefore
            // Empty string is display-only: it suppresses the placeholder; initData strips the suggested query.
            param.args[0] = if (blank) "\u200B" else desktopHint
            param.args[1] = null
            param.args[2] = false
        }
        host.hookBefore(located(host, hookInfo.searchPage.fragment, hookInfo.searchPage.initialData, QmLocators.searchInitialData)) { param ->
            if (!enabled("scroll") && !enabled("blank_hint")) return@hookBefore
            val args = param.args[0] as? Bundle ?: return@hookBefore
            // 防止入口传入的推荐词成为空输入时提交的查询。
            param.args[0] = Bundle(args).apply {
                remove("BUNDLE_CURRENT_INPUT_HINTS")
                remove("BUNDLE_AI_AGENT_SEARCH_HINT")
            }
        }
        host.hookBefore(host.featureMethod(FeatureMethod.SEARCH_HINT)) { param ->
            if (enabled("blank_hint")) param.result = SpannableString("")
            else if (enabled("scroll")) param.result = SpannableString(searchPageHint)
        }
        host.hookBefore(located(host, hookInfo.searchPage.shortcutsView, hookInfo.searchPage.shortcuts, QmLocators.searchShortcuts)) { param ->
            val shortcuts = param.thisObject as? View ?: return@hookBefore
            if (hideIfEnabled(shortcuts, "shortcuts")) param.result = null
        }
        host.hookBefore(host.featureMethod(FeatureMethod.SEARCH_YUANBAO)) { param ->
            val entrance = param.thisObject
                ?.getObjectFieldOrNull(hookInfo.searchYuanbaoView) as? View
                ?: return@hookBefore
            if (hideIfEnabled(entrance, "yuanbao")) param.result = null
        }
        if (enabled("yuanbao")) host.replace(host.featureMethod(FeatureMethod.DESKTOP_YUANBAO)) { null }
    }

    internal fun hasSearchInput(host: HostApi): Boolean =
        located(host, hookInfo.searchPage.fragment, hookInfo.searchPage.initView, QmLocators.searchInitView)
            ?.declaringClass?.let(::searchInputField) != null

    private fun searchInputField(owner: Class<*>) = owner.declaredFields.singleOrNull {
        EditText::class.java.isAssignableFrom(it.type) && !Modifier.isStatic(it.modifiers)
    }

    private fun bindSearchInput(host: HostApi, enabled: () -> Boolean) {
        val initView = located(host, hookInfo.searchPage.fragment, hookInfo.searchPage.initView, QmLocators.searchInitView)
            ?: return
        val inputField = searchInputField(initView.declaringClass)?.apply { isAccessible = true } ?: return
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
                    private val openSettings = Runnable {
                        runCatching {
                            val query = input.text
                            if (!input.isShown || !input.hasWindowFocus() || !input.hasFocus() ||
                                !matchesSettingsShortcut(query) || BaseInputConnection.getComposingSpanStart(query) >= 0 ||
                                HotfixGate.blocked || !LiquidGlassHook.isDeviceSupported() ||
                                !sPrefs.getBoolean(LiquidGlassHook.PREF_ENABLED, false) ||
                                !sPrefs.getBoolean(LiquidGlassHook.PREF_HIDDEN, false)
                            ) return@runCatching
                            input.context.getSystemService(InputMethodManager::class.java)
                                ?.hideSoftInputFromWindow(input.windowToken, 0)
                            if (SettingsHook.openFromSearch(host, input)) {
                                input.text.clear()
                                if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.result("settingsShortcut", "OPENED")
                            }
                        }.onFailure {
                            ModuleDiagnostics.incident("settingsShortcut", "OPEN_FAILED", it)
                            Log.e(it)
                        }
                    }

                    override fun afterTextChanged(text: Editable?) {
                        if (text.isNullOrEmpty()) clearHint(input)
                        // Recheck after composition and rapid edits. Never log the search text.
                        if (matchesSettingsShortcut(text) && input.hasFocus()) {
                            input.removeCallbacks(openSettings)
                            input.postDelayed(openSettings, 350)
                        }
                    }
                })
            }
        }
        if (!initHook) return
        host.hookAfter(located(host, hookInfo.searchPage.fragment, hookInfo.searchPage.fitSkin, QmLocators.searchFitSkin)) { call ->
            (inputField.get(call.thisObject) as? EditText)?.let(::clearHint)
        }
    }
}
