package me.kofua.qmhelper.hook

import me.kofua.qmhelper.R
import me.kofua.qmhelper.from
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.host.RobustReflection
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.ifNotEmpty
import me.kofua.qmhelper.utils.sPrefs
import me.kofua.qmhelper.utils.stringArray

/**
 * 首页顶部 tab 过滤。
 *
 * 挂 `HomePageFragment#h5(x0):Boolean` —— 每个 tab 进列表前的闸门，返回 false 即不加入。
 * 参数 `x0` 的两个 id 来源：
 *  - `h():String` = tabId（乐馆="6"、直播="10"、有声="5"、会员="20"…）
 *  - `f():Int` = nativeLoadId
 *
 * `purify_home_top_tab` 里存的数字 id 会同时与这两者比对。
 */
object HomeTopTabHook : HostFeatureHook("HomeTopTabHook") {

    private val purifyHomeTopTabIds by lazy {
        sPrefs.getStringSet("purify_home_top_tab", null)
            ?.sorted()?.mapNotNull { it.toIntOrNull() } ?: listOf()
    }

    private val purifyHomeTobTabNames by lazy {
        stringArray(R.array.home_top_tab_values).map { it.toIntOrNull() ?: -1 }
            .zip(stringArray(R.array.home_top_tab_entries))
            .filter { purifyHomeTopTabIds.contains(it.first) }
            .map { it.second }
    }

    override fun install(host: HostApi): AdapterResult {
        if (purifyHomeTopTabIds.isEmpty()) return AdapterResult.skipped()

        val topTab = hookInfo.homeTopTab
        if (topTab.addTab.name.isEmpty() || topTab.tabId.name.isEmpty()) {
            Log.w("首页顶部tab：21.x 闸门没解析到（h5/tabId），功能不生效")
            return AdapterResult.failed("HomePageFragment#h5 未解析")
        }
        val homeFragmentClass = topTab.clazz.from(classLoader) ?: run {
            Log.w("首页顶部tab：HomePageFragment 加载失败")
            return AdapterResult.failed("HomePageFragment 加载失败")
        }

        val tabId = topTab.tabId.name
        val nativeId = topTab.nativeId.name
        val method = host.methodOf(homeFragmentClass, topTab.addTab)
        val installed = if (host.hookBefore(method) { param ->
                val x0 = param.args.getOrNull(0) ?: return@hookBefore
                val rawId = RobustReflection.getString(x0, tabId)
                val idValue = rawId.toIntOrNull()
                val native = nativeId.ifNotEmpty { RobustReflection.getInt(x0, nativeId, -1) }
                val hit = (idValue != null && purifyHomeTopTabIds.contains(idValue)) ||
                    (native != null && native >= 0 && purifyHomeTopTabIds.contains(native))
                if (hit) {
                    Log.step("首页顶部tab：拦截 tabId=$rawId nativeId=$native（${purifyHomeTobTabNames.joinToString()}）")
                    param.result = false
                }
            }
        ) 1 else 0

        if (installed > 0) {
            Log.done("首页顶部tab：已挂闸门（${topTab.addTab.name}）→ 过滤 ${purifyHomeTobTabNames.joinToString()}")
        }
        return AdapterResult.ok(installed)
    }
}