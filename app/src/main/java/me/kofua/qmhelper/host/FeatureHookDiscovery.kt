package me.kofua.qmhelper.host

import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.data.FeatureMethod.*
import me.kofua.qmhelper.data.HookInfo
import me.kofua.qmhelper.data.LocatedHostMethod
import me.kofua.qmhelper.data.SearchPage
import me.kofua.qmhelper.data.clazz
import me.kofua.qmhelper.data.method
import me.kofua.qmhelper.utils.DexHelper
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.ModuleDiagnostics
import org.luckypray.dexkit.result.FieldData
import org.luckypray.dexkit.result.FieldUsingType
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Modifier

internal const val QQ = "com.tencent.qqmusic."
internal const val SONG = "com.tencent.qqmusicplayerprocess.songinfo.SongInfo"
internal const val NETWORK_REMINDER_KEY = "onlinePlay2GAnd3GSave"
internal const val VIEW = "android.view.View"
internal const val STRING = "java.lang.String"
internal const val LIST = "java.util.List"
internal const val CONTEXT = "android.content.Context"
internal const val CARD = QQ + "modular.module.musichall.beans.CardModel"

/** Obfuscated host methods identified through strings, signatures, and call relationships. */
internal class FeatureHookDiscovery(internal val dex: DexHelper) {
    private companion object {
        const val PET_UPDATE = "[updateMusicPetUi]showMusicPet"
        const val BOTTOM_NAV_REFRESH_LOG = "[refreshItemContent] selectedIndex = "
        const val NEVER_REMIND = "showNetBlockDialog() never2ShowListener clicked. checkType:"
        const val GET_REMINDER = "mPreferences.getBoolean(KEY_ONLINE_PLAY_2GAND3G_SAVE, false):"
        const val SET_REMINDER = "setNetworkRemindOff value="
        const val COIN_STRATEGY = "[earningLaunchPopup] launch push strategy, pushStrategyType="
        const val COIN_PUSH = "[earningLaunchPopup] invalid pushStrategyType="
        const val SEARCH_AI = "initAiAssistant"
        const val DESKTOP_AI = "pag/ai_agent_logo_search_input.pag"
        const val PUSH_ALL = "AllSongsFreeTIPS is empty"
        const val PUSH_FREE = "TIPS is empty"
        const val PUSH_CAR = "null cannot be cast to non-null type android.app.NotificationManager"
        const val VIDEO = "setProxyMaxStorageSizeMB size ="
        const val WEBVIEW = "[preloadWebView] wait tbs preload finish"
        const val AUDIO_COUNT = "[getMaxPreloadNextSongCount] isWifi="
        const val AUDIO_NEXT = "preloadNextNextSong songName ="
        const val DOWNLOAD_SONG = "[getDownloadSongName] songInfo is null"
    }

    private val anchors by lazy {
        dex.findStringAnchors(
            listOf(
                "show menulist but song is null", PET_UPDATE, BOTTOM_NAV_REFRESH_LOG, SEARCH_AI, DESKTOP_AI,
                PUSH_ALL, PUSH_FREE, PUSH_CAR, VIDEO, WEBVIEW, EARNING, SKIN_UPDATE, SHARE_GUIDE, AUDIO_COUNT,
                NEVER_REMIND, SET_REMINDER, GET_REMINDER,
                AUDIO_NEXT, VIDEO_SWIPE, LIGHT_EFFECT_KEY, DOWNLOAD_SONG, COIN_STRATEGY, COIN_PUSH,
            ) + adAnchors + homeAnchors + PromotionPlacements.entries.map { it.marker }.distinct(),
        )
    }

    fun resolve(info: HookInfo) {
        for (spec in PromotionPlacements.entries) locateHookGroup(spec.key.name) {
            info.record(spec.key, anchor(spec.marker) {
                PromotionPlacements.matches(spec, declaredClassName, returnTypeName, paramTypeNames)
            })
        }
        locateHookGroup("播放页封面菜单") {
            val build = anchor("show menulist but song is null") {
                belongsTo("business.playernew.actionsheet.") && returnTypeName == "void" &&
                    paramTypeNames.firstOrNull()?.endsWith(".ActionSheetConfig") == true
            }
            info.record(PLAYER_MENU_BUILD, build)
            info.record(PLAYER_MENU_OVERRIDE, build?.invokes?.unique {
                belongsTo("business.playernew.actionsheet.") && signature(LIST)
            })
        }
        locateHookGroup("音乐宠物") { info.resolvePet() }
        locateHookGroup("云端运营弹窗") { resolveServerPopups(info) }
        locateHookGroup("广告推广") { resolveAds(info) }
        locateHookGroup("我的页铭牌") { resolveMineBadges(info) }
        locateHookGroup("首页赚钱入口") { resolveHomeEarning(info) }
        locateHookGroup("免费听歌入口") { resolveDesktopFreeEntry(info) }
        locateHookGroup("底部导航") {
            info.record(BOTTOM_NAV_REFRESH, anchor(BOTTOM_NAV_REFRESH_LOG) {
                belongsTo("ui.minibar.navigation.") && signature("void") &&
                    declaredClass?.methods?.any { it.name == "setSelectedItem" && it.signature("void", "int") } == true
            })
        }
        locateHookGroup("流量提醒") { info.resolveNetworkReminder() }
        locateHookGroup("金币签到弹窗") {
            val strategy = anchor(COIN_STRATEGY) {
                belongsTo("business.ad.vipearningmode.") && signature("boolean", "long", "int", STRING)
            }
            val push = anchor(COIN_PUSH) {
                declaredClassName == strategy?.declaredClassName && returnTypeName == "void" && paramCount == 1
            }
            if (strategy != null && push != null) {
                info.record(COIN_POPUP_STRATEGY, strategy)
                info.record(COIN_POPUP_PUSH, push)
            }
        }
        locateHookGroup("会员推广") { resolveVip(info) }
        locateHookGroup("搜索") { info.resolveSearch() }
        locateHookGroup("首页刷新") { resolveHomeRefresh(info) }
        locateHookGroup("通知与预加载") { info.resolveNotificationsAndPreload() }
        locateHookGroup("播放页") { resolvePlayer(info) }
        locateHookGroup("运势牌") { resolveFortune(info) }
        locateHookGroup("红点") { info.resolveBadges() }
        locateHookGroup("开屏") { resolveSplash(info) }
        locateHookGroup("歌曲预取") { info.resolveAudio() }
        locateHookGroup("首页标签") { resolveHomeTabs(info) }
        locateHookGroup("播放页上滑") { resolveVideoSwipe(info) }
        locateHookGroup("律动光效") { resolveLightEffect(info) }
        locateHookGroup("下载文件名") { info.resolveDownloadFilename() }
        Log.i("DexKit 功能定位：${info.featureMethods.size} 个方法已确认")
        if (Log.level >= Log.LEVEL_FULL) {
            Log.step("DexKit 未命中：${FeatureMethod.entries.filterNot { it.name.startsWith("LITE_") || it in info.featureMethods }.joinToString()}")
        }
    }

    private fun HookInfo.resolvePet() {
        val update = anchor(PET_UPDATE) { belongsTo("business.playernew.view.playersong.") }
        record(PET_ENABLED, update?.invokes?.unique {
            signature("boolean") && belongsTo("business.musicpet.")
        })
        record(PET_STYLE, update?.invokes?.unique {
            signature("boolean", QQ + "business.playernew.interactor.playerstyle.PlayerStyle") &&
                invokes.any { it.declaredClassName == "kotlin.jvm.internal.Intrinsics" && it.name == "areEqual" }
        })
        val viewModel = dex.classData(QQ + "business.playernew.view.playersong.tme3dplayer.Tme3dPlayerViewModel")
        record(PET_SCENE, viewModel?.methods?.unique {
            signature("java.lang.Integer") && invokes.any {
                it.declaredClassName == "java.lang.Enum" && it.name == "ordinal"
            }
        })
    }

