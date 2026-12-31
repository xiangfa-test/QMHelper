@file:Suppress("UNCHECKED_CAST")

package me.kofua.qmhelper.data

import java.io.Serializable

fun clazz(action: Class.() -> Unit) = Class().apply(action)
fun method(action: Method.() -> Unit) = Method().apply(action)
fun field(action: Field.() -> Unit) = Field().apply(action)

val defClazz = clazz { }
val defMethod = method { }
val defField = field { }

sealed class Element(var name: String = "") : Serializable
class Class : Element()
class Field : Element()
class Method(var paramTypes: Array<String> = arrayOf()) : Element()

sealed class ClassInfo(var clazz: Class = defClazz) : Serializable

class BaseFragment(var resume: Method = defMethod) : ClassInfo()

class MinePullEntrance(var canPull: Method = defMethod) : ClassInfo()

/** Search page host classes and methods. Owners are discovered independently because the
 * search input and shortcut row live outside the fragment class. */
class SearchPage : ClassInfo() {
    var fragment: Class = defClazz
    var inputView: Class = defClazz
    var shortcutsView: Class = defClazz
    var animatedHint: Method = defMethod
    var initialData: Method = defMethod
    var initView: Method = defMethod
    var fitSkin: Method = defMethod
    var shortcuts: Method = defMethod
}

/** 首页顶部 tab（21.x）：HomePageFragment#h5(x0) 是 tab 加入前的闸门，x0.h()=tabId，x0.f()=nativeLoadId。 */
class HomeTopTab : ClassInfo() {
    /** timeline HomePageFragment#h5(x0):Boolean —— 单个 tab 加入前的闸门。 */
    var addTab: Method = defMethod
    /** x0#h():String —— tabId。 */
    var tabId: Method = defMethod
    /** x0#f():Int —— nativeLoadId（老版本 tab id 语义）。 */
    var nativeId: Method = defMethod
    var title: Method = defMethod
}

class MainDesktopHeader : ClassInfo() {
    var addTabById: Method = defMethod
    var addTabByName: Method = defMethod
    var showMusicWorld: Method = defMethod
}

class Setting : ClassInfo() {
    var with: Method = defMethod
    var type: Field = defField
    var title: Field = defField
    var rightDesc: Field = defField
    var redDotListener: Field = defField
    var builder: SettingBuilder = SettingBuilder()
    var switchListener: SwitchListener = SwitchListener()
    var baseSettingFragment: BaseSettingFragment = BaseSettingFragment()
    var nativeUi: NativeSettingUi = NativeSettingUi()
    var baseSettingPack: BaseSettingPack = BaseSettingPack()
    var baseSettingProvider: BaseSettingProvider = BaseSettingProvider()
    var drawerSettingPack: DrawerSettingPack = DrawerSettingPack()
}

class SettingBuilder : ClassInfo() {
    var build: Method = defMethod
    var type: Field = defField
    var title: Field = defField
    var rightDesc: Field = defField
    var summary: Field = defField
    var switchListener: Field = defField
    var clickListener: Field = defField
}

class SwitchListener : ClassInfo() {
    var isSwitchOn: Method = defMethod
    var onSwitchStatusChange: Method = defMethod
}

class BaseSettingFragment : ClassInfo() {
    var settingPackage: Method = defMethod
    var title: Method = defMethod
}

/** 21.x 原生设置页动态子类定位：fragmentClass/packageClass 为类名字符串，由 proxy.kt 运行时加载，方法名未混淆。 */
class NativeSettingUi : ClassInfo() {
    var fragmentClass: String = ""
    var settingPackageMethod: String = "settingPackage"
    var titleMethod: String = "title"
    var packageClass: String = ""
    var createSettingProviderMethod: String = "createSettingProvider"
    /** Runtime names discovered from the native settings package constructor contract. */
    var eventClass: String = ""
    var providerClass: String = ""
}
class BaseSettingPack : ClassInfo() {
    var createSettingProvider: Method = defMethod
    var host: Field = defField
}

class BaseSettingProvider : ClassInfo() {
    var create: Method = defMethod
    var getSetting: Method = defMethod
}

class DrawerSettingPack : ClassInfo() {
    var createSettingProvider: Method = defMethod
    var initKolEnter: Method = defMethod
    /** 21.x：抽屉设置包的刷新方法（方法体里有 `refreshSettingList: FORCE REFRESH`），入口靠它补。 */
    var refresh: Method = defMethod
}

class PersonalEntryView : ClassInfo() {
    var update: Method = defMethod
    var rightDescView: Field = defField
    var redDotView: Field = defField
}

class BannerTips(var showStyledToast: Method = defMethod) : ClassInfo()

