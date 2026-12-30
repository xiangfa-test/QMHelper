package me.kofua.qmhelper

import dalvik.system.BaseDexClassLoader
import dalvik.system.PathClassLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.kofua.qmhelper.data.Class
import me.kofua.qmhelper.data.HookInfo
import me.kofua.qmhelper.data.FeatureMethod
import me.kofua.qmhelper.data.LocatedHostMethod
import me.kofua.qmhelper.hook.DailySignIn
import me.kofua.qmhelper.host.HookInfoCache
import me.kofua.qmhelper.host.HookInfoDiscovery
import me.kofua.qmhelper.host.NativeSettingsDiscovery
import me.kofua.qmhelper.host.OnDemandHookDiscovery
import me.kofua.qmhelper.host.apkDexFingerprint
import me.kofua.qmhelper.utils.*
import java.io.File
import java.lang.reflect.Constructor
import java.lang.reflect.Member
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicReference
import kotlin.time.measureTimedValue

infix fun Class.from(classLoader: ClassLoader) =
    if (name.isNotEmpty()) name.from(classLoader) else null

val Member.paramTypes: Array<String>
    get() = when (this) {
        is Method -> parameterTypes.map { it.name }.toTypedArray()
        is Constructor<*> -> parameterTypes.map { it.name }.toTypedArray()
        else -> arrayOf()
    }

val qmPackage get() = QMPackage.instance
val hookInfo get() = QMPackage.instance.hookInfo
internal val onDemandHookInfo get() = QMPackage.instance.onDemandHookInfo

class QMPackage private constructor() {

    val bannerTipsClass by Weak { hookInfo.bannerTips.clazz from classLoader }
    val storageUtilsClass by Weak { hookInfo.storageUtils.clazz from classLoader }
    val eKeyManagerClass by Weak { onDemandHookInfo.eKeyManager.clazz from classLoader }
    val eKeyDecryptorClass by Weak { onDemandHookInfo.eKeyDecryptor.clazz from classLoader }
    val skinManagerClass by Weak { hookInfo.skinManager.clazz from classLoader }
    val baseSettingFragmentClass by Weak { hookInfo.setting.baseSettingFragment.clazz from classLoader }
    val baseSettingPackClass by Weak { hookInfo.setting.baseSettingPack.clazz from classLoader }
    val baseSettingProviderClass by Weak { hookInfo.setting.baseSettingProvider.clazz from classLoader }
    val settingClass by Weak { hookInfo.setting.clazz from classLoader }
    val switchListenerClass by Weak { hookInfo.setting.switchListener.clazz from classLoader }
    val jsonObjectClass by Weak { hookInfo.gson.jsonObject from classLoader }
    val appStarterActivityClass by Weak { hookInfo.appStarterActivity.clazz from classLoader }
    val storageVolumeClass by Weak { hookInfo.storageVolume from classLoader }
    val webRequestHeadersClass by Weak { onDemandHookInfo.webRequestHeaders.clazz from classLoader }
    val x5WebViewClass by Weak { "com.tencent.smtt.sdk.WebView" from classLoader }
    val userManagerClass by Weak { onDemandHookInfo.userManager.clazz from classLoader }
    val mERJniClass by Weak { "com.tencent.qqmusic.modular.framework.encrypt.logic.MERJni" from classLoader }
    val baseFragmentClass by Weak { hookInfo.baseFragment.clazz from classLoader }

    private val cacheKey by lazy(::hookInfoCacheKey)

    private val startupDex = AtomicReference<DexHelper?>(null)

    internal val onDemandHookInfo by lazy {
        startupDex.getAndSet(null).use { readHookInfo(startup = false, reusedDex = it) }
    }

    val hookInfo = readHookInfo(startup = true).also { info ->
        if (Log.level >= Log.LEVEL_FULL) {
            mainScope.launch(Dispatchers.IO) {
                if (Log.level >= Log.LEVEL_FULL) {
                    info.toJson()?.let { Log.d("Loaded hook info:\n$it") }
                }
            }
        }
    }