    private fun HookInfo.resolveSearch() {
        val init = anchor(SEARCH_AI) { signature("void") && belongsTo("fragment.search.") }
        searchPage = SearchPage().apply {
            val fragmentData = init?.declaredClass ?: dex.classData(QQ + "fragment.search.OnlineSearchFragment")
            fragmentData?.let { fragment = clazz { name = it.name } }
            fun MethodData.toInfo() = method {
                name = this@toInfo.name
                paramTypes = this@toInfo.paramTypeNames.toTypedArray()
            }
            fragmentData?.methods?.unique { name == "initData" &&
                paramTypeNames == listOf("android.os.Bundle") }?.let { initialData = it.toInfo() }
            fragmentData?.methods?.unique { name == "initView" &&
                paramTypeNames == listOf(VIEW) }?.let { initView = it.toInfo() }
            fragmentData?.methods?.unique { name == "fitSkin" &&
                paramTypeNames.isEmpty() }?.let { fitSkin = it.toInfo() }

            val inputCandidates = dex.classesInPackage(QQ + "ui").filter { data ->
                data.methods.any { it.name == "setHint" &&
                    it.paramTypeNames == listOf(STRING, STRING, "boolean") }
            }
            (inputCandidates.firstOrNull { it.simpleName.contains("SearchInputAnimationView", ignoreCase = true) }
                ?: inputCandidates.singleOrNull()
                ?: inputCandidates.firstOrNull())?.let { candidate ->
                inputView = clazz { name = candidate.name }
                candidate.methods.unique { name == "setHint" &&
                    paramTypeNames == listOf(STRING, STRING, "boolean") }
                    ?.let { animatedHint = it.toInfo() }
                ModuleDiagnostics.event(
                    "dexkitDiscovery",
                    "role=searchInputView candidates=${inputCandidates.size} selected=${candidate.name}",
                )
            }

            val shortcutCandidates = dex.classesInPackage(QQ + "fragment.search.view").filter { data ->
                data.methods.any { it.name == "setData" && it.paramTypeNames == listOf(LIST) }
            }
            (shortcutCandidates.firstOrNull { it.simpleName.contains("SearchFunctionView", ignoreCase = true) }
                ?: shortcutCandidates.singleOrNull()
                ?: shortcutCandidates.firstOrNull())?.let { candidate ->
                shortcutsView = clazz { name = candidate.name }
                candidate.methods.unique { name == "setData" && paramTypeNames == listOf(LIST) }
                    ?.let { shortcuts = it.toInfo() }
                ModuleDiagnostics.event(
                    "dexkitDiscovery",
                    "role=searchShortcutsView candidates=${shortcutCandidates.size} selected=${candidate.name}",
                )
            }
        }
        val entrance = init?.usingFields.orEmpty().map { it.field }.distinctBy { it.descriptor }.singleOrNull {
            it.declaredClassName == init?.declaredClassName && it.typeName == VIEW
        }
        if (init != null && entrance != null) {
            record(SEARCH_YUANBAO, init)
            searchYuanbaoView = entrance.name
        }
        val searchClass = init?.declaredClass ?: dex.classData(QQ + "fragment.search.OnlineSearchFragment")
        record(SEARCH_HINT, searchClass?.methods?.unique {
            signature("android.text.SpannableString", QQ + "business.online.response.gson.SearchResultHintItemGson")
        })
        record(DESKTOP_YUANBAO, anchor(DESKTOP_AI) {
            signature("void", "boolean") && belongsTo("ui.desktopheader.")
        })
    }

    private fun HookInfo.resolveNotificationsAndPreload() {
        record(PUSH_ALL_SONGS, anchor(PUSH_ALL) { signature("void") && belongsTo("business.ad.freemode.push.") })
        record(PUSH_FREE_MODE, anchor(PUSH_FREE) {
            signature("void") && belongsTo("business.ad.freemode.push.") && PUSH_FREE in usingStrings
        })
        record(PUSH_CAR_AD, anchor(PUSH_CAR) {
            signature("void", CONTEXT, "android.app.Notification") && belongsTo("business.ad.carAd.")
        })
        val video = anchor(VIDEO) { signature("void") && belongsTo("qvp.player.config.") }
        val startup = video?.callers?.unique { signature("kotlin.Unit") && belongsTo("boot.task.bootfinish.") }
        if (video != null && startup != null) {
            record(VIDEO_INIT, video)
            record(VIDEO_BOOT_TASK, startup)
        }
        record(WEBVIEW_POOL, anchor(WEBVIEW) {
            signature("void") && declaredClassName.startsWith("com.tencent.qqmusiccommon.xsonic.")
        })
    }

    private fun HookInfo.resolveBadges() {
        // Both Mine headers dispatch to the same envelope view. Match its rendering method, not the unread store.
        val messageUpdate = dex.classData(QQ + "ui.im.MessageCenterView")?.methods?.unique {
            signature("void", "int", "boolean") && callers.any { caller ->
                caller.belongsTo("fragment.mymusic.recommend.") &&
                    "[updateMessageCenterCount] messageCenterCount=" in caller.usingStrings
            }
        }
        record(MINE_MESSAGE_BADGE_UPDATE, messageUpdate)
        val packageName = QQ + "fragment.morefeatures.settings."
        val setting = packageName + "base.Setting"
        val rows = mapOf(SETTING_BADGE_BIND to "SettingView", MESSAGE_BADGE_BIND to "MsgEntryView")
        for ((target, name) in rows) {
            val bind = dex.classData(packageName + "view." + name)?.methods?.unique {
                this.name == "setSetting" && signature("void", setting)
            } ?: continue
            val rowMethods = listOf(bind) + bind.invokes.filter { it.declaredClassName == bind.declaredClassName }
            val fields = rowMethods.flatMap { method -> method.usingFields.map { it.field } }
                .filter { it.declaredClassName == bind.declaredClassName }
                .distinctBy { it.descriptor }
            val dot = bind.usingFields.map { it.field }.distinctBy { it.descriptor }.singleOrNull {
                it.declaredClassName == bind.declaredClassName && it.typeName == "android.widget.ImageView"
            } ?: findRedDotField(bind)
            val badge = fields.singleOrNull { it.typeName == QQ + "fragment.morefeatures.ui.BadgeView" }
            if (dot == null && badge == null) continue
            record(target, bind)
            settingsBadgeFields[target] = listOfNotNull(dot?.name, badge?.name)
        }
    }