class SettingFragment : ClassInfo() {
    var resume: Method = defMethod
    var settingList: Field = defField
}

class UserInfoHolder(var showBubble: Method = defMethod) : ClassInfo()

class TopAreaDelegate : ClassInfo() {
    var initLiveGuide: Method = defMethod
    var showCurListen: Method = defMethod
    var showShareGuide: Method = defMethod
}

class SpManager(var get: Method = defMethod) : ClassInfo()

class AppStarterActivity : ClassInfo() {
    var doOnCreate: Method = defMethod
    var addSecondFragment: Method = defMethod
    var showMessageDialog: Method = defMethod
}

class JsonRespParser(var parseModuleItem: Method = defMethod) : ClassInfo()

class Gson : ClassInfo() {
    var fromJson: Method = defMethod
    var toJson: Method = defMethod
    var jsonObject: Class = defClazz
}

class UiModeManager(var isThemeForbid: Method = defMethod) : ClassInfo()

class FavoriteTopPromo(var show: Method = defMethod, var hide: Method = defMethod) : ClassInfo()

class AudioStreamEKeyManager : ClassInfo() {
    var instance: Field = defField
    var getFileEKey: Method = defMethod
}

class EKeyDecryptor : ClassInfo() {
    var instance: Field = defField
    var decryptFile: Method = defMethod
}

/** Classes used by the download completion callback. Names are discovered from DexKit. */
class DownloadHooks : ClassInfo() {
    var task: Class = defClazz
    var pathGetter: Method = defMethod
    var listener: Class = defClazz
    var listenerFinish: Method = defMethod
    var manager: Class = defClazz
    var managerHandle: Method = defMethod
}

/** The host table that keeps the eKey for downloaded files. */
class EKeyTable : ClassInfo() {
    var instance: Field = defField
    var query: Method = defMethod
}

class BottomTipController(var updateBottomTips: Method = defMethod) : ClassInfo()

class VideoViewDelegate(var onResult: Method = defMethod) : ClassInfo()

class GenreViewDelegate(var onBind: Method = defMethod) : ClassInfo()

class UserGuideViewDelegate(var showUserGuide: Method = defMethod) : ClassInfo()

class TopSongViewDelegate(var onBind: Method = defMethod) : ClassInfo()

class DataPlugin : ClassInfo() {
    var handleJsRequest: Method = defMethod
    var runtime: Field = defField
    var activity: Method = defMethod
}

class AlbumIntroViewHolder : ClassInfo() {
    var onHolderCreated: Method = defMethod
    var tvAlbumDetail: Field = defField
    var lastTextContent: Field = defField
}

class AlbumTagViewHolder(var onHolderCreated: Method = defMethod) : ClassInfo()

class SettingView : ClassInfo() {
    var setSetting: Method = defMethod
    var setLastClickTime: Method = defMethod
}

/** RecyclerView adapter used by the host's MoreFeaturesFragment settings list. */
class MoreSettingsAdapter : ClassInfo() {
    var list: Field = defField
    var spacerHolder: Class = defClazz
}

class StorageUtils(var getVolumes: Method = defMethod) : ClassInfo()

class SkinManager(var getSkinId: Method = defMethod) : ClassInfo()

class AdResponseDataItem(var getAds: List<Method> = listOf()) : ClassInfo()

class AdResponseData(var item: List<AdResponseDataItem> = listOf()) : Serializable

class JceResponseConverter(var parse: Method = defMethod) : ClassInfo()

class WebRequestHeaders : ClassInfo() {
    var instance: Field = defField
    var getCookies: Method = defMethod
    var getUA: Method = defMethod
}

class UserManager : ClassInfo() {
    var get: Method = defMethod
    var getMusicUin: Method = defMethod
    var isLogin: Method = defMethod
}

class BannerManager(var requestAd: Method = defMethod) : ClassInfo()

class VipWeakReminder(var showDialog: Method = defMethod) : ClassInfo()

enum class FeatureMethod {
    LITE_SPLASH, LITE_HOT_SPLASH, LITE_PRELOAD, LITE_HOME_VIP,
    LITE_HOME_FLOAT, LITE_FREE_TAB, LITE_BELT, LITE_QUICK,
    LITE_VIP_CARD, LITE_VIP_EXPIRE, LITE_AUDIO_VIP, LITE_MINE_BANNER,
    LITE_COIN, LITE_DUNNING, LITE_REWARD_FLOAT, LITE_FAVOR_AD,
    LITE_FAVOR_GUIDE, LITE_HOT_WORDS, LITE_SEARCH_TOOLS, LITE_SEARCH_FREE,
    LITE_PLAYER_AD, LITE_PLAYER_VIP, LITE_FAVOR_ANIM, LITE_PLAYER_TIP,
    LITE_AUTO_TIP, LITE_BUBBLE, LITE_MINI_GUIDE, LITE_QUALITY,
    LITE_RETAIN, LITE_DOT, LITE_ACCOMPANY_DOT, LITE_WIDGET,
    LITE_PLAYLIST, LITE_PAUSE, LITE_SETTINGS, LITE_SETTINGS_ROW,
    LITE_SETTINGS_VIEW, LITE_SETTINGS_ONLINE, LITE_SETTINGS_OFFLINE,
    LITE_SETTINGS_SWITCH, LITE_SETTINGS_TIP, LITE_SETTINGS_SECTION,

