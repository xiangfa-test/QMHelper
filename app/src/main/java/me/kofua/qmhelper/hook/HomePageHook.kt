package me.kofua.qmhelper.hook

import android.view.View
import android.view.ViewGroup
import me.kofua.qmhelper.from
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.data.method
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.ClassLocator
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.callMethod
import me.kofua.qmhelper.utils.getVersionCode
import me.kofua.qmhelper.utils.getObjectFieldOrNull
import me.kofua.qmhelper.utils.hookBeforeMethod
import me.kofua.qmhelper.utils.hookAfterAllConstructors
import me.kofua.qmhelper.utils.hookBefore
import me.kofua.qmhelper.utils.hostPackageName
import me.kofua.qmhelper.utils.sPrefs

/**
 * 首页 / 「我的」页 / 播放页的各种净化项。
 *
 * 已创建且无法可靠重建的视图在启动时处理，其余选项在宿主调用时读取。
 */
object HomePageHook : HostFeatureHook("HomePageHook") {
    private val prefs by lazy { sPrefs }


    /** 这几个混淆方法只在已核对的版本上存在（21.0.5.5 起）。 */
    val supportsMinePullRemoval by lazy {
        getVersionCode(hostPackageName) in intArrayOf(7755, 7758)
    }

    private const val CLS_MINE_PULL = "com.tencent.qqmusic.fragment.mymusic.my.mytabpull.l"
    private const val CLS_CURRENT_LISTEN = "com.tencent.qqmusic.business.currentlisten.c"

    override fun install(host: HostApi): AdapterResult {
        var installed = 0
        installed += hookSearchBarEntrances(host)
        installed += HomeFortuneCard.install(host)
        installed += MineProfileCard.install(host)
        installed += hookMinePull(host)
        installed += hookVipBubble(host)
        installed += hookLiveGuide(host)
        installed += hookShareGuide(host)
        installed += hookSlide(host)
        installed += hookAdBar(host)
        installed += hookBottomTips(host)
        installed += hookCoverAds(host)
        installed += hookUserGuide(host)

        if (installed > 0) Log.done("首页净化：已接管 $installed 处")
        return AdapterResult.ok(installed)
    }

    private fun hookSearchBarEntrances(host: HostApi): Int {
        if (!supportsMinePullRemoval) return 0
        var count = 0
        if (prefs.getBoolean("hide_home_earning_entry", false)) {
            val owner = host.clazz(ClassLocator(
                "com.tencent.qqmusic.ui.desktopheader.BaseDesktopHeaderNew", "首页赚钱入口",
            ))
            // 赚钱入口的普通图标和 PAG 变体使用同一个 ViewStub。
            val handle = owner?.hookBeforeMethod("O3", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType) {
                it.result = null
            }
            if (handle != null) count++
        }

        val fields = buildList {
            if (prefs.getBoolean("hide_mine_calendar_entry", false)) addAll(listOf("g", "h"))
            if (prefs.getBoolean("hide_mine_skin_entry", false)) add("i")
        }
        if (fields.isEmpty()) return count
        val owner = host.clazz(ClassLocator(
            "com.tencent.qqmusic.fragment.mymusic.recommend.n7", "我的页搜索栏入口",
        )) ?: return count
        return count + owner.hookAfterAllConstructors { param ->
            val header = param.thisObject ?: return@hookAfterAllConstructors
            // 保留绑定字段，避免宿主刷新时恢复入口和日历角标。
            for (field in fields) {
                val view = header.getObjectFieldOrNull(field) as? View ?: continue
                (view.parent as? ViewGroup)?.removeView(view)
            }
        }.count { it != null }
    }

    /** 我的页顶部下拉活动入口。 */
    private fun hookMinePull(host: HostApi): Int {
        if (!supportsMinePullRemoval) return 0

        val owner = host.clazz(ClassLocator(CLS_MINE_PULL, "我的页下拉入口")) ?: return 0
        val canPull = owner.declaredMethods.firstOrNull {
            it.name == "i" && it.parameterCount == 0 && it.returnType == Boolean::class.javaPrimitiveType
        } ?: run {
            Log.w("我的页：未定位到顶部下拉活动入口")
            return 0
        }
        return if (host.hookBefore(canPull) { if (prefs.getBoolean("hide_mine_pull_entrance", false)) it.result = false }) {
            Log.done("我的页：已接管顶部下拉活动入口开关")
            1
        } else 0
    }

    /** 会员购买横条。 */
    private fun hookVipBubble(host: HostApi): Int {
        if (!prefs.getBoolean("hide_vip_bubble", false)) return 0

        var count = 0
        val holderOwner = hookInfo.userInfoHolder.clazz.from(classLoader)
        if (host.replace(host.methodOf(holderOwner, hookInfo.userInfoHolder.showBubble)) { null }) count++

        hookInfo.vipAdBarData.from(classLoader)?.declaredConstructors
            ?.find { it.parameterTypes.let { types -> types.size == 10 && types[8] == Boolean::class.javaPrimitiveType } }
            ?.let { ctor ->
                if (runCatching { ctor.hookBefore { param -> param.args[8] = true } != null }.getOrDefault(false)) {
                    count++
                }
            }
        return count
    }

    /** 播放页直播引导 + 当前收听标签。 */
    private fun hookLiveGuide(host: HostApi): Int {
        if (!prefs.getBoolean("purify_live_guide", false)) return 0

        val owner = hookInfo.topAreaDelegate.clazz.from(classLoader)
        var count = 0
        if (host.replace(host.methodOf(owner, hookInfo.topAreaDelegate.initLiveGuide)) { null }) count++
        if (hookInfo.topAreaDelegate.showCurListen.name.isNotEmpty()) {
            if (host.replace(host.methodOf(owner, hookInfo.topAreaDelegate.showCurListen)) { null }) count++
        }
        if (supportsMinePullRemoval) {
            val manager = host.clazz(ClassLocator(CLS_CURRENT_LISTEN, "当前收听标签")) 
            val canShowLabel = manager?.declaredMethods?.firstOrNull {
                it.name == "m" && it.returnType == Boolean::class.javaPrimitiveType &&
                    it.parameterTypes.singleOrNull()?.name ==
                    "com.tencent.qqmusicplayerprocess.songinfo.SongInfo"
            }
            if (canShowLabel != null && host.replace(canShowLabel) { false }) {
                Log.done("当前收听：已关闭歌曲页和歌词页的在听标签")
                count++
            }
        }
        return count
    }

    /** 播放页右上角分享引导。 */
    private fun hookShareGuide(host: HostApi): Int {
        val owner = hookInfo.topAreaDelegate.clazz.from(classLoader)
        return if (host.hookBefore(host.methodOf(owner, hookInfo.topAreaDelegate.showShareGuide)) {
            if (prefs.getBoolean("purify_share_guide", false)) it.result = null
        }) 1 else 0
    }

    /** 播放页禁止上划看视频。 */
    private fun hookSlide(host: HostApi): Int {
        val owner = hookInfo.playViewModel.clazz.from(classLoader)
        val method = host.methodOf(owner, hookInfo.playViewModel.setCanSlide)
        return if (host.hookBefore(method) { param ->
                if (!prefs.getBoolean("forbid_slide", false)) return@hookBefore
                param.args.getOrNull(0)
                    ?.callMethod(hookInfo.playViewModel.postCanSlide.name, false)
                param.result = null
            }
        ) 1 else 0
    }

    /** 我的收藏页推广横条。 */
    private fun hookAdBar(host: HostApi): Int {
        if (!prefs.getBoolean("hide_ad_bar", false)) return 0
        val owner = hookInfo.adBar.clazz.from(classLoader) ?: return 0

        var count = 0
        runCatching {
            owner.hookAfterAllConstructors { param ->
                (param.thisObject as? View)?.visibility = View.GONE
            }
        }.onSuccess { count++ }

        val methods = hookInfo.adBar.methods.takeIf { it.size == 2 } ?: return count
        val methodA = methods[0].name
        val methodB = methods[1].name
        if (host.hookAfter(host.methodOf(owner, methods[0])) { param ->
                val view = param.thisObject as? View ?: return@hookAfter
                if (view.visibility == View.VISIBLE) view.callMethod(methodB)
            }
        ) count++
        if (host.hookAfter(host.methodOf(owner, methods[1])) { param ->
                val view = param.thisObject as? View ?: return@hookAfter
                if (view.visibility == View.VISIBLE) view.callMethod(methodA)
            }
        ) count++
        return count
    }

    /** 播放页底部提示栏。 */
    private fun hookBottomTips(host: HostApi): Int {
        val owner = hookInfo.bottomTipController.clazz.from(classLoader)
        return if (host.hookBefore(host.methodOf(owner, hookInfo.bottomTipController.updateBottomTips)) {
            if (prefs.getBoolean("block_bottom_tips", false)) it.result = null
        }) 1 else 0
    }

    /** 播放页封面推广（视频/曲风）。 */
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

    /** 播放页音乐人关注提醒。 */
    private fun hookUserGuide(host: HostApi): Int {
        val owner = hookInfo.userGuideViewDelegate.clazz.from(classLoader)
        return if (host.hookBefore(host.methodOf(owner, hookInfo.userGuideViewDelegate.showUserGuide)) {
            if (prefs.getBoolean("block_user_guide", false)) it.result = null
        }) 1 else 0
    }
}