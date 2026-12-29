package me.kofua.qmhelper.host

import android.content.Context
import android.view.View
import me.kofua.qmhelper.BuildConfig
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.data.FeatureMethod.*
import me.kofua.qmhelper.data.HookInfo
import me.kofua.qmhelper.data.LocatedHostMethod
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.lookupExactMethod
import java.io.File

internal const val LITE = "com.tencent.qqmusiclite."
internal enum class LiteAction { VIEW, VOID, BOOLEAN, COLD, RESUME, PAUSE, SETTINGS }

internal data class LiteTarget(
    val id: FeatureMethod,
    val title: String,
    val relativeClass: String,
    val method: String = "",
    val action: LiteAction = LiteAction.VIEW,
    val parameters: List<String> = emptyList(),
) {
    val enabledByDefault = id in setOf(
        LITE_SPLASH, LITE_HOT_SPLASH, LITE_PRELOAD, LITE_BELT, LITE_FAVOR_AD, LITE_PLAYER_AD,
    )
    fun accepts(spec: LocatedHostMethod): Boolean =
        action != LiteAction.VIEW && spec.owner == owner && spec.parameters == parameters &&
            spec.name.isNotEmpty() && (id == LITE_WIDGET || spec.name == method)

    val feature = when (id) {
        LITE_SETTINGS -> "通用设置中的 Q 音助手入口"
        LITE_SETTINGS_ROW -> "通用设置原生选项"
        LITE_PAUSE -> "离开歌单页恢复刷新率"
        else -> title
    }
    val owner get() = LITE + relativeClass
    val key = "mi_" + id.name.lowercase()
    val returnType get() = if (id == LITE_SETTINGS_VIEW) "android.view.View" else when (action) {
        LiteAction.BOOLEAN -> "boolean"
        LiteAction.COLD -> LITE + "business.splashad.data.enums.Enable"
        else -> "void"
    }
}

// 只挂通用设置 Fragment。选项直接调用宿主 Compose 组件，不拦截其他页面的共用组件。
private const val COMPOSER = "androidx.compose.runtime.Composer"
internal val liteSettingsTarget = LiteTarget(
    LITE_SETTINGS, "", "ui.settings.NormalSettingFragment", "SettingTitleBar", LiteAction.SETTINGS,
    listOf("java.lang.String", COMPOSER, "int"),
)
internal val liteSettingsRow = LiteTarget(
    LITE_SETTINGS_ROW, "", "ui.settings.SettingComposeBaseKt", "SettingItemWithTextArrow", LiteAction.SETTINGS,
    listOf("java.lang.String", "java.lang.String", "java.lang.Integer", "kotlin.jvm.functions.Function0", COMPOSER, "int", "int"),
)
internal val litePageMethods = listOf(
    LiteTarget(LITE_SETTINGS_VIEW, "", liteSettingsTarget.relativeClass, "onCreateView", LiteAction.SETTINGS,
        listOf("android.view.LayoutInflater", "android.view.ViewGroup", "android.os.Bundle")),
    LiteTarget(LITE_SETTINGS_ONLINE, "", liteSettingsTarget.relativeClass, "onLineNormalSettingPage", LiteAction.SETTINGS,
        listOf(COMPOSER, "int")),
    LiteTarget(LITE_SETTINGS_OFFLINE, "", liteSettingsTarget.relativeClass, "offLineNormalSettingPage", LiteAction.SETTINGS,
        listOf(COMPOSER, "int")),
    LiteTarget(LITE_SETTINGS_SWITCH, "", liteSettingsRow.relativeClass, "SettingItemWithSwitch", LiteAction.SETTINGS,
        listOf("java.lang.String", "boolean", "kotlin.jvm.functions.Function1", COMPOSER, "int")),
    LiteTarget(LITE_SETTINGS_TIP, "", liteSettingsRow.relativeClass, "SettingTipTextTextWithSwitch", LiteAction.SETTINGS,
        listOf("java.lang.String", "java.lang.String", "boolean", "kotlin.jvm.functions.Function1", COMPOSER, "int")),
    LiteTarget(LITE_SETTINGS_SECTION, "", liteSettingsRow.relativeClass, "SettingDividerWithText", LiteAction.SETTINGS,
        listOf("java.lang.String", COMPOSER, "int")),
)
private val settingsMethods = listOf(liteSettingsTarget, liteSettingsRow) + litePageMethods

