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

/** 挂首页标签入列表前的校验，保留用户已有的标签选项。 */
object HomeTopTabHook : HostFeatureHook("HomeTopTabHook") {

    private const val AUDIO = "7"
    private const val AI_CREATE_SONG = "ai_create_song"

    override fun install(host: HostApi): AdapterResult {
        val hidden = sPrefs.getStringSet("purify_home_top_tab", null).orEmpty()
        if (hidden.isEmpty()) return AdapterResult.skipped()

        val topTab = hookInfo.homeTopTab
        val owner = topTab.clazz.from(classLoader) ?: return AdapterResult.failed("首页标签容器未定位")
        val addTab = host.methodOf(owner, topTab.addTab)
            ?: return AdapterResult.failed("首页标签过滤方法未定位")
        val dataClass = addTab.parameterTypes.singleOrNull()
            ?: return AdapterResult.failed("首页标签配置类型未定位")
        val tabId = host.methodOf(dataClass, topTab.tabId)
            ?: return AdapterResult.failed("首页标签 ID 方法未定位")
        val nativeId = topTab.nativeId.takeIf { it.name.isNotEmpty() }?.let { host.methodOf(dataClass, it) }

        val hiddenTitles = buildSet {
            if (AUDIO in hidden) addAll(listOf("听书", "有声"))
            if (AI_CREATE_SONG in hidden) add("AI作歌")
        }
        // 部分实验标签由服务端分配 ID，采用宿主配置的显示名称判断。
        val title = if (hiddenTitles.isNotEmpty()) {
            host.method(MethodLocator(dataClass.name, "c", note = "首页标签名称"))
                ?.takeIf { it.returnType == String::class.java }
        } else null

        val hiddenIds = hidden.mapNotNull(String::toIntOrNull).toSet()
        if (hiddenIds.isEmpty() && title == null) return AdapterResult.failed("首页标签名称未定位")

        if (!host.hookBefore(addTab) { param ->
                val item = param.args.getOrNull(0) ?: return@hookBefore
                val blocked = runCatching {
                    val rawId = (tabId.invoke(item) as? String)?.toIntOrNull()
                    val loadId = (nativeId?.invoke(item) as? Int)?.takeIf { it >= 0 }
                    val name = (title?.invoke(item) as? String)?.filterNot(Char::isWhitespace)
                    rawId in hiddenIds || loadId in hiddenIds || name in hiddenTitles
                }.getOrDefault(false)
                if (blocked) param.result = false
            }) return AdapterResult.failed("首页标签 Hook 安装失败")

        val names = stringArray(R.array.home_top_tab_values).zip(stringArray(R.array.home_top_tab_entries))
            .filter { it.first in hidden }.joinToString { it.second }
        Log.done("首页顶部标签：已接管 $names")
        return AdapterResult.ok(1)
    }
}
