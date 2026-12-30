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
internal class ContentDiscovery(
    private val classLoader: ClassLoader,
    private val dexHelper: DexHelper,
) {
    fun resolve(info: HookInfo, settingClass: JavaClass<*>?) = info.resolveContentViews(settingClass)
    private fun HookInfo.resolveContentViews(settingClass: JavaClass<*>?) {
        bottomTipController = BottomTipController().apply {
            val method = dexHelper.findMethodUsingString("updateBottomTips ")
                .firstOrNull()?.let { dexHelper.decodeMethodIndex(it) }
                ?: return@apply
            clazz = clazz { name = method.declaringClass.name }
            updateBottomTips = method {
                name = method.name
                paramTypes = method.paramTypes
            }
        }
        videoViewDelegate = VideoViewDelegate().apply {
            val method = dexHelper.findMethodUsingString("[onResult] show mv icon.")
                .firstOrNull()?.let { dexHelper.decodeMethodIndex(it) }
                ?: return@apply
            clazz = clazz { name = method.declaringClass.name }
            onResult = method {
                name = method.name
                paramTypes = method.paramTypes
            }
        }
        genreViewDelegate = GenreViewDelegate().apply {
            val method = dexHelper.findMethodUsingString(
                "[onBind] hide the song genre tags info."
            ).firstOrNull()?.let { dexHelper.decodeMethodIndex(it) } ?: return@apply
            clazz = clazz { name = method.declaringClass.name }
            onBind = method {
                name = method.name
                paramTypes = method.paramTypes
            }
        }
        userGuideViewDelegate = UserGuideViewDelegate().apply {
            val method = dexHelper.findMethodUsingString(
                "showNewUserGuide hasGuideShowing ="
            ).firstOrNull()?.let { dexHelper.decodeMethodIndex(it) }
                ?: return@apply
            clazz = clazz { name = method.declaringClass.name }
            showUserGuide = method {
                name = method.name
                paramTypes = method.paramTypes
            }
        }
        topSongViewDelegate = TopSongViewDelegate().apply {
            val method = dexHelper.findMethodUsingString(
                "[onBind] show top song info: peakCount="
            ).firstOrNull()?.let { dexHelper.decodeMethodIndex(it) }
                ?: return@apply
            clazz = clazz { name = method.declaringClass.name }
            onBind = method {
                name = method.name
                paramTypes = method.paramTypes
            }
        }
        dataPlugin = DataPlugin().apply {
            val handleJsRequestMethod = dexHelper.findMethodUsingString(
                "[handleJsRequest] writeGlobalData"
            ).firstOrNull()?.let { dexHelper.decodeMethodIndex(it) } ?: return@apply
            val dataPluginClass = handleJsRequestMethod.declaringClass
            val basePluginClass = dataPluginClass.superclass ?: return@apply
            val runtimeField = basePluginClass.declaredFields
                .find { it.isPublic } ?: return@apply
            val activityMethod = runtimeField.type.declaredMethods.find {
                it.parameterTypes.isEmpty() && it.returnType == Activity::class.java
            } ?: return@apply
            clazz = clazz { name = dataPluginClass.name }
            handleJsRequest = method {
                name = handleJsRequestMethod.name
                paramTypes = handleJsRequestMethod.paramTypes
            }
            runtime = field { name = runtimeField.name }
            activity = method { name = activityMethod.name }
        }
        albumIntroViewHolder = AlbumIntroViewHolder().apply {
            val introCandidates = dexHelper.classesInPackage("com.tencent.qqmusic.albumdetail.ui.viewholders")
                .filter { data ->
                    !data.name.contains("$") &&
                        data.methods.any { it.name == "onHolderCreated" &&
                            it.paramTypeNames == listOf("android.view.View") } &&
                        data.fields.any { it.name == "tvAlbumDetail" ||
                            it.typeName == "android.widget.TextView" }
                }
            ModuleDiagnostics.event(
                "dexkitDiscovery",
                "role=albumIntroViewHolder candidates=${introCandidates.size} " +
                    "names=${introCandidates.joinToString { it.name }}",
            )
            val c = introCandidates.asSequence()
                .sortedWith(compareByDescending<org.luckypray.dexkit.result.ClassData> {
                    it.simpleName.contains("Introduce", ignoreCase = true)
                }.thenByDescending { it.simpleName.contains("Award", ignoreCase = true) })
                .mapNotNull { runCatching { it.getInstance(classLoader) }.getOrNull() }
                .firstOrNull { candidate ->
                    candidate.declaredFields.any { it.name == "tvAlbumDetail" } &&
                        candidate.declaredMethods.any { it.parameterTypes.contentEquals(arrayOf(View::class.java)) }
                } ?: dexHelper.findMethodUsingString("tvAlbumDetail")
                    .firstOrNull()?.let { dexHelper.decodeMethodIndex(it) }?.declaringClass
                ?: return@apply
            val m = c.declaredMethods.find { m ->
                m.isPublic && m.returnType == Void.TYPE && m.parameterTypes
                    .let { it.size == 1 && it[0] == View::class.java }
            } ?: return@apply
            val tvAlbumDetailField = c.declaredFields.find {
                it.isNotStatic && TextView::class.java.isAssignableFrom(it.type)
            } ?: return@apply
            val lastTextContentField = c.declaredFields.find {
                it.isNotStatic && it.type == String::class.java
            } ?: return@apply
            clazz = clazz { name = c.name }
            onHolderCreated = method {
                name = m.name
                paramTypes = m.paramTypes
            }
            tvAlbumDetail = field { name = tvAlbumDetailField.name }
            lastTextContent = field { name = lastTextContentField.name }
            ModuleDiagnostics.event("dexkitDiscovery", "role=albumIntroViewHolder selected=${c.name} method=${m.name}")
        }
        albumTagViewHolder = AlbumTagViewHolder().apply {
            val tagCandidates = dexHelper.classesInPackage("com.tencent.qqmusic.albumdetail.ui.viewholders")
                .filter { data ->
                    !data.name.contains("$") && data.simpleName.contains("Tag", ignoreCase = true) &&
                        data.methods.any { it.name == "onHolderCreated" &&
                            it.paramTypeNames == listOf("android.view.View") } &&
                        data.fields.any { it.typeName == "android.widget.TextView" }
                }
                .firstOrNull { it.simpleName.equals("AlbumTagViewHolder", ignoreCase = true) }
                ?: dexHelper.classesInPackage("com.tencent.qqmusic.albumdetail.ui.viewholders")
                    .firstOrNull { data ->
                        !data.name.contains("$") && data.simpleName.contains("Tag", ignoreCase = true) &&
                            data.methods.any { it.name == "onHolderCreated" &&
                                it.paramTypeNames == listOf("android.view.View") }
                    }
            val clazz = tagCandidates
                ?.name ?: dexHelper.findMethodUsingString("tvAlbumInfo")
                    .firstOrNull()?.let { dexHelper.decodeMethodIndex(it) }
                    ?.declaringClass?.name ?: return@apply
            this.clazz = clazz { name = clazz }
            onHolderCreated = albumIntroViewHolder.onHolderCreated
            ModuleDiagnostics.event("dexkitDiscovery", "role=albumTagViewHolder selected=$clazz source=${if (tagCandidates != null) "dexkit" else "string"}")
        }
        settingView = SettingView().apply {
            val clazz = dexHelper.classesInPackage("com.tencent.qqmusic.fragment.morefeatures.settings.view")
                .asSequence().mapNotNull { runCatching { it.getInstance(classLoader) }.getOrNull() }
                .firstOrNull { candidate ->
                    candidate.declaredMethods.any { method ->
                        settingClass != null && method.parameterTypes.contentEquals(arrayOf(settingClass))
                    } && candidate.declaredMethods.any { method ->
                        method.isSynthetic && method.parameterTypes.let {
                            it.size == 2 && it[1] == Long::class.javaPrimitiveType
                        }
                    }
                } ?: dexHelper.findMethodUsingString("initView: titleText ")
                    .firstOrNull()?.let { dexHelper.decodeMethodIndex(it) }?.declaringClass
                ?: return@apply
            val method = clazz.declaredMethods.find { m ->
                m.parameterTypes.let { it.size == 1 && it[0] == settingClass }
            } ?: return@apply
            val setLastClickTimeMethod = clazz.declaredMethods.find { m ->
                m.isSynthetic && m.parameterTypes.let { it.size == 2 && it[1] == Long::class.javaPrimitiveType }
            } ?: return@apply
            this.clazz = clazz { name = clazz.name }
            setSetting = method {
                name = method.name
                paramTypes = method.paramTypes
            }
            setLastClickTime = method {
                name = setLastClickTimeMethod.name
                paramTypes = setLastClickTimeMethod.paramTypes
            }
            ModuleDiagnostics.event("dexkitDiscovery", "role=settingView selected=${clazz.name} source=dexkit")
        }
    }

}