// 仅包含 QQMusicLite 自有的展示入口。奖励广告、登录、支付、播放资格和小米播放器不在此表。
internal val liteTargets = listOf(
    liteSettingsTarget,
    LiteTarget(LITE_SPLASH, "隐藏开屏推广", "business.splashad.ams.AmsGlobal", "isNeedSplashAd", LiteAction.COLD, listOf("android.content.Intent")),
    LiteTarget(LITE_HOT_SPLASH, "隐藏热启动推广", "business.splashad.ams.AmsGlobal", "checkHotSplash", LiteAction.VOID, listOf("android.app.Activity")),
    LiteTarget(LITE_PRELOAD, "跳过开屏广告预加载", "business.splashad.ams.AmsDelegate", "preloadAd", LiteAction.VOID),
    LiteTarget(LITE_HOME_VIP, "隐藏首页会员入口", "activity.main.viewmodel.MainActivityViewModel", "requestHomeVipEntry", LiteAction.VOID),
    LiteTarget(LITE_HOME_FLOAT, "隐藏首页活动浮窗", "activity.main.viewmodel.MainActivityViewModel", "requestMainFloatPromoteInfo", LiteAction.VOID),
    LiteTarget(LITE_FREE_TAB, "隐藏底部免费听歌入口", "activity.MainActivity", "shouldShowBottomFreeModeTab", LiteAction.BOOLEAN, listOf("boolean")),
    LiteTarget(LITE_BELT, "隐藏首页横幅广告", "ad.view.AdBeltView"),
    LiteTarget(LITE_QUICK, "隐藏快听推广", "fragment.home.quickplay.QuickPlayAdView"),
    LiteTarget(LITE_VIP_CARD, "隐藏首页会员推广卡", "fragment.home.view.VipEntryCard"),
    LiteTarget(LITE_VIP_EXPIRE, "隐藏会员到期推广卡", "fragment.home.view.VipExpirationCard"),
    LiteTarget(LITE_AUDIO_VIP, "隐藏长音频开通会员卡", "fragment.home.view.LongAudioOpenSVipCard"),
    LiteTarget(LITE_MINE_BANNER, "隐藏我的页推广横幅", "fragment.my.view.BannerConstraintLayout"),
    LiteTarget(LITE_COIN, "隐藏我的页金币区", "ui.LoginLayoutViewHolder", "canShowMineCoinAreaByLocalState", LiteAction.BOOLEAN),
    LiteTarget(LITE_DUNNING, "隐藏会员续费提醒", "ui.MyVipDunningView"),
    LiteTarget(LITE_REWARD_FLOAT, "隐藏任务悬浮入口", "acttask.ActiveFloatDragLayout"),
    LiteTarget(LITE_FAVOR_AD, "隐藏收藏歌单推广", "ui.favor.MyFavorPlayListAdView"),
    LiteTarget(LITE_FAVOR_GUIDE, "隐藏收藏引导条", "manager.FavorManager", "showFavorGuideBar", LiteAction.BOOLEAN, listOf("android.content.Context", "android.view.View", "boolean", "boolean", "boolean", "int")),
    LiteTarget(LITE_HOT_WORDS, "隐藏搜索热词卡片", "fragment.search.view.SearchHotWordCardsView"),
    LiteTarget(LITE_SEARCH_TOOLS, "隐藏搜索快捷功能", "fragment.search.view.SearchFunctionEntriesView"),
    LiteTarget(LITE_SEARCH_FREE, "隐藏搜索免费听歌入口", "fragment.search.searchresult.view.SearchFreeModeActionView"),
    LiteTarget(LITE_PLAYER_AD, "隐藏播放页广告卡", "activity.player.song.PlayerSongFragment", "showPlayerAdCard", LiteAction.VOID, listOf("android.widget.LinearLayout", "androidx.cardview.widget.CardView")),
    LiteTarget(LITE_PLAYER_VIP, "隐藏播放页会员提示", "activity.player.song.PlayerSongViewModel", "checkNeedNonVipTips", LiteAction.BOOLEAN),
    LiteTarget(LITE_FAVOR_ANIM, "隐藏播放页收藏引导", "activity.player.PlayerFavorViewDelegate", "tryShowFavorGuideAnim", LiteAction.VOID, listOf("boolean", "boolean")),
    LiteTarget(LITE_PLAYER_TIP, "隐藏播放页听歌提示", "activity.player.song.PlayerSongFragment", "showListenTips", LiteAction.VOID),
    LiteTarget(LITE_AUTO_TIP, "隐藏自动播放提示", "activity.player.song.PlayerSongFragment", "showAutoPlayTip", LiteAction.VOID),
    LiteTarget(LITE_BUBBLE, "隐藏迷你播放栏气泡", "ui.minibar.MinibarBubbleManager", "tryShowBubble", LiteAction.VOID, listOf("com.tencent.qqmusic.core.song.SongInfo", "java.lang.String", "int", "java.lang.String")),
    LiteTarget(LITE_MINI_GUIDE, "隐藏迷你播放栏引导", "ui.minibar.NewMiniBarGuideHelper", "showGuide", LiteAction.VOID, listOf("com.tencent.qqmusiclite.ui.minibar.MiniBarController")),
    LiteTarget(LITE_QUALITY, "隐藏音质试用气泡", "ui.minibar.utils.BubbleQualityOrDtsConfig", "canShowExcellentTryBubble", LiteAction.BOOLEAN, listOf("int")),
    LiteTarget(LITE_RETAIN, "隐藏返回前台的免费听歌挽留弹窗", "manager.BackgroundMusicManager", "shouldRequestFreeModeRetainMergePopupOnForeground", LiteAction.BOOLEAN),
    LiteTarget(LITE_DOT, "隐藏关于页红点", "ui.settings.MoreSettingViewModel", "isAboutQQMusicShowRedDot", LiteAction.BOOLEAN),
    LiteTarget(LITE_ACCOMPANY_DOT, "隐藏伴奏入口红点", "activity.player.accompany.PlayerVocalAccomAdjustManager", "showRedDotOnScene", LiteAction.BOOLEAN, listOf("java.lang.String")),
    LiteTarget(LITE_WIDGET, "隐藏桌面组件引导", "business.widgetguide.WidgetGuideFrequencyController", "", LiteAction.BOOLEAN, listOf("com.tencent.qqmusiclite.business.widgetguide.WidgetGuideFrequencyController\$PopupScope", "boolean")),
    LiteTarget(LITE_PLAYLIST, "歌单页高刷新率（实验）", "fragment.detail.PlaylistDetailFragment", "onResume", LiteAction.RESUME),
    LiteTarget(LITE_PAUSE, "", "fragment.detail.PlaylistDetailFragment", "onPause", LiteAction.PAUSE),
)
internal val litePreferenceKeys = liteTargets.filter { it.title.isNotEmpty() }.map { it.key }.toSet()
internal val liteLocators = liteTargets + liteSettingsRow + litePageMethods