    PET_ENABLED, PET_STYLE, PET_SCENE,
    AD_BANNER_REQUEST, AD_BANNER_READY, AD_MASK_SHOW, AD_TOP_INSERT, AD_FOCUS_INSERT,
    AD_PLAYER_COMMERCIAL, AD_PLAYER_UNION, AD_LONG_PROMPT,
    WIDGET_FOLDER, WIDGET_FAVOR, WIDGET_RECENT, WIDGET_RECOGNIZE,
    COMMENT_AD_VIEW_LOADED, COMMENT_AD_MANAGER_LOADED,
    HOME_AD_LOADED, MINE_AD_INSERT, MINE_AD_BANNER, FREE_LISTEN_DIALOG, FREE_LISTEN_ROUTE,
    SERVER_POPUP_QUERY, SERVER_POPUP_SCHEDULED, SERVER_POPUP_KUIKLY, POPUP_REWARD_FETCH,
    GREEN_TRIAL_DIALOG, GREEN_TRIAL_RESET, GREEN_TRIAL_RENDER, GREEN_TRIAL_ABORT, UNIVERSAL_TRIAL_RESPONSE,
    SINGER_LIGHT_BIND, SINGER_LIGHT_REFRESH, SINGER_MEDAL_ROW,
    SINGER_HEADER_BANNER,
    MINE_PROMO_PRIMARY, MINE_PROMO_SECONDARY,
    MINE_ICONS_MEASURE_20, MINE_ICONS_MEASURE_21, MINE_ICON_VIP, MINE_ICON_MEDAL,
    DESKTOP_FREE_ENTRY_UPDATE, DESKTOP_FREE_ENTRY_VIEW, DESKTOP_FREE_ENTRY_REFRESH,
    HOME_EARNING_INIT, HOME_EARNING_UPDATE, BOTTOM_NAV_REFRESH,
    NETWORK_NEVER_REMIND_CLICK, NETWORK_PREFS_INSTANCE, NETWORK_REMIND_OFF,
    COIN_POPUP_STRATEGY, COIN_POPUP_PUSH,
    HOME_VIP_PLACE, HOME_VIP_INSERT, HOME_VIP_DIALOG, LONG_AUDIO_BANNER, LONG_AUDIO_DIALOG,
    MINIBAR_SHOW, MINIBAR_DISMISS, MINIBAR_TEXT,
    SEARCH_HINT, SEARCH_YUANBAO, DESKTOP_YUANBAO, PLAYER_MENU_BUILD, PLAYER_MENU_OVERRIDE,
    HOME_AD_REFRESH, HOME_RADIO_REFRESH, HOME_SEARCH_REFRESH_EVENT, HOME_REFRESH_MESSAGE_TYPE,
    PUSH_ALL_SONGS, PUSH_FREE_MODE, PUSH_CAR_AD,
    VIDEO_INIT, VIDEO_BOOT_TASK, WEBVIEW_POOL,
    PLAYER_EARNING, PLAYER_SKIN_VIEW, PLAYER_SKIN_GUIDE, PLAYER_SKIN_BIND, PLAYER_SKIN_UPDATE,
    PLAYER_SHARE_GUIDE, CURRENT_LISTEN, FORTUNE_BIND, FORTUNE_CHILDREN, FORTUNE_COPY, FORTUNE_STYLE, FORTUNE_EXTRA,
    SETTING_BADGE_BIND, MESSAGE_BADGE_BIND, MINE_MESSAGE_BADGE_UPDATE, SPLASH_SELECT, SPLASH_PUBLISH,
    SPLASH_COLD_STAGE, SPLASH_COLD_VIEW, SPLASH_WARM_ACTIVITY, SPLASH_WARM_OVERLAY,
    AUDIO_MAX_PRELOAD, AUDIO_NEXT_NEXT,
    VIDEO_SWIPE_UPDATE, LIGHT_EFFECT_STORE, LIGHT_EFFECT_READ, LIGHT_EFFECT_WRITE,
    DOWNLOAD_SONG_NAME, DOWNLOAD_FILENAME_FORMAT, INTERACTIVE_AD_DEFAULT_READ,
    GREEN_TRIAL_NATIVE_RESPONSE, SPLASH_COLD_ELIGIBILITY,
    GREEN_TRIAL_HYBRID_SHOW, GREEN_TRIAL_HYBRID_ENTRY, GREEN_TRIAL_HYBRID_BUNDLE, GREEN_TRIAL_HYBRID_ERROR,
    GREEN_TRIAL_HYBRID_LAUNCH, GREEN_TRIAL_HYBRID_ACTIVITY, GREEN_TRIAL_HYBRID_LOAD,
    GREEN_TRIAL_REWARD_CALLBACK, GREEN_TRIAL_REWARD_PAYLOAD, GREEN_TRIAL_REWARD_PAGER, GREEN_TRIAL_CLOSE_PAGER,
}

