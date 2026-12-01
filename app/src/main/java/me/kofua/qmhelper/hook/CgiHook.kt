package me.kofua.qmhelper.hook

import me.kofua.qmhelper.BuildConfig
import me.kofua.qmhelper.from
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.qmPackage
import me.kofua.qmhelper.utils.*
import org.json.JSONArray
import org.json.JSONObject

object CgiHook : HostFeatureHook("CgiHook") {

    override fun install(host: HostApi): AdapterResult {
        val prefs = sPrefs
        val hidden = prefs.getBoolean("hidden", false)
        val unlockTheme = prefs.getBoolean("unlock_theme", false)
        val unlockFont = prefs.getBoolean("unlock_font", false)
        val unlockLyricKinetic = prefs.getBoolean("unlock_lyric_kinetic", false)
        // 记录开关由 AdCgiDump 自己管（启动时按偏好开一份会话文件），这里实时读状态

        val owner = hookInfo.jsonRespParser.clazz.from(classLoader)
        val method = host.methodOf(owner, hookInfo.jsonRespParser.parseModuleItem)
        val installed = if (host.hookBefore(method) out@{ param ->
            val path = param.args[1] as? String
            if (AdCgiDump.recording && path != null) {
                // 交给诊断线程写文件，与日志级别无关
                AdCgiDump.record(path, param.args[2]?.toString())
            }
            if (BuildConfig.DEBUG && Log.level >= Log.LEVEL_FULL && path != "traceid") {
                val json = param.args[2]?.toString() ?: return@out
                Log.d("net.cgi, path: $path, json: $json")
            }
            if (path == "music.recommend.RecommendFeed.get_recommend_feed" && prefs.getBoolean("block_live", false)) {
                val json = param.args[2]?.toString() ?: return@out
                val jo = json.runCatchingOrNull { toJSONObject() } ?: return@out
                val shelfList = jo.optJSONObject(path)?.optJSONObject("data")
                    ?.optJSONArray("v_shelf") ?: return@out
                var position = -1
                for ((idx, item) in shelfList.asSequence<JSONObject>().withIndex()) {
                    if (item.optString("title_content").contains("直播")) {
                        position = idx
                        break
                    }
                }
                if (position != -1) {
                    shelfList.remove(position)
                    param.args[2] = jo.toString().fromJson(qmPackage.jsonObjectClass) ?: return@out
                }
            } else if (path == "music.musicsearch.HotkeyService.GetHotkeyAllBusinessForQQMusicMobile") {
                val purifySearch = prefs.getStringSet("purify_search", null).orEmpty()
                if ("ads" !in purifySearch && "rcmd" !in purifySearch && "rcmd-list" !in purifySearch) return@out
                val json = param.args[2]?.toString() ?: return@out
                val jo = json.runCatchingOrNull { toJSONObject() } ?: return@out
                val data = jo.optJSONObject(path)?.optJSONObject("data") ?: return@out
                if (purifySearch.contains("ads"))
                    data.remove("ads")
                if (purifySearch.contains("rcmd"))
                    data.remove("vec_reckey")
                if (purifySearch.contains("rcmd-list")) {
                    data.remove("business_en_cn")
                    data.remove("map_business_hotkey")
                }
                param.args[2] = jo.toString().fromJson(qmPackage.jsonObjectClass) ?: return@out
            } else if (path == "music.defaultKey.DefaultKeyService.GetDefaultKeyForQQMusicMobile"
                && "scroll" in prefs.getStringSet("purify_search", null).orEmpty()
            ) {
                val json = param.args[2]?.toString() ?: return@out
                val jo = json.runCatchingOrNull { toJSONObject() } ?: return@out
                val data = jo.optJSONObject(path)?.optJSONObject("data") ?: return@out
                data.remove("keys")
                data.remove("map_business_keys")
                param.args[2] = jo.toString().fromJson(qmPackage.jsonObjectClass) ?: return@out
            } else if (path == "notice" && prefs.getBoolean("block_comment_banners", false)) {
                val json = param.args[2]?.toString() ?: return@out
                val jo = json.runCatchingOrNull { toJSONObject() } ?: return@out
                val data = jo.optJSONObject(path)?.optJSONObject("data") ?: return@out
                if (data.optJSONArray("Banners").isNotEmpty()) {
                    data.remove("Banners")
                    param.args[2] = jo.toString().fromJson(qmPackage.jsonObjectClass) ?: return@out
                }
            } else if (path == "recommend" && prefs.getBoolean("remove_comment_recommend", false)) {
                val json = param.args[2]?.toString() ?: return@out
                val jo = json.runCatchingOrNull { toJSONObject() } ?: return@out
                val data = jo.optJSONObject(path)?.optJSONObject("data") ?: return@out
                if (data.optJSONArray("RecItems").isNotEmpty()) {
                    data.remove("RecItems")
                    param.args[2] = jo.toString().fromJson(qmPackage.jsonObjectClass) ?: return@out
                }
            } else if ((path == "music.sociality.KolEntrance.GetKolEntrance"
                        || path == "music.sociality.KolEntrance.GetNewKolEntrance"
                        || path == "music.sociality.KolEntrance.GetFlashMsg") && prefs.getBoolean("remove_mine_kol", false)
            ) {
                val json = param.args[2]?.toString() ?: return@out
                val jo = json.runCatchingOrNull { toJSONObject() } ?: return@out
                val data = jo.optJSONObject(path)?.optJSONObject("data") ?: return@out
                if (data.optBoolean("ShowEntrance") || data.optBoolean("ShowFlashMsg")) {
                    data.put("ShowEntrance", false) // for GetKolEntrance
                    data.put("ShowFlashMsg", false) // for GetFlashMsg
                    param.args[2] = jo.toString().fromJson(qmPackage.jsonObjectClass) ?: return@out
                }
            } else if (path == "Personal.PersonalCenterV2.get_subject_info" && hidden && unlockTheme) {
                val json = param.args[2]?.toString() ?: return@out
                val jo = json.runCatchingOrNull { toJSONObject() } ?: return@out
                val data = jo.optJSONObject(path)?.optJSONObject("data") ?: return@out
                val themeList = data.optJSONArray("vlist") ?: return@out
                data.optJSONObject("alert")?.put("revertTheme", 0)
                for (item in themeList)
                    item.put("enable", 1)
                param.args[2] = jo.toString().fromJson(qmPackage.jsonObjectClass) ?: return@out
            } else if (path == "music.lyricsPoster.PicturePoster.getFont" && hidden && unlockFont) {
                val json = param.args[2]?.toString() ?: return@out
                val jo = json.runCatchingOrNull { toJSONObject() } ?: return@out
                val data = jo.optJSONObject(path)?.optJSONObject("data") ?: return@out
                for (font in data.optJSONArray("fontList").orEmpty())
                    font.put("enable", 1)
                param.args[2] = jo.toString().fromJson(qmPackage.jsonObjectClass) ?: return@out
            } else if (path == "musictv.openapi.LyricSvr.GetKineticLyricCategory" && hidden && unlockLyricKinetic) {
                val json = param.args[2]?.toString() ?: return@out
                val jo = json.runCatchingOrNull { toJSONObject() } ?: return@out
                val data = jo.optJSONObject(path)?.optJSONObject("data") ?: return@out
                for (tab in data.optJSONArray("tabs").orEmpty())
                    for (template in tab.optJSONArray("templates").orEmpty())
                        template.put("vip_needed", "0")
                param.args[2] = jo.toString().fromJson(qmPackage.jsonObjectClass) ?: return@out
            } else if (path == "Advert.SdkAdvertServer.ProcessRequest" && prefs.getBoolean("block_common_ads", false)) {
                val json = param.args[2]?.toString() ?: return@out
                val jo = json.runCatchingOrNull { toJSONObject() } ?: return@out
                val data = jo.optJSONObject(path)?.optJSONObject("data") ?: return@out
                // see com.tencent.qqmusic.business.ad.naming.SdkAdId
                // set to 0 for LockScreenLiveController, 10602: AD_ID_PLAYER_LIVE_INFO
                if (data.optInt("musicadtype") == 10602)
                    data.put("musicadtype", 0)
                data.optJSONObject("data")?.run {
                    put("ad_list", JSONArray())
                    put("maxreqtimes", 0)
                    put("maxshowtimes", 0)
                }
                param.args[2] = jo.toString().fromJson(qmPackage.jsonObjectClass) ?: return@out
            } else if ((path == "VipCenter.MyVipRed.get_vip_reddot"
                        || path == "integral.task_mall_read.get_task_entry_configure"
                        || path == "music.vip.DressUpConfigSvr.GetDressUpShow4Mine")
                && prefs.getBoolean("purify_red_dots", false)
            ) {
                val json = param.args[2]?.toString() ?: return@out
                val jo = json.runCatchingOrNull { toJSONObject() } ?: return@out
                val data = jo.optJSONObject(path)?.optJSONObject("data") ?: return@out
                data.put("reddot", 0) // for get_vip_reddot
                data.put("iconurl_1", "")
                data.put("iconurl_2", "")
                data.put("red_dot_status", 0) // for get_task_entry_configure
                data.put("logo", "")
                data.put("light_logo", "")
                data.optJSONObject("config")?.run { // for GetDressUpShow4Mine
                    put("redDot", 0)
                    put("icon", "")
                }
                param.args[2] = jo.toString().fromJson(qmPackage.jsonObjectClass) ?: return@out
            } else if (path == "abtest.ClientStrategyServer.get_strategy" && prefs.getBoolean("hide_song_list_guide", false)) {
                val json = param.args[2]?.toString() ?: return@out
                val jo = json.runCatchingOrNull { toJSONObject() } ?: return@out
                val data = jo.optJSONObject(path)?.optJSONObject("data") ?: return@out
                data.optJSONObject("m_strategy")?.optJSONObject("MyTAB")
                    ?.optJSONObject("miscellany")?.put("page", "Newpage2")
                param.args[2] = jo.toString().fromJson(qmPackage.jsonObjectClass) ?: return@out
            }
        }) 1 else 0

        return AdapterResult.ok(installed)
    }
}