internal object MiLiteDiscovery {
    // 首次确认使用声明前只解析入口，不初始化其他功能或写入宿主缓存。
    fun settingsEntry(loader: ClassLoader) = discover(loader, settingsMethods)

    fun load(app: Context): HookInfo {
        val apk = app.applicationInfo
        val cache = HookInfoCache(File(app.noBackupFilesDir, "qmhelper_lite.dat"))
        val key = runCatching {
            val paths = listOf(apk.sourceDir) + apk.splitSourceDirs.orEmpty()
            BuildConfig.HOOK_LOCATOR_REVISION + ":" + apkDexFingerprint(paths.map(::File))
        }.getOrNull()
        if (key != null) runCatching { cache.read(key) }.getOrNull()?.let {
            Log.i("QQMusicLite：定位缓存命中")
            return it
        }
        val info = discover(app.classLoader, liteLocators)
        if (key != null && info.featureMethods.size + info.liteViews.size == liteLocators.size) {
            runCatching { cache.write(key, info) }.onFailure { Log.w("QQMusicLite：缓存保存失败") }
        }
        return info
    }

    private fun discover(loader: ClassLoader, targets: List<LiteTarget>): HookInfo {
        val info = HookInfo()
        for (target in targets) {
            runCatching {
                val owner = Class.forName(target.owner, false, loader)
                if (target.action == LiteAction.VIEW) {
                    if (View::class.java.isAssignableFrom(owner)) info.liteViews[target.id] = owner.name
                } else {
                    // 组件引导频率判断的方法名已混淆，按专用 PopupScope 和布尔参数唯一定位。
                    val match = if (target.id == LITE_WIDGET) {
                        owner.declaredMethods.singleOrNull { candidate ->
                            candidate.returnType.name == target.returnType &&
                                candidate.parameterTypes.map { it.name } == target.parameters
                        }
                    } else owner.lookupExactMethod(target.method, target.parameters.toTypedArray())
                    if (match == null || match.declaringClass != owner || match.returnType.name != target.returnType ||
                        match.parameterTypes.map { it.name } != target.parameters) return@runCatching
                    info.featureMethods[target.id] = LocatedHostMethod(owner.name, match.name, target.parameters)
                }
            }.onFailure { Log.w("QQMusicLite：${target.id} 定位失败 ${it.javaClass.simpleName}") }
        }
        return info
    }
}
