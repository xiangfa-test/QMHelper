package me.kofua.qmhelper.hook

import me.kofua.qmhelper.R
import me.kofua.qmhelper.from
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.host.MethodLocator
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs
import me.kofua.qmhelper.utils.stringArray

/** Observe and filter the host's tab model before it is inserted into the home pager. */
object HomeTopTabHook : HostFeatureHook("HomeTopTabHook") {
    const val PREF_HIDDEN_TABS = "purify_home_top_tab"

    private val tabs by lazy {
        HomeTopTabOptions(
            stringArray(R.array.home_top_tab_values)
                .zip(stringArray(R.array.home_top_tab_entries), ::HomeTopTabOption)
        )
    }

    internal fun options(): List<HomeTopTabOption> = tabs.snapshot()

    override fun install(host: HostApi): AdapterResult {
        val hidden = sPrefs.getStringSet(PREF_HIDDEN_TABS, null).orEmpty()
        val topTab = hookInfo.homeTopTab
        val owner = topTab.clazz.from(classLoader) ?: return AdapterResult.failed("首页标签容器未定位")
        val addTab = host.methodOf(owner, topTab.addTab)
            ?: return AdapterResult.failed("首页标签过滤方法未定位")
        val dataClass = addTab.parameterTypes.singleOrNull()
            ?: return AdapterResult.failed("首页标签配置类型未定位")
        val tabId = host.methodOf(dataClass, topTab.tabId)
        val nativeId = topTab.nativeId.takeIf { it.name.isNotEmpty() }?.let { host.methodOf(dataClass, it) }
        val title = host.method(MethodLocator(dataClass.name, "c", note = "首页标签名称"))
            ?.takeIf { it.returnType == String::class.java }
        if (tabId == null && nativeId == null && title == null) {
            return AdapterResult.failed("首页标签信息未定位")
        }

        if (!host.hookBefore(addTab) { param ->
                val item = param.args.getOrNull(0) ?: return@hookBefore
                val blocked = runCatching {
                    tabs.shouldHide(
                        tabId?.invoke(item) as? String,
                        nativeId?.invoke(item) as? Int,
                        title?.invoke(item) as? String,
                        hidden,
                    )
                }.getOrDefault(false)
                if (blocked) param.result = false
            }) return AdapterResult.failed("首页标签 Hook 安装失败")

        Log.done("首页顶部标签：已接管栏目定位")
        return AdapterResult.ok(1)
    }
}
