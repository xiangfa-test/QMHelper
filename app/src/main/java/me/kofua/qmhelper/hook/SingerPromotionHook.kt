package me.kofua.qmhelper.hook

import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.ModuleDiagnostics
import me.kofua.qmhelper.utils.sPrefs

object SingerPromotionHook : BaseHook("SingerPromotionHook") {
    const val PREF_ENABLED = "hide_singer_guard_and_medals"

    override fun install(host: HostApi) {
        fun bind(target: FeatureMethod, argument: Int, label: String) {
            val method = host.featureMethod(target)
            if (method == null) {
                HookReporter.noteMiss(HookStatus.METADATA_INCOMPLETE, target.name)
                return
            }
            if (!host.hookBefore(method) { call ->
                    val result = clearSingerPromotion(call.args, argument, sPrefs.getBoolean(PREF_ENABLED, true))
                    ModuleDiagnostics.result(label, result)
                }) failed("歌手页推广安装失败：$target")
        }

        // 只传空数据给专用绑定方法，保留宿主的收起、动画清理及布局逻辑。
        bind(FeatureMethod.SINGER_LIGHT_BIND, 0, "singerLight")
        bind(FeatureMethod.SINGER_LIGHT_REFRESH, 1, "singerLightRefresh")
        bind(FeatureMethod.SINGER_MEDAL_ROW, 0, "singerMedals")
    }
}

// 点亮刷新是静态观察者，首参是页面代理；其余两个是实例方法。不要改写共享的主页数据。
internal fun clearSingerPromotion(args: Array<Any?>, index: Int, enabled: Boolean): String {
    if (!enabled) return "DISABLED"
    if (args[index] == null) return "EMPTY"
    args[index] = null
    return "CLEARED"
}