    private fun findRedDotField(bind: MethodData): FieldData? {
        // Row binds multiple ImageViews; take the field written right after reading red_dot.
        return bind.declaredClass?.methods.orEmpty()
            .filter { it.name == "<init>" || it.signature("void", CONTEXT) }
            .mapNotNull { initializer ->
                val accesses = initializer.usingFields
                val resource = accesses.indexOfFirst {
                    it.field.name == "red_dot" && it.field.typeName == "int" && it.usingType == FieldUsingType.Read
                }
                if (resource < 0) return@mapNotNull null
                val next = accesses.getOrNull(resource + 1) ?: return@mapNotNull null
                next.field.takeIf {
                    next.usingType == FieldUsingType.Write && it.declaredClassName == bind.declaredClassName &&
                        it.typeName == "android.widget.ImageView"
                }
            }
            .distinctBy { it.descriptor }
            .singleOrNull()
    }

    private fun HookInfo.resolveNetworkReminder() {
        val setter = anchor(SET_REMINDER) {
            declaredClassName.startsWith("com.tencent.qqmusicplayerprocess.servicenew.") &&
                signature("void", "boolean") && NETWORK_REMINDER_KEY in usingStrings
        } ?: return
        val owner = setter.declaredClassName
        val click = anchor(NEVER_REMIND) {
            declaredClassName.startsWith("com.tencent.qqmusicplayerprocess.network.") &&
                name == "onClick" && signature("void", VIEW) &&
                invokes.any { it.descriptor == setter.descriptor }
        } ?: return
        record(NETWORK_NEVER_REMIND_CLICK, click)
        val instance = click.invokes.unique {
            declaredClassName == owner && Modifier.isStatic(modifiers) && signature(owner)
        } ?: return
        record(NETWORK_PREFS_INSTANCE, instance)
        val getter = anchor(GET_REMINDER) {
            declaredClassName == owner && signature("boolean") && NETWORK_REMINDER_KEY in usingStrings
        } ?: return
        record(NETWORK_REMIND_OFF, getter)
        // 从设置页读取路径确认宿主实际使用的存储，避免另开同名偏好文件。
        val prefs = getter.usingFields.map { it.field }.distinctBy { it.descriptor }.singleOrNull {
            it.declaredClassName == owner && it.typeName == "android.content.SharedPreferences" &&
                Modifier.isStatic(it.modifiers)
        } ?: return
        if (setter.usingFields.none { it.field.descriptor == prefs.descriptor }) return
        networkReminderPrefs = prefs.name
    }

    private fun HookInfo.resolveAudio() {
        record(AUDIO_MAX_PRELOAD, anchor(AUDIO_COUNT) { signature("int") })
        record(AUDIO_NEXT_NEXT, anchor(AUDIO_NEXT) { signature("void") })
    }

    private fun HookInfo.resolveDownloadFilename() {
        val download = anchor(DOWNLOAD_SONG) {
            declaredClassName.startsWith("com.tencent.qqmusiccommon.storage.") && signature(STRING, SONG, STRING)
        } ?: return
        val formatter = download.invokes.unique {
            declaredClassName.startsWith("com.tencent.qqmusiccommon.storage.") &&
                signature(STRING, STRING, STRING, STRING)
        } ?: return
        record(DOWNLOAD_SONG_NAME, download)
        record(DOWNLOAD_FILENAME_FORMAT, formatter)
    }

    internal fun anchor(text: String, predicate: MethodData.() -> Boolean) =
        anchors[text]?.unique(predicate)

    internal fun Iterable<MethodData>.unique(predicate: MethodData.() -> Boolean) =
        filter(predicate).distinctBy { it.descriptor }.singleOrNull()

    internal fun MethodData.signature(result: String, vararg params: String) =
        returnTypeName == result && paramTypeNames == params.asList()

    internal fun MethodData.belongsTo(packagePrefix: String) = declaredClassName.startsWith(QQ + packagePrefix)

    internal fun HookInfo.record(target: FeatureMethod, match: MethodData?) {
        if (match == null) return
        featureMethods[target] = LocatedHostMethod(match.declaredClassName, match.name, match.paramTypeNames)
    }
}
