package me.kofua.qmhelper.hook

import me.kofua.qmhelper.from
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.host.RobustReflection
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.sPrefs

/**
 * 解锁装扮 / 字体：在 JCE 响应解析完成后按响应类型改字段。
 * 只按类型匹配，不依赖具体类名。
 */
object JceHook : HostFeatureHook("JceHook") {

    private const val TYPE_PLAYER_STYLE = "com.tencent.jce.playerStyle.PlayerStyleRsp"

    /** 21.x 的主题查询还会走 V2 响应，字段结构相同。 */
    private const val TYPE_PLAYER_STYLE_V2 = "com.tencent.jce.playerStyle.PlayerStyleV2Rsp"
    private const val TYPE_APPLY_ICON = "com.tencent.jce.personal.ApplyIconRsp"
    private const val TYPE_GET_ICON = "com.tencent.jce.personal.GetIconRsp"
    private const val TYPE_LYRIC_FONT =
        "com.tencent.qqmusic.business.playernew.view.playerlyric.model.QueryLyricFontRsp"

    override fun install(host: HostApi): AdapterResult {
        val converter = hookInfo.jceRespConverter
        val parser = converter.parse
        if (converter.clazz.name.isBlank() || parser.name.isBlank() ||
            parser.paramTypes.size != 2 || parser.paramTypes.any { it.isBlank() }
        ) {
            HookReporter.noteMiss(
                HookStatus.METADATA_INCOMPLETE,
                "JCE 转换器定位记录不完整（clazz=${converter.clazz.name.ifBlank { "空" }}" +
                    "，method=${parser.name.ifBlank { "空" }}" +
                    "，参数=${parser.paramTypes.joinToString(",") { it.ifBlank { "空" } }}）",
            )
            return AdapterResult.ok(0)
        }

        val owner = converter.clazz.from(classLoader)
        if (owner == null) {
            HookReporter.noteMiss(HookStatus.TARGET_NOT_FOUND, "JCE 响应转换目标不可用")
            return AdapterResult.ok(0)
        }
        val method = host.methodOf(owner, parser) ?: return AdapterResult.ok(0)

        val hidden = sPrefs.getBoolean("hidden", false)
        val unlockTheme = sPrefs.getBoolean("unlock_theme", false)
        val unlockFont = sPrefs.getBoolean("unlock_font", false)
        if (!hidden || (!unlockTheme && !unlockFont)) return AdapterResult.skipped()
        val installed = if (host.hookAfter(method) { param ->
                // 21.x 里同一个锚点字符串还会命中别的类，参数不一定是 Class —— 对不上直接放行
                val type = (param.args.getOrNull(1) as? Class<*>)?.name ?: return@hookAfter
                when {
                    (type == TYPE_PLAYER_STYLE || type == TYPE_PLAYER_STYLE_V2) && hidden && unlockTheme -> {
                        val result = param.result ?: return@hookAfter
                        // 宿主会优先读 cache_* 里的上一份响应，两套都要改
                        for (field in listOf("alert", "cache_alert")) {
                            RobustReflection.get(result, field)?.let {
                                RobustReflection.set(it, "revertTheme", 0)
                            }
                        }
                        for (field in listOf("styleConf", "cache_styleConf")) {
                            RobustReflection.get(result, field)?.let {
                                RobustReflection.set(it, "status", 0)
                            }
                        }
                        markOnce(type.substringAfterLast('.'))
                    }

                    (type == TYPE_APPLY_ICON || type == TYPE_GET_ICON) && hidden && unlockTheme -> {
                        RobustReflection.get(param.result, "auth")?.let {
                            RobustReflection.set(it, "enable", 1)
                            RobustReflection.set(it, "authType", 0)
                        }
                        markOnce("IconRsp")
                    }

                    type == TYPE_LYRIC_FONT && hidden && unlockFont -> {
                        (RobustReflection.get(param.result, "fontList") as? Array<*>)
                            ?.forEach { RobustReflection.set(it, "auth", 0) }
                        markOnce("LyricFontRsp")
                    }
                }
            }
        ) 1 else 0

        return if (installed > 0) AdapterResult.ok(installed)
        else AdapterResult.failed("JCE 响应转换挂载失败")
    }

    /** 每种响应只记一次，用来确认改写真的发生。 */
    private fun markOnce(tag: String) {
        if (marked.add(tag)) Log.done("JCE 改写：$tag")
    }

    private val marked: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf())
}