package me.kofua.qmhelper.host

import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.data.FeatureMethod.*

/** Match advertising UI only. Never change playback entitlements or download policy. */
internal data class Placement(val key: FeatureMethod, val marker: String, val owner: String, val returns: String, val args: List<String>)
internal object PromotionPlacements {
    private const val ROOT = "com.tencent.qqmusic."
    private const val ADS = ROOT + "business.ad."
    private const val SONG = "com.tencent.qqmusicplayerprocess.songinfo.SongInfo"
    private const val ARRAY = "java.util.ArrayList"
    private val bannerArgs = listOf(ARRAY, ROOT + "modular.module.musichall.views.CellRecyclerViewAdapter", "boolean", "java.lang.Boolean", ADS + "recommend.banner.YiFlowTriggerSource")
    val entries = listOf(
        Placement(AD_BANNER_REQUEST,"[checkAndRequestYiFlow] 触发来源=",ADS+"recommend.banner.","void",bannerArgs),
        Placement(AD_BANNER_READY,"[showReadySlot] 推荐数据未就绪，跳过, triggerSource=",ADS+"recommend.banner.","boolean",bannerArgs),
        Placement(AD_MASK_SHOW," 触发的蒙层广告展示",ADS+"recommend.TMEMaskAdManager","void",listOf("int","android.content.Context")),
        Placement(AD_TOP_INSERT,"insertAdIntoTopRecommend, isManualRefresh:",ADS+"recommend.oneshot.","boolean",listOf(ARRAY,"boolean","boolean")),
        Placement(AD_FOCUS_INSERT,"insertAdIntoFocusPos",ADS+"recommend.oneshot.","boolean",listOf(ARRAY,"boolean","boolean",ADS+"recommend.*")),
        Placement(AD_PLAYER_COMMERCIAL,"show ad new logic",ADS+"player.PlayerAdControl","boolean",listOf(SONG,ADS+"player.PlayerAdControl\$AdType")),
        Placement(AD_PLAYER_UNION,"canShowAd blocked",ADS+"player.","boolean",listOf(SONG,ROOT+"business.playernew.view.playersong.PlayerSongViewModel")),
        Placement(AD_LONG_PROMPT,"[scheduleToShowDialog] show dialog is not enable",ADS+"media.longaudio.","boolean",emptyList()),
        *listOf(WIDGET_FOLDER to "fragment.folderalbum.folder.FolderFragmentNew", WIDGET_FAVOR to "fragment.mymusic.myfavor.MyFavorSongListFragment", WIDGET_RECENT to "fragment.mymusic.recentplay.songlist.RecentPlaySongListFragment", WIDGET_RECOGNIZE to "recognizekt.RecognizeActivity").map { (key, owner) ->
            Placement(key,"[showWidgetDialog]: ",ROOT+owner,"void",emptyList())
        }.toTypedArray()
    )
    fun matches(spec: Placement, owner: String, result: String, params: List<String>): Boolean =
        (if (spec.owner.endsWith('.')) owner.startsWith(spec.owner) else owner == spec.owner) && result == spec.returns &&
            params.size == spec.args.size && params.zip(spec.args).all { (actual, expected) ->
                if (expected.endsWith('*')) actual.startsWith(expected.dropLast(1)) else actual == expected
            }
}