    private fun readHookInfo(startup: Boolean, reusedDex: DexHelper? = null): HookInfo {
        val name = if (startup) "qmhelper_hookinfo.dat" else "qmhelper_hookinfo_on_demand.dat"
        val label = if (startup) "启动定位" else "按需定位"
        val cache = HookInfoCache(File(currentContext.noBackupFilesDir, name))
        val (key, keyTime) = measureTimedValue {
            StartupDiagnostics.measure("读取", "$label APK Dex 指纹") { cacheKey }
        }
        val (cached, readTime) = measureTimedValue {
            key?.let {
                runCatching {
                    StartupDiagnostics.measure("读取", name) {
                        cache.read(it)?.takeIf { info -> !startup || hasNativeSettingsIfAvailable(info) }
                    }
                }
                    .onFailure { error -> Log.w("读取定位缓存失败：${error.message}") }
                    .getOrNull()
            }
        }
        if (StartupDiagnostics.isRecording) {
            StartupDiagnostics.event("缓存", "$label ${if (cached != null) "命中" else "未命中"}")
        }
        if (cached != null) {
            Log.i("${label}：Dex 缓存命中，指纹 ${keyTime.inWholeMilliseconds} ms，读取 ${readTime.inWholeMilliseconds} ms")
            return cached
        }

        val (fresh, scanTime) = measureTimedValue {
            StartupDiagnostics.measure("定位", "$label Dex 分析", logcat = true) { discover(startup, reusedDex) }
        }
        val source = if (reusedDex == null) "Dex 重新分析" else "复用启动 Dex 索引"
        Log.i("${label}：$source ${scanTime.inWholeMilliseconds} ms，指纹 ${keyTime.inWholeMilliseconds} ms")
        if (key != null && fresh.cacheable && (!startup || hasNativeSettingsIfAvailable(fresh.info))) {
            mainScope.launch(Dispatchers.IO) {
                runCatching { StartupDiagnostics.measure("写入", name) { cache.write(key, fresh.info) } }
                    .onFailure { Log.w("保存定位缓存失败：${it.message}") }
            }
        }
        return fresh.info
    }

    private fun hasNativeSettingsIfAvailable(info: HookInfo): Boolean {
        // Availability is reported by the DexKit-discovered semantic role. Do not probe a
        // version-specific class name here because that would invalidate otherwise usable caches.
        return info.setting.nativeUi.fragmentClass.isNotEmpty() ||
            info.hostClasses["baseRecyclerSettingFragment"].isNullOrEmpty()
    }

    private data class Discovery(val info: HookInfo, val cacheable: Boolean)

    private fun discover(startup: Boolean, reusedDex: DexHelper?): Discovery {
        val classLoader = currentContext.classLoader
        if (reusedDex != null) {
            val info = OnDemandHookDiscovery(reusedDex).build()
            return Discovery(info, reusedDex.isReady)
        }
        val dexClassLoader = classLoader.hostDexClassLoader() ?: return Discovery(HookInfo(), false)

        val dex = DexHelper(dexClassLoader)
        var handedOff = false
        try {
            val info = if (startup) HookInfoDiscovery(classLoader, dex).build()
            else OnDemandHookDiscovery(dex).build()
            val cacheable = dex.isReady
            if (startup && cacheable && needsSignInLocators()) {
                // Both sign-in jobs run after startup. Give them the existing native index.
                startupDex.set(dex)
                handedOff = true
                mainScope.launch(Dispatchers.IO) {
                    delay(5_000L)
                    runCatching { onDemandHookInfo }
                        .onFailure { Log.w("按需定位失败：${it.message}") }
                }
            }
            return Discovery(info, cacheable)
        } finally {
            if (!handedOff) dex.close()
        }
    }

    private fun needsSignInLocators() = DailySignIn.anyEnabled()

    companion object {
        val instance by lazy { QMPackage() }

        /** Player service can use the main process's locators without opening DexKit. */
        internal fun readCachedFeatureMethods(): Map<FeatureMethod, LocatedHostMethod> {
            val key = hookInfoCacheKey() ?: run {
                ModuleDiagnostics.result("audioCache", "NO_FINGERPRINT", true)
                return emptyMap()
            }
            val cache = HookInfoCache(File(currentContext.noBackupFilesDir, "qmhelper_hookinfo.dat"))
            val methods = runCatching { cache.read(key)?.featureMethods }.getOrElse {
                ModuleDiagnostics.result("audioCache", "READ_FAILED", true)
                return emptyMap()
            }
            ModuleDiagnostics.result("audioCache", if (methods != null) "HIT"
                else if (File(currentContext.noBackupFilesDir, "qmhelper_hookinfo.dat").exists()) "MISS" else "NOT_WRITTEN",
                methods == null)
            return methods.orEmpty()
        }
    }
}

internal fun locateSettingsEntry(classLoader: ClassLoader): me.kofua.qmhelper.data.Setting {
    val info = HookInfo()
    val loader = classLoader.hostDexClassLoader() ?: return info.setting
    DexHelper(loader).use { NativeSettingsDiscovery(classLoader, it).resolve(info, entryOnly = true) }
    return info.setting
}

private fun ClassLoader.hostDexClassLoader() = findDexClassLoader { delegator: BaseDexClassLoader ->
    if (delegator.javaClass != PathClassLoader::class.java) {
        delegator.getFirstFieldByExactTypeOrNull<BaseDexClassLoader>() ?: delegator
    } else delegator
}

private fun hookInfoCacheKey(): String? = runCatching {
    val info = currentContext.applicationInfo
    val apks = listOf(info.sourceDir) + info.splitSourceDirs.orEmpty()
    "${BuildConfig.HOOK_LOCATOR_REVISION}:${apkDexFingerprint(apks.map(::File))}"
}.onFailure { Log.w("读取宿主 Dex 指纹失败：${it.message}") }.getOrNull()
