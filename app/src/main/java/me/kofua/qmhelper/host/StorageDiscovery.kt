package me.kofua.qmhelper.host

import android.app.*
import android.view.*
import android.widget.*
import me.kofua.qmhelper.data.*
import me.kofua.qmhelper.paramTypes
import me.kofua.qmhelper.utils.*
import java.lang.Class as JavaClass
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Focused host discovery for one business domain. */
internal class StorageDiscovery(
    private val classLoader: ClassLoader,
    private val dexHelper: DexHelper,
) {
    fun resolve(info: HookInfo) = info.resolveStorageAndAds()
    private fun HookInfo.resolveStorageAndAds() {
        storageVolume = clazz {
            name = dexHelper.findMethodUsingString("StorageVolume [mStorageId=")
                    .firstOrNull()?.let { dexHelper.decodeMethodIndex(it) }
                    ?.declaringClass?.name ?: return@clazz
        }
        storageUtils = StorageUtils().apply {
            val getVolumesMethod = dexHelper.findMethodUsingString(
                "StorageVolume From Android API SDK_INT : "
            ).firstOrNull()?.let { dexHelper.decodeMethodIndex(it) } ?: return@apply
            clazz = clazz { name = getVolumesMethod.declaringClass.name }
            getVolumes = method {
                name = getVolumesMethod.name
                paramTypes = getVolumesMethod.paramTypes
            }
        }
        vipAdBarData = clazz {
            name = dexHelper.findMethodUsingString("VipAdBarData(posId=").firstOrNull()
                ?.let { dexHelper.decodeMethodIndex(it) }?.declaringClass?.name ?: return@clazz
        }
        skinManager = SkinManager().apply {
            val getSkinIdMethod = dexHelper.findMethodUsingString(
                "[getSyncSkinIdInUse][event:has not update skinIdInUse,use SkinIdToSwitch = %s]"
            ).firstOrNull()?.let { dexHelper.decodeMethodIndex(it) } ?: return@apply
            clazz = clazz { name = getSkinIdMethod.declaringClass.name }
            getSkinId = method { name = getSkinIdMethod.name }
        }
        adResponseData = AdResponseData().apply {
            val classes = dexHelper.findMethodUsingString(
                "AdResponseData(retCode=",
                findFirst = false,
            ).map { dexHelper.decodeMethodIndex(it)?.declaringClass }
                .filterNotNull().ifEmpty { return@apply }
            val getAdsMethods = classes.map { c ->
                c.declaredMethods.filter { it.returnType == List::class.java && it.parameterTypes.isEmpty() }
            }
            classes.zip(getAdsMethods) { c, ml ->
                AdResponseDataItem().apply {
                    clazz = clazz { name = c.name }
                    getAds = ml.map { method { name = it.name } }
                }
            }.let { item = it }
        }
        jceRespConverter = JceResponseConverter().apply {
            // 该字符串有两处引用；按 (Object, Class) 签名挑掉 safefeedback 的无关日志，否则 hook 会抛 ClassCastException。
            try {
                val raw = dexHelper.findMethodUsingString(
                    "JceResponseItemConverter",
                    findFirst = false,
                )
                // 按参数类型名挑：DexKit 的 Class 实例与模块内不同，不能用 ==。
                val parseMethod = raw.firstOrNull { m ->
                    m.parameterTypes.size == 2 &&
                        m.parameterTypes[0].name == "java.lang.Object" &&
                        m.parameterTypes[1].name == "java.lang.Class"
                }
                if (parseMethod != null) {
                    clazz = clazz { name = parseMethod.declaringClass.name }
                    parse = method {
                        name = parseMethod.name
                        paramTypes = parseMethod.paramTypes
                    }
                    Log.step("JCE 定位：已选中 ${parseMethod.declaringClass.name}#${parseMethod.name}")
                } else {
                    Log.w("JCE 定位：没有参数为 (Object, Class) 的转换方法，命中 ${raw.size} 个")
                }
            } catch (e: Throwable) {
                Log.e("JCE 定位异常：${e}")
            }
        }
        bannerManager = BannerManager().apply {
            val method = dexHelper.findMethodUsingString("[requestAdvertisement] start")
                .firstOrNull()?.let { dexHelper.decodeMethodIndex(it) } ?: return@apply
            clazz = clazz { name = method.declaringClass.name }
            requestAd = method {
                name = method.name
                paramTypes = method.paramTypes
            }
        }
    }
}
