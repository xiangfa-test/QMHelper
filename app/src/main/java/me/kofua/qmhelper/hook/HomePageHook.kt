package me.kofua.qmhelper.hook

import android.app.Activity
import android.content.SharedPreferences
import android.view.View
import android.view.ViewGroup
import me.kofua.qmhelper.from
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.data.method
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.ModuleDiagnostics
import me.kofua.qmhelper.utils.from as findHostClass
import me.kofua.qmhelper.utils.findFieldOrNull
import me.kofua.qmhelper.utils.hookBefore
import me.kofua.qmhelper.utils.sPrefs
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/** 首页 /「我的」页 / 播放页的净化项；已创建且无法可靠重建的视图在启动时处理，其余在宿主调用时读取。 */
object HomePageHook : BaseHook("HomePageHook") {
    private val prefs by lazy { sPrefs }


    const val PREF_HIDE_MINE_PULL = "hide_mine_pull_entrance"

    const val PREF_HOME_EARNING = "hide_home_earning_entry"
    const val PREF_MINE_CALENDAR = "hide_mine_calendar_entry"
    const val PREF_MINE_SKIN = "hide_mine_skin_entry"
    const val PREF_DESKTOP_FREE_ENTRY = "hide_desktop_free_listen_entry"
    private const val LEGACY_MINE_FREE_ENTRY = "hide_mine_free_listen_entry"
    private const val LEGACY_HOME_FREE_ENTRY = "hide_home_free_listen_entry"
    const val PREF_FAVORITE_PROMO = "hide_ad_bar"
    const val PREF_FORBID_VIDEO_SWIPE = "forbid_slide"
    var supportsVideoSwipe = false
        private set

    private val mineHeaderConstructor by lazy {
        hookInfo.mineHeader.from(classLoader)?.declaredConstructors?.singleOrNull { constructor ->
            val types = constructor.parameterTypes
            types.size == 3 && Activity::class.java.isAssignableFrom(types[1]) &&
                types[2].simpleName == "MyMusicEntranceAnimationCoordinator"
        }
    }
    private val calendarFields by lazy { mineHeaderFields("g", "h") }
    private val skinFields by lazy { mineHeaderFields("i") }
    private var homeEarningInstalled: Boolean? = null
    private var mineHeaderInstalled: Boolean? = null
    private var desktopFreeEntryInstalled: Boolean? = null
    private var favoritePromoInstalled: Boolean? = null

    private fun mineHeaderFields(vararg names: String) = names.mapNotNull { name ->
        mineHeaderConstructor?.declaringClass?.findFieldOrNull(name)
            ?.takeIf { View::class.java.isAssignableFrom(it.type) }
    }

    private fun homeEarningMethod(host: HostApi) = host.featureMethod(FeatureMethod.HOME_EARNING_INIT)
        ?.takeIf { it.returnType == Void.TYPE }

    private fun hookEarningViewConstructors(host: HostApi): Int {
        var count = 0
        listOf(
            hookInfo.hostClasses["homeEarningLegacyView"],
            hookInfo.hostClasses["homeEarningLegacyPagView"],
            hookInfo.hostClasses["homeEarningView"],
        ).forEach { name ->
            if (name.isNullOrEmpty()) return@forEach
            val owner = name.findHostClass(classLoader) ?: return@forEach
            owner.declaredConstructors.forEach { constructor ->
                if (host.hookAfterConstructor(owner, constructor.parameterTypes) { call ->
                        if (!prefs.getBoolean(PREF_HOME_EARNING, false)) return@hookAfterConstructor
                        (call.thisObject as? View)?.let { view ->
                            view.visibility = View.GONE
                            ModuleDiagnostics.changed("homeEarning", "已隐藏赚钱入口视图 ${owner.name}")
                        }
                    }) count++
            }
            owner.declaredMethods.filter {
                it.name == "setFakeView" && it.parameterTypes.size == 1 &&
                    it.parameterTypes[0] == Boolean::class.javaPrimitiveType
            }.forEach { method ->
                if (host.hookAfter(method) { call ->
                        if (!prefs.getBoolean(PREF_HOME_EARNING, false)) return@hookAfter
                        (call.thisObject as? View)?.let { view ->
                            view.visibility = View.GONE
                            ModuleDiagnostics.changed("homeEarning", "已隐藏赚钱入口视图 ${owner.name} 更新")
                        }
                    }) count++
            }
        }
        if (count > 0) Log.done("首页赚钱入口：已接管视图创建与更新 $count 处")
        return count
    }

    internal fun supportsHomeEarning(host: HostApi) = homeEarningInstalled ?: (
        homeEarningMethod(host) != null || host.featureMethod(FeatureMethod.HOME_EARNING_UPDATE) != null
    )

    internal fun supportsMineCalendar() = mineHeaderInstalled != false && calendarFields.isNotEmpty()

    internal fun supportsMineSkin() = mineHeaderInstalled != false && skinFields.isNotEmpty()

    private class DesktopFreeEntryTarget(
        val page: Field,
        val update: Method,
        val view: Method,
        val refresh: Method,
    )

    private fun desktopFreeEntryTarget(host: HostApi): DesktopFreeEntryTarget? {
        val header = mineHeaderConstructor?.parameterTypes?.firstOrNull() ?: return null
        val update = host.featureMethod(FeatureMethod.DESKTOP_FREE_ENTRY_UPDATE) ?: return null
        val view = host.featureMethod(FeatureMethod.DESKTOP_FREE_ENTRY_VIEW) ?: return null
        val refresh = host.featureMethod(FeatureMethod.DESKTOP_FREE_ENTRY_REFRESH) ?: return null
        if (!update.declaringClass.isAssignableFrom(header) || !view.declaringClass.isAssignableFrom(header) ||
            !View::class.java.isAssignableFrom(view.returnType) || !refresh.declaringClass.isAssignableFrom(view.returnType)
        ) return null
        val page = header.declaredFields.singleOrNull {
            !Modifier.isStatic(it.modifiers) &&
                (it.type == refresh.declaringClass || refresh.declaringClass.isAssignableFrom(it.type))
        }?.apply { isAccessible = true } ?: return null
        return DesktopFreeEntryTarget(page, update, view, refresh)
    }

    internal fun supportsDesktopFreeEntry(host: HostApi): Boolean =
        desktopFreeEntryInstalled ?: (desktopFreeEntryTarget(host) != null)

    // Preserve an explicit opt-out from either legacy switch until the shared switch is changed.
    internal fun desktopFreeEntryDefault(prefs: SharedPreferences): Boolean =
        prefs.getBoolean(LEGACY_HOME_FREE_ENTRY, true) && prefs.getBoolean(LEGACY_MINE_FREE_ENTRY, true)

    private fun favoritePromoMethods(host: HostApi): Pair<Method, Method>? {
        val target = hookInfo.favoriteTopPromo
        val owner = target.clazz.from(classLoader) ?: return null
        val show = host.methodOf(owner, target.show) ?: return null
        val hide = host.methodOf(owner, target.hide) ?: return null
        return show to hide
    }

    internal fun supportsFavoritePromo(host: HostApi) =
        favoritePromoInstalled ?: (favoritePromoMethods(host) != null)

    var supportsMinePullEntrance = false
        private set

    override fun install(host: HostApi) {
        val installed = section("首页与我的入口") {
            hookSearchBarEntrances(host) + hookDesktopFreeEntry(host) + HomeFortuneCard.install(host)
        } + section("我的资料与下拉") {
            MineProfileCard.install(host) + hookMinePull(host) + hookVipBubble(host)
        } + section("我的页铭牌") {
            MineBadges.install(host)
        } + section("直播、分享与滑动") {
            hookLiveGuide(host) + hookShareGuide(host) + hookSlide(host)
        } + section("推广与底部提示") {
            hookAdBar(host) + hookBottomTips(host) + hookCoverAds(host)
        } + section("播放菜单与用户引导") {
            PlayerMenuFilter.install(host) + hookUserGuide(host)
        }

        if (installed > 0) Log.done("首页净化：已接管 $installed 处")
    }

    private fun hookSearchBarEntrances(host: HostApi): Int {
        var count = 0
        count += hookEarningViewConstructors(host)
        var modernInstalled = false
        host.featureMethod(FeatureMethod.HOME_EARNING_UPDATE)?.let { method ->
            val installed = host.hookBefore(method) {
                if (!prefs.getBoolean(PREF_HOME_EARNING, false)) return@hookBefore
                it.result = false
                ModuleDiagnostics.changed("homeEarning", "已阻止新版赚钱入口控制器创建")
            }
            modernInstalled = installed
            if (installed) {
                Log.done("首页：已接管新版赚钱入口控制器")
                count++
            }
        }
        var legacyInstalled = false
        homeEarningMethod(host)?.let { method ->
            // 普通图标和 PAG 变体使用同一个 ViewStub。
            val installed = host.hookBefore(method) {
                if (!prefs.getBoolean(PREF_HOME_EARNING, false)) return@hookBefore
                it.result = null
                ModuleDiagnostics.changed("homeEarning", "已阻止首页赚钱入口创建")
            }
            legacyInstalled = installed
            if (installed) {
                Log.done("首页：已接管赚钱入口")
                count++
            }
        }
        homeEarningInstalled = legacyInstalled || modernInstalled

        if (calendarFields.isEmpty() && skinFields.isEmpty()) return count
        val constructor = mineHeaderConstructor ?: return count
        val installed = host.hookAfterConstructor(constructor.declaringClass, constructor.parameterTypes) { param ->
            val header = param.thisObject ?: return@hookAfterConstructor
            val hideCalendar = prefs.getBoolean(PREF_MINE_CALENDAR, false)
            val hideSkin = prefs.getBoolean(PREF_MINE_SKIN, false)
            fun detach(field: Field, keepAnchor: Boolean = false) {
                val view = field.get(header) as? View ?: return
                val parent = view.parent as? ViewGroup ?: return
                val index = parent.indexOfChild(view)
                parent.removeView(view)
                // 7858 的日历约束指向换肤，换肤再指向消息。保留原约束，避免宿主刷新时重新显示图标。
                if (keepAnchor && view.id != View.NO_ID) {
                    val anchor = View(view.context).apply {
                        id = view.id
                        visibility = View.GONE
                    }
                    parent.addView(anchor, index, view.layoutParams)
                    ModuleDiagnostics.changed("mineSkinAnchor", "保留换肤定位 id=${view.id} parent=${parent.javaClass.name}")
                }
            }
            if (hideCalendar) calendarFields.forEach { detach(it) }
            if (hideSkin) skinFields.forEach { detach(it, keepAnchor = !hideCalendar) }
        }
        mineHeaderInstalled = installed
        if (installed) {
            Log.done("我的页：已接管搜索框右侧入口")
            count++
        }
        return count
    }

    private fun hookDesktopFreeEntry(host: HostApi): Int {
        if (!prefs.getBoolean(PREF_DESKTOP_FREE_ENTRY, desktopFreeEntryDefault(prefs))) return 0
        val target = desktopFreeEntryTarget(host) ?: return 0
        val hiddenViews = WeakHashMap<View, Unit>()
        val refreshInstalled = host.hookAfter(target.refresh) { param ->
            val view = param.thisObject as? View ?: return@hookAfter
            if (view in hiddenViews && view.visibility != View.GONE) view.visibility = View.GONE
        }
        if (!refreshInstalled) {
            desktopFreeEntryInstalled = false
            return 0
        }
        val reported = mutableSetOf<String>()
        val installed = host.hookAfter(target.update) { param ->
            val header = param.thisObject
            if (!target.page.declaringClass.isInstance(header)) return@hookAfter
            val pageName = target.page.get(header)?.javaClass?.simpleName.orEmpty()
            val page = when {
                pageName.contains("Home", ignoreCase = true) -> "首页"
                pageName.contains("Music", ignoreCase = true) || pageName.contains("Mine", ignoreCase = true) -> "我的页"
                else -> "入口"
            }
            val view = target.view.invoke(header) as? View ?: return@hookAfter
            hiddenViews[view] = Unit
            if (view.visibility != View.GONE) {
                view.visibility = View.GONE
                if (ModuleDiagnostics.isRecording()) ModuleDiagnostics.checkHidden("desktopFreeEntry", view)
                if (reported.add(page)) Log.done("$page：已隐藏免费听歌入口")
            }
        }
        desktopFreeEntryInstalled = installed
        return if (installed) 2 else 0
    }

    private fun hookMinePull(host: HostApi): Int {
        val entrance = hookInfo.minePullEntrance
        val owner = entrance.clazz.from(classLoader)
        val canPull = host.methodOf(owner, entrance.canPull) ?: return 0
        if (canPull.returnType != Boolean::class.javaPrimitiveType) return 0

        if (!host.hookBefore(canPull) {
                if (prefs.getBoolean(PREF_HIDE_MINE_PULL, false)) it.result = false
            }) return 0
        supportsMinePullEntrance = true
        Log.done("我的页：已接管顶部下拉活动入口开关")
        return 1
    }

    private fun hookVipBubble(host: HostApi): Int {
        var count = 0
        val holderOwner = hookInfo.userInfoHolder.clazz.from(classLoader)
        if (host.hookBefore(host.methodOf(holderOwner, hookInfo.userInfoHolder.showBubble)) { if (prefs.getBoolean("hide_vip_bubble", false)) it.result = null }) count++

        hookInfo.vipAdBarData.from(classLoader)?.declaredConstructors
            ?.find { it.parameterTypes.let { types -> types.size == 10 && types[8] == Boolean::class.javaPrimitiveType } }
            ?.let { ctor ->
                if (runCatching { ctor.hookBefore { param -> if (prefs.getBoolean("hide_vip_bubble", false)) param.args[8] = true } != null }.getOrDefault(false)) {
                    count++
                }
            }
        return count
    }

    private fun hookLiveGuide(host: HostApi): Int {
        fun enabled() = prefs.getBoolean("purify_live_guide", false)
        val owner = hookInfo.topAreaDelegate.clazz.from(classLoader)
        var count = 0
        if (host.hookBefore(host.methodOf(owner, hookInfo.topAreaDelegate.initLiveGuide)) { if (enabled()) it.result = null }) count++
        if (hookInfo.topAreaDelegate.showCurListen.name.isNotEmpty()) {
            if (host.hookBefore(host.methodOf(owner, hookInfo.topAreaDelegate.showCurListen)) { if (enabled()) it.result = null }) count++
        }
        if (host.hookBefore(host.featureMethod(FeatureMethod.CURRENT_LISTEN)) { if (enabled()) it.result = false }) {
            Log.done("当前收听：已关闭歌曲页和歌词页的在听标签")
            count++
        }
        return count
    }

    private fun hookShareGuide(host: HostApi): Int {
        val show = host.featureMethod(FeatureMethod.PLAYER_SHARE_GUIDE) ?: hookInfo.topAreaDelegate.run {
            if (showShareGuide.name.isEmpty()) return 0
            host.methodOf(clazz.from(classLoader), showShareGuide)
        } ?: return 0
        return if (host.hookBefore(show) {
            if (prefs.getBoolean("purify_share_guide", false)) it.result = null
        }) 1 else 0
    }

    private fun hookSlide(host: HostApi): Int {
        val update = host.featureMethod(FeatureMethod.VIDEO_SWIPE_UPDATE) ?: return 0
        supportsVideoSwipe = host.hookBefore(update) { param ->
            if (prefs.getBoolean(PREF_FORBID_VIDEO_SWIPE, false)) param.args[0] = false
        }
        if (supportsVideoSwipe) Log.done("播放页：已接管上滑视频开关")
        return if (supportsVideoSwipe) 1 else 0
    }

    private fun hookAdBar(host: HostApi): Int {
        val (show, hide) = favoritePromoMethods(host) ?: return 0
        val installed = host.hookBefore(show) { param ->
            if (!prefs.getBoolean(PREF_FAVORITE_PROMO, false)) return@hookBefore
            hide.invoke(param.thisObject)
            param.result = null
        }
        favoritePromoInstalled = installed
        if (installed) Log.done("收藏页：已接管顶部推广横条")
        return if (installed) 1 else 0
    }

    private fun hookBottomTips(host: HostApi): Int {
        val owner = hookInfo.bottomTipController.clazz.from(classLoader)
        return if (host.hookBefore(host.methodOf(owner, hookInfo.bottomTipController.updateBottomTips)) {
            if (prefs.getBoolean("block_bottom_tips", false)) it.result = null
        }) 1 else 0
    }

    private fun hookCoverAds(host: HostApi): Int {
        fun suppress(method: java.lang.reflect.Method?, key: String): Boolean =
            host.hookBefore(method) {
                if (key in prefs.getStringSet("block_cover_ads", null).orEmpty()) it.result = null
            }

        var count = 0
        val videoOwner = hookInfo.videoViewDelegate.clazz.from(classLoader)
        if (suppress(host.methodOf(videoOwner, hookInfo.videoViewDelegate.onResult), "video")) count++
        val genreOwner = hookInfo.genreViewDelegate.clazz.from(classLoader)
        if (suppress(host.methodOf(genreOwner, hookInfo.genreViewDelegate.onBind), "genre")) count++
        val topSongOwner = hookInfo.topSongViewDelegate.clazz.from(classLoader)
        if (suppress(host.methodOf(topSongOwner, hookInfo.topSongViewDelegate.onBind), "genre")) count++
        return count
    }

    private fun hookUserGuide(host: HostApi): Int {
        val owner = hookInfo.userGuideViewDelegate.clazz.from(classLoader)
        return if (host.hookBefore(host.methodOf(owner, hookInfo.userGuideViewDelegate.showUserGuide)) {
            if (prefs.getBoolean("block_user_guide", false)) it.result = null
        }) 1 else 0
    }
}