class LocatedHostMethod(val owner: String, val name: String, val parameters: List<String>) : Serializable

class HookInfo : Serializable {
    /** Host class names discovered by DexKit. Keys are semantic roles, values are runtime names. */
    val hostClasses = HashMap<String, String>()
    /** Host WebView callback implementations. Framework WebViewClient classes stay in QmLocators. */
    val webPageClients = ArrayList<String>()
    val liteViews = HashMap<FeatureMethod, String>()
    val featureMethods = HashMap<FeatureMethod, LocatedHostMethod>()
    val settingsBadgeFields = HashMap<FeatureMethod, List<String>>()
    var networkReminderPrefs: String = ""
    var greenTrialQueueId: String = ""
    var greenTrialBannerOwner: String = ""
    var searchYuanbaoView: String = ""
    var homeRadioRefreshPending: String = ""
    var baseFragment: BaseFragment = BaseFragment()
    var searchPage: SearchPage = SearchPage()
    var splashAdapter: Class = defClazz
    var minePullEntrance: MinePullEntrance = MinePullEntrance()
    var mineHeader: Class = defClazz
    var mineProfileCard: Class = defClazz
    var homeTopTab: HomeTopTab = HomeTopTab()
    var mainDesktopHeader: MainDesktopHeader = MainDesktopHeader()
    var setting: Setting = Setting()
    var personalEntryView: PersonalEntryView = PersonalEntryView()
    var bannerTips: BannerTips = BannerTips()
    var settingFragment: SettingFragment = SettingFragment()
    var userInfoHolder: UserInfoHolder = UserInfoHolder()
    var topAreaDelegate: TopAreaDelegate = TopAreaDelegate()
    var vipWeakReminder: VipWeakReminder = VipWeakReminder()
    var spManager: SpManager = SpManager()
    var appStarterActivity: AppStarterActivity = AppStarterActivity()
    var modeFragment: Class = defClazz
    var jsonRespParser: JsonRespParser = JsonRespParser()
    var gson: Gson = Gson()
    var uiModeManager: UiModeManager = UiModeManager()
    var favoriteTopPromo: FavoriteTopPromo = FavoriteTopPromo()
    var eKeyManager: AudioStreamEKeyManager = AudioStreamEKeyManager()
    var eKeyDecryptor: EKeyDecryptor = EKeyDecryptor()
    var eKeyTable: EKeyTable = EKeyTable()
    var downloadHooks: DownloadHooks = DownloadHooks()
    var bottomTipController: BottomTipController = BottomTipController()
    var videoViewDelegate: VideoViewDelegate = VideoViewDelegate()
    var genreViewDelegate: GenreViewDelegate = GenreViewDelegate()
    var userGuideViewDelegate: UserGuideViewDelegate = UserGuideViewDelegate()
    var topSongViewDelegate: TopSongViewDelegate = TopSongViewDelegate()
    var dataPlugin: DataPlugin = DataPlugin()
    var albumIntroViewHolder: AlbumIntroViewHolder = AlbumIntroViewHolder()
    var albumTagViewHolder: AlbumTagViewHolder = AlbumTagViewHolder()
    var settingView: SettingView = SettingView()
    var moreSettingsAdapter: MoreSettingsAdapter = MoreSettingsAdapter()
    var storageVolume: Class = defClazz
    var storageUtils: StorageUtils = StorageUtils()
    var vipAdBarData: Class = defClazz
    var skinManager: SkinManager = SkinManager()
    var adResponseData: AdResponseData = AdResponseData()
    var jceRespConverter: JceResponseConverter = JceResponseConverter()
    var webRequestHeaders: WebRequestHeaders = WebRequestHeaders()
    var userManager: UserManager = UserManager()
    var bannerManager: BannerManager = BannerManager()
}
