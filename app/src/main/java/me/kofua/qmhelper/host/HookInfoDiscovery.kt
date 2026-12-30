package me.kofua.qmhelper.host

import me.kofua.qmhelper.data.*
import me.kofua.qmhelper.utils.*

/** Discovers host methods and fields when no valid locator cache is available. */
internal class HookInfoDiscovery(
    private val classLoader: ClassLoader,
    private val dexHelper: DexHelper,
) {
    fun build(): HookInfo = HookInfo().apply {
        val home = HostHomeDiscovery(classLoader, dexHelper)
        locateHookGroup("首页和开屏") { home.resolve(this) }
        locateHookGroup("我的页下拉") { home.resolveMinePull(this) }
        locateHookGroup("我的页个人卡片") { home.resolveMineHeader(this) }
        locateHookGroup("宿主页面类") { HostClassDiscovery(classLoader, dexHelper).resolve(this) }
        val settingClass = locateHookGroup("宿主设置") {
            NativeSettingsDiscovery(classLoader, dexHelper).resolve(this)
        }
        locateHookGroup("更多页轻量占位") { MoreSettingsDiscovery(classLoader, dexHelper).resolve(this) }
        locateHookGroup("播放页和启动") { HostPlayerDiscovery(classLoader, dexHelper).resolve(this) }
        locateHookGroup("响应和下载广告") { ResponseDiscovery(classLoader, dexHelper).resolve(this) }
        locateHookGroup("下载完成回调") { DownloadDiscovery(classLoader, dexHelper).resolve(this) }
        locateHookGroup("内容视图") { ContentDiscovery(classLoader, dexHelper).resolve(this, settingClass) }
        locateHookGroup("存储和广告") { StorageDiscovery(classLoader, dexHelper).resolve(this) }
        FeatureHookDiscovery(dexHelper).resolve(this)
    }

}

/** A failed host locator must leave independent feature groups available. */
internal inline fun <T> locateHookGroup(name: String, locate: () -> T): T? =
    try {
        locate()
    } catch (failure: Exception) {
        Log.w("DexKit " + name + "定位失败：" + failure.message)
        null
    } catch (failure: LinkageError) {
        Log.w("DexKit " + name + "定位失败：" + failure.message)
        null
    }

