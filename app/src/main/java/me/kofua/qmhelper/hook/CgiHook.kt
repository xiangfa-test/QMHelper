package me.kofua.qmhelper.hook

import me.kofua.qmhelper.BuildConfig
import me.kofua.qmhelper.from
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.qmPackage
import me.kofua.qmhelper.utils.AdCgiDump
import me.kofua.qmhelper.utils.ModuleDiagnostics
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.HookCall
import me.kofua.qmhelper.utils.asSequence
import me.kofua.qmhelper.utils.fromJson
import me.kofua.qmhelper.utils.isNotEmpty
import me.kofua.qmhelper.utils.iterator
import me.kofua.qmhelper.utils.orEmpty
import me.kofua.qmhelper.utils.runCatchingOrNull
import me.kofua.qmhelper.utils.sPrefs
import me.kofua.qmhelper.utils.toJSONObject
import org.json.JSONArray
import org.json.JSONObject

object CgiHook : BaseHook("CgiHook") {

    override fun install(host: HostApi) {
        val prefs = sPrefs
        val hidden = prefs.getBoolean("hidden", false)
        val unlockTheme = prefs.getBoolean("unlock_theme", false)
        val unlockFont = prefs.getBoolean("unlock_font", false)
        val unlockLyricKinetic = prefs.getBoolean("unlock_lyric_kinetic", false)

        val owner = hookInfo.jsonRespParser.clazz.from(classLoader)
        val method = host.methodOf(owner, hookInfo.jsonRespParser.parseModuleItem)
        host.hookBefore(method) out@{ param ->
            val path = param.args[1] as? String
            if (AdCgiDump.recording && path != null) {
                // 诊断文件记录原始响应，与日志级别无关。
                AdCgiDump.record(path, param.args[2]?.toString())
            }
            if (BuildConfig.DEBUG && Log.level >= Log.LEVEL_FULL && path != "traceid") {
                val json = param.args[2]?.toString() ?: return@out
                Log.d("net.cgi, path: ${me.kofua.qmhelper.utils.DiagnosticPrivacy.path(path.orEmpty())}, responseChars=${json.length}")
            }

            when (path) {
                "music.recommend.RecommendFeed.get_recommend_feed" -> {
                    if (!prefs.getBoolean("block_live", false)) return@out report(path, "DISABLED")
                    rewriteData(param, path) { data ->
                        val shelf = data.optJSONArray("v_shelf") ?: return@out report(path, "MISSING_v_shelf", true)
                        val position = shelf.asSequence<JSONObject>().indexOfFirst {
                            it.optString("title_content").contains("直播")
                        }
                        if (position == -1) return@out report(path, "NO_MATCH")
                        shelf.remove(position)
                    }
                }

                "music.musicsearch.HotkeyService.GetHotkeyAllBusinessForQQMusicMobile" -> {
                    val options = prefs.getStringSet("purify_search", null).orEmpty()
                    if ("ads" !in options && "rcmd" !in options && "rcmd-list" !in options) return@out report(path, "DISABLED")
                    rewriteData(param, path) { data ->
                        if ("ads" in options) data.remove("ads")
                        if ("rcmd" in options) data.remove("vec_reckey")
                        if ("rcmd-list" in options) {
                            data.remove("business_en_cn")
                            data.remove("map_business_hotkey")
                        }
                    }
                }

                "music.defaultKey.DefaultKeyService.GetDefaultKeyForQQMusicMobile" -> {
                    if ("scroll" !in prefs.getStringSet("purify_search", null).orEmpty()) return@out report(path, "DISABLED")
                    rewriteData(param, path) { data ->
                        data.remove("keys")
                        data.remove("map_business_keys")
                    }
                }

                "notice" -> {
                    if (!prefs.getBoolean("block_comment_banners", false)) return@out report(path, "DISABLED")
                    rewriteData(param, path) { data ->
                        val items = data.optJSONArray("Banners") ?: return@out report(path, "MISSING_Banners", true)
                        if (!items.isNotEmpty()) return@out report(path, "EMPTY")
                        data.remove("Banners")
                    }
                }

                "recommend" -> {
                    if (!prefs.getBoolean("remove_comment_recommend", false)) return@out report(path, "DISABLED")
                    rewriteData(param, path) { data ->
                        val items = data.optJSONArray("RecItems") ?: return@out report(path, "MISSING_RecItems", true)
                        if (!items.isNotEmpty()) return@out report(path, "EMPTY")
                        data.remove("RecItems")
                    }
                }

                "music.sociality.KolEntrance.GetKolEntrance",
                "music.sociality.KolEntrance.GetNewKolEntrance",
                "music.sociality.KolEntrance.GetFlashMsg" -> {
                    if (!prefs.getBoolean("remove_mine_kol", false)) return@out report(path, "DISABLED")
                    rewriteData(param, path) { data ->
                        if (!data.optBoolean("ShowEntrance") && !data.optBoolean("ShowFlashMsg")) return@out report(path, "NO_MATCH")
                        data.put("ShowEntrance", false)
                        data.put("ShowFlashMsg", false)
                    }
                }

                "Personal.PersonalCenterV2.get_subject_info" -> {
                    if (!hidden || !unlockTheme) return@out report(path, "DISABLED")
                    rewriteData(param, path) { data ->
                        val themeList = data.optJSONArray("vlist") ?: return@out report(path, "MISSING_vlist", true)
                        data.optJSONObject("alert")?.put("revertTheme", 0)
                        for (item in themeList) item.put("enable", 1)
                    }
                }

                "music.lyricsPoster.PicturePoster.getFont" -> {
                    if (!hidden || !unlockFont) return@out report(path, "DISABLED")
                    rewriteData(param, path) { data ->
                        for (font in data.optJSONArray("fontList").orEmpty()) font.put("enable", 1)
                    }
                }

                "musictv.openapi.LyricSvr.GetKineticLyricCategory" -> {
                    if (!hidden || !unlockLyricKinetic) return@out report(path, "DISABLED")
                    rewriteData(param, path) { data ->
                        for (tab in data.optJSONArray("tabs").orEmpty())
                            for (template in tab.optJSONArray("templates").orEmpty())
                                template.put("vip_needed", "0")
                    }
                }

                "Advert.SdkAdvertServer.ProcessRequest" -> {
                    if (!prefs.getBoolean("block_common_ads", false)) return@out report(path, "DISABLED")
                    rewriteData(param, path) { data ->
                        // 10602 对应锁屏直播广告 AD_ID_PLAYER_LIVE_INFO。
                        if (data.optInt("musicadtype") == 10602) data.put("musicadtype", 0)
                        data.optJSONObject("data")?.apply {
                            put("ad_list", JSONArray())
                            put("maxreqtimes", 0)
                            put("maxshowtimes", 0)
                        }
                    }
                }

                "VipCenter.MyVipRed.get_vip_reddot",
                "integral.task_mall_read.get_task_entry_configure",
                "music.vip.DressUpConfigSvr.GetDressUpShow4Mine" -> {
                    if (!prefs.getBoolean("purify_red_dots", false)) return@out report(path, "DISABLED")
                    rewriteData(param, path) { data ->
                        data.put("reddot", 0)
                        data.put("iconurl_1", "")
                        data.put("iconurl_2", "")
                        data.put("red_dot_status", 0)
                        data.put("logo", "")
                        data.put("light_logo", "")
                        data.optJSONObject("config")?.apply {
                            put("redDot", 0)
                            put("icon", "")
                        }
                    }
                }

                "abtest.ClientStrategyServer.get_strategy" -> {
                    if (!prefs.getBoolean("hide_song_list_guide", false)) return@out report(path, "DISABLED")
                    rewriteData(param, path) { data ->
                        data.optJSONObject("m_strategy")?.optJSONObject("MyTAB")
                            ?.optJSONObject("miscellany")?.put("page", "Newpage2")
                    }
                }
            }
        }
    }

    // Called only inside the fixed path allowlist above. Never log the response or user input.
    private fun report(path: String, reason: String, failed: Boolean = false) {
        if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.result("cgi:$path", reason, failed)
    }

    private inline fun rewriteData(param: HookCall, path: String, edit: (JSONObject) -> Unit) {
        val response = param.args[2]?.toString() ?: return report(path, "NO_RESPONSE", true)
        val root = runCatchingOrNull { response.toJSONObject() } ?: return report(path, "PARSE_FAILED", true)
        val data = root.optJSONObject(path)?.optJSONObject("data") ?: return report(path, "NO_DATA", true)
        val before = if (ModuleDiagnostics.isRecording()) data.toString() else null
        edit(data)
        val replacement = root.toString().fromJson(qmPackage.jsonObjectClass)
            ?: return report(path, "CONVERSION_FAILED", true)
        param.args[2] = replacement
        if (before != null) report(path, if (data.toString() == before) "UNCHANGED" else "REWRITTEN")
    }
}
