package me.kofua.qmhelper.host

import android.app.*
import android.view.*
import android.widget.*
import me.kofua.qmhelper.data.*
import me.kofua.qmhelper.data.UiModeManager
import me.kofua.qmhelper.paramTypes
import me.kofua.qmhelper.utils.*
import java.lang.Class as JavaClass
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** Focused host discovery for one business domain. */
internal class ResponseDiscovery(
    private val classLoader: ClassLoader,
    private val dexHelper: DexHelper,
) {
    fun resolve(info: HookInfo) = info.resolveResponsesAndDownloadAds()
    private fun HookInfo.resolveResponsesAndDownloadAds() {
        val parseModuleItemMethod = dexHelper.findMethodUsingString(
            "[parseModuleItem] "
        ).firstOrNull()?.let { dexHelper.decodeMethodIndex(it) as? Method }
        jsonRespParser = JsonRespParser().apply {
            parseModuleItemMethod ?: return@apply
            clazz = clazz { name = parseModuleItemMethod.declaringClass.name }
            parseModuleItem = method {
                name = parseModuleItemMethod.name
                paramTypes = parseModuleItemMethod.paramTypes
            }
        }
        gson = Gson().apply {
            val gsonClass = "com.google.gson.Gson".from(classLoader)
                ?: dexHelper.findMethodUsingString("GSON cannot serialize ").firstOrNull()
                    ?.let { dexHelper.decodeMethodIndex(it) }?.declaringClass ?: return@apply
            val fromJsonMethod = gsonClass.declaredMethods.find { m ->
                m.parameterTypes.let { it.size == 2 && it[0] == String::class.java && it[1] == java.lang.Class::class.java }
            } ?: return@apply
            val toJsonMethod = gsonClass.declaredMethods.find { m ->
                m.parameterTypes.let { it.size == 1 && it[0] == Any::class.java } && m.returnType == String::class.java
            } ?: return@apply
            val jsonObjectClass = parseModuleItemMethod?.parameterTypes
                ?.getOrNull(2) ?: return@apply
            clazz = clazz { name = gsonClass.name }
            fromJson = method { name = fromJsonMethod.name }
            toJson = method { name = toJsonMethod.name }
            jsonObject = clazz { name = jsonObjectClass.name }
        }
        uiModeManager = UiModeManager().apply {
            val clazz = dexHelper.findMethodUsingString("UIModeManager")
                .firstOrNull()?.let { dexHelper.decodeMethodIndex(it) }?.declaringClass
                ?: return@apply
            val method = clazz.declaredMethods.find { m ->
                m.returnType == Boolean::class.javaPrimitiveType && m.parameterTypes.let { it.size == 1 && it[0] == String::class.java }
            } ?: return@apply
            this.clazz = clazz { name = clazz.name }
            isThemeForbid = method {
                name = method.name
                paramTypes = method.paramTypes
            }
        }
        val packageName = "com.tencent.qqmusic.business.ad.topbarad.apkdownload."
        favoriteTopPromo = sequenceOf("MyFavorTopAdCommonItem", "ApkDownloadAdBar")
            .mapNotNull { (packageName + it).from(classLoader) }
            .filter { View::class.java.isAssignableFrom(it) }
            .firstNotNullOfOrNull { owner ->
                val show = findMethodExactOrNull(owner, "show")
                    ?.takeIf { it.declaringClass == owner && it.returnType == Void.TYPE }
                val hide = findMethodExactOrNull(owner, "hide")
                    ?.takeIf { it.declaringClass == owner && it.returnType == Void.TYPE }
                if (show == null || hide == null) null else FavoriteTopPromo().apply {
                    clazz = clazz { name = owner.name }
                    this.show = method { name = show.name }
                    this.hide = method { name = hide.name }
                }
            } ?: FavoriteTopPromo()
    }

    /** Locates download callback owners by their method/parameter contract.  The package is only
     * a search scope; no obfuscated class name is used as a requirement. */
}
