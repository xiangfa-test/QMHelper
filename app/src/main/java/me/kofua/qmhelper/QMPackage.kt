package me.kofua.qmhelper

import dalvik.system.BaseDexClassLoader
import dalvik.system.PathClassLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import me.kofua.qmhelper.data.Class
import me.kofua.qmhelper.data.HookInfo
import me.kofua.qmhelper.host.HookInfoCache
import me.kofua.qmhelper.host.HookInfoDiscovery
import me.kofua.qmhelper.host.apkDexFingerprint
import me.kofua.qmhelper.utils.*
import org.json.JSONObject
import java.io.File
import java.lang.reflect.Constructor
import java.lang.reflect.Member
import java.lang.reflect.Method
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

class QMPackage private constructor() {

    val bannerTipsClass by Weak { hookInfo.bannerTips.clazz from classLoader }
    val storageUtilsClass by Weak { hookInfo.storageUtils.clazz from classLoader }
    val eKeyManagerClass by Weak { hookInfo.eKeyManager.clazz from classLoader }
    val eKeyDecryptorClass by Weak { hookInfo.eKeyDecryptor.clazz from classLoader }
    val vipDownloadHelperClass by Weak { hookInfo.vipDownloadHelper.clazz from classLoader }
    val skinManagerClass by Weak { hookInfo.skinManager.clazz from classLoader }
    val baseSettingFragmentClass by Weak { hookInfo.setting.baseSettingFragment.clazz from classLoader }
    val baseSettingPackClass by Weak { hookInfo.setting.baseSettingPack.clazz from classLoader }
    val baseSettingProviderClass by Weak { hookInfo.setting.baseSettingProvider.clazz from classLoader }
    val settingClass by Weak { hookInfo.setting.clazz from classLoader }
    val switchListenerClass by Weak { hookInfo.setting.switchListener.clazz from classLoader }
    val jsonObjectClass by Weak { hookInfo.gson.jsonObject from classLoader }
    val appStarterActivityClass by Weak { hookInfo.appStarterActivity.clazz from classLoader }
    val storageVolumeClass by Weak { hookInfo.storageVolume from classLoader }
    val webRequestHeadersClass by Weak { hookInfo.webRequestHeaders.clazz from classLoader }
    val x5WebViewClass by Weak { "com.tencent.smtt.sdk.WebView" from classLoader }
    val userManagerClass by Weak { hookInfo.userManager.clazz from classLoader }
    val mERJniClass by Weak { "com.tencent.qqmusic.modular.framework.encrypt.logic.MERJni" from classLoader }
    val baseFragmentClass by Weak { hookInfo.baseFragment.clazz from classLoader }

    val hookInfo = readHookInfo().also { info ->
        if (Log.level >= Log.LEVEL_FULL) {
            mainScope.launch(Dispatchers.IO) {
                if (Log.level >= Log.LEVEL_FULL) {
                    info.toJson()?.let { Log.d("Loaded hook info:\n${JSONObject(it).toString(2)}") }
                }
            }
        }
    }

    private fun readHookInfo(): HookInfo {
        val context = currentContext
        val cache = HookInfoCache(File(context.noBackupFilesDir, "qmhelper_hookinfo.dat"))
        val (key, keyTime) = measureTimedValue {
            runCatching {
                val info = context.applicationInfo
                val apks = listOf(info.sourceDir) + info.splitSourceDirs.orEmpty()
                "${BuildConfig.HOOK_LOCATOR_REVISION}:${apkDexFingerprint(apks.map(::File))}"
            }.onFailure { Log.w("读取宿主 Dex 指纹失败：${it.message}") }.getOrNull()
        }
        val (cached, readTime) = measureTimedValue {
            key?.let {
                runCatching { cache.read(it)?.takeIf(::hasNativeSettingsIfAvailable) }
                    .onFailure { error -> Log.w("读取定位缓存失败：${error.message}") }
                    .getOrNull()
            }
        }
        if (cached != null) {
            Log.i("启动定位：Dex 缓存命中，指纹 ${keyTime.inWholeMilliseconds} ms，读取 ${readTime.inWholeMilliseconds} ms")
            return cached
        }

        val (fresh, scanTime) = measureTimedValue { discover() }
        Log.i("启动定位：Dex 重新分析 ${scanTime.inWholeMilliseconds} ms，指纹 ${keyTime.inWholeMilliseconds} ms")
        if (key != null && fresh.cacheable && hasNativeSettingsIfAvailable(fresh.info)) {
            mainScope.launch(Dispatchers.IO) {
                runCatching { cache.write(key, fresh.info) }
                    .onFailure { Log.w("保存定位缓存失败：${it.message}") }
            }
        }
        return fresh.info
    }

    private fun hasNativeSettingsIfAvailable(info: HookInfo): Boolean {
        val nativeSettingsClass = "com.tencent.qqmusic.fragment.debug.BaseRecyclerSettingFragment"
        return info.setting.nativeUi.fragmentClass.isNotEmpty() ||
            nativeSettingsClass.from(currentContext.classLoader) == null
    }

    private data class Discovery(val info: HookInfo, val cacheable: Boolean)

    private fun discover(): Discovery {
        val classLoader = currentContext.classLoader
        val dexClassLoader = classLoader.findDexClassLoader { delegator: BaseDexClassLoader ->
            if (delegator.javaClass != PathClassLoader::class.java) {
                delegator.getFirstFieldByExactTypeOrNull<BaseDexClassLoader>() ?: delegator
            } else delegator
        } ?: return Discovery(HookInfo(), false)

        return DexHelper(dexClassLoader).use { dexHelper ->
            Discovery(HookInfoDiscovery(classLoader, dexHelper).build(), dexHelper.isReady)
        }
    }

    companion object {
        val instance by lazy { QMPackage() }
    }
}
