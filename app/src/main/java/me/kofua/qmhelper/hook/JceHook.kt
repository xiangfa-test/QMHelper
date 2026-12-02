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
 *
 * 每种响应第一次命中时记一条「字段=原值→新值」，用来确认改写真的落到对象上；
 * 字段不存在时也会写进这条记录，便于区分「没命中方法」和「命中了但字段名变了」。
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
        // 排查用：每种响应类型第一次出现时记一条，默认关，避免每次启动刷屏
        val traceTypes = sPrefs.getBoolean("jce_trace_types", false)
        val installed = if (host.hookAfter(method) { param ->
                // 21.x 里同一个锚点字符串还会命中别的类，参数不一定是 Class —— 对不上直接放行
                val type = (param.args.getOrNull(1) as? Class<*>)?.name ?: return@hookAfter
                if (traceTypes) trace(type)
                when {
                    (type == TYPE_PLAYER_STYLE || type == TYPE_PLAYER_STYLE_V2) && hidden && unlockTheme -> {
                        val result = param.result ?: return@hookAfter
                        val detail = StringBuilder()
                        // 宿主会优先读 cache_* 里的上一份响应，两套都要改
                        for (field in listOf("alert", "cache_alert")) {
                            detail.append(setInt(result, field, "revertTheme", 0)).append(' ')
                        }
                        for (field in listOf("styleConf", "cache_styleConf")) {
                            detail.append(setInt(result, field, "status", 0)).append(' ')
                        }
                        markOnce(type.substringAfterLast('.'), detail.toString())
                    }

                    (type == TYPE_APPLY_ICON || type == TYPE_GET_ICON) && hidden && unlockTheme -> {
                        val detail = StringBuilder()
                        detail.append(setInt(param.result, "auth", "enable", 1)).append(' ')
                        detail.append(setInt(param.result, "auth", "authType", 0))
                        markOnce(type.substringAfterLast('.'), detail.toString())
                    }

                    type == TYPE_LYRIC_FONT && hidden && unlockFont -> {
                        val fonts = (RobustReflection.get(param.result, "fontList") as? Array<*>)
                        var changed = 0
                        fonts?.forEach {
                            val before = RobustReflection.get(it, "auth")
                            RobustReflection.set(it, "auth", 0)
                            if (before != 0) changed++
                        }
                        markOnce(
                            "LyricFontRsp",
                            "fontList=${fonts?.size ?: -1}首 auth≠0→0 的 ${changed} 首",
                        )
                    }
                }
            }
        ) 1 else 0

        return if (installed > 0) AdapterResult.ok(installed)
        else AdapterResult.failed("JCE 响应转换挂载失败")
    }

    /** 把 [holder] 的某个字段读出来、改成 [value]，返回「字段名=旧→新」或失败原因。 */
    private fun setInt(holder: Any?, owner: String, name: String, value: Int): String {
        val target = RobustReflection.get(holder, owner)
            ?: return "$owner=空"
        val before = RobustReflection.get(target, name)
            ?: return "$owner.$name=字段缺失"
        RobustReflection.set(target, name, value)
        return "$owner.$name=$before→${RobustReflection.get(target, name)}"
    }

    /** 每种响应只记一次，用来确认改写真的发生。 */
    private fun markOnce(tag: String, detail: String) {
        if (marked.add(tag)) Log.done("JCE 改写：$tag ${detail.trim()}")
    }

    /** 观察用：把流过的响应类型各记一次，确认锚点覆盖到的类型和宿主实际下发的一致。 */
    private fun trace(type: String) {
        if (!traced.add(type)) return
        Log.w("JCE 类型：$type")
    }

    private val marked: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf())
    private val traced: MutableSet<String> = java.util.Collections.synchronizedSet(mutableSetOf())
}
