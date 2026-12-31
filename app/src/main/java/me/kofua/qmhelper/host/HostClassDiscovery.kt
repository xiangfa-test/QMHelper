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
internal class HostClassDiscovery(
    private val classLoader: ClassLoader,
    private val dexHelper: DexHelper,
) {
    fun resolve(info: HookInfo) = info.resolveHostClasses()
    private fun HookInfo.resolveHostClasses() {
        fun find(
            packageName: String,
            role: String,
            prefer: (org.luckypray.dexkit.result.ClassData) -> Boolean = { false },
            canonical: (org.luckypray.dexkit.result.ClassData) -> String = { it.name },
            predicate: (org.luckypray.dexkit.result.ClassData) -> Boolean,
        ) {
            val matches = dexHelper.classesInPackage(packageName).filter(predicate)
            (matches.firstOrNull(prefer) ?: matches.firstOrNull())?.let {
                val selectedName = canonical(it)
                hostClasses[role] = selectedName
                ModuleDiagnostics.event(
                    "dexkitDiscovery",
                    "role=$role source=dexkit candidates=${matches.size} selected=$selectedName",
                )
                if (matches.size > 1) Log.w("DexKit 宿主类 [$role] 有 ${matches.size} 个候选，取 $selectedName")
                else Log.d("DexKit 宿主类 [$role] -> $selectedName")
            } ?: run {
                ModuleDiagnostics.event("dexkitDiscovery", "role=$role source=dexkit candidates=0 result=MISS")
                Log.w("DexKit 宿主类 [$role] 未命中，包=$packageName")
            }
        }
        find("com.tencent.qqmusic.activity.base", "stackLayout") { data ->
            data.methods.any { it.name == "drawMinibarTransitionLayer" &&
                it.paramTypeNames == listOf("android.graphics.Canvas") }
        }
        find("com.tencent.qqmusic.fragment.mainpage", "mainDeskViewPager") { data ->
            data.methods.any { it.name == "isViewPagerScroll" && it.returnTypeName == "boolean" &&
                it.paramTypeNames.isEmpty() }
        }
        find(
            "com.tencent.qqmusic.fragment.morefeatures", "moreFeaturesFragment",
            predicate = { data -> data.methods.any { it.name == "onViewCreated" &&
                it.paramTypeNames.firstOrNull() == "android.view.View" } },
            prefer = { it.simpleName.contains("MoreFeatures", ignoreCase = true) },
        )
        find(
            "com.tencent.qqmusic.fragment.debug", "baseRecyclerSettingFragment",
            prefer = { it.simpleName.contains("BaseRecyclerSettingFragment", ignoreCase = true) },
            canonical = { data ->
                runCatching { data.getInstance(classLoader) }.getOrNull()?.let { clazz ->
                    generateSequence(clazz) { it.superclass }
                        .firstOrNull { it.simpleName.contains("BaseRecyclerSettingFragment", ignoreCase = true) }
                        ?.name
                } ?: data.name
            },
        ) { data ->
            (!data.name.contains("$") &&
                data.simpleName.contains("BaseRecyclerSettingFragment", ignoreCase = true)) ||
                data.methods.any { it.name == "onViewCreated" &&
                    it.paramTypeNames == listOf("android.view.View", "android.os.Bundle") }
        }
        find("com.tencent.qqmusic.fragment.morefeatures.ui", "topEntranceView") { data ->
            data.methods.any { it.name == "setData" && it.paramTypeNames == listOf("java.util.List") }
        }
        find(
            "com.tencent.qqmusic.fragment.morefeatures.settings.base", "baseSettingPackage",
            prefer = { it.simpleName.contains("BaseSettingPackage", ignoreCase = true) },
        ) { data ->
            !Modifier.isInterface(data.modifiers) && data.methods.any {
                it.paramTypeNames.isEmpty() &&
                    (it.returnTypeName == "java.util.concurrent.CopyOnWriteArrayList" ||
                        it.returnTypeName == "java.util.List" ||
                        it.returnTypeName == "java.util.ArrayList")
            }
        }
        val promoViews = dexHelper.classesInPackage("com.tencent.qqmusic.fragment.folderalbum.vip")
            .filter { data ->
                !data.name.contains("$") &&
                    (data.simpleName.contains("Banner", ignoreCase = true) ||
                        data.simpleName.contains("AdBar", ignoreCase = true))
            }
        promoViews.firstOrNull { it.simpleName.contains("Child", ignoreCase = true) }
            ?.let { hostClasses["childPlaylistBanner"] = it.name }
        promoViews.firstOrNull { it.simpleName.contains("Vip", ignoreCase = true) }
            ?.let { hostClasses["vipPlaylistBanner"] = it.name }
        ModuleDiagnostics.event(
            "dexkitDiscovery",
            "role=playlistPromos source=dexkit candidates=${promoViews.size} " +
                "child=${hostClasses["childPlaylistBanner"].orEmpty()} vip=${hostClasses["vipPlaylistBanner"].orEmpty()}",
        )
        Log.d("DexKit 歌单推广类：${promoViews.joinToString { it.name }}")
        find(
            "com.tencent.qqmusic.albumdetail.ui.viewholders", "albumV2IntroHolder",
            predicate = { data -> !data.name.contains("$") && data.simpleName.contains("V2", ignoreCase = true) &&
                data.methods.any { it.name == "onHolderCreated" && it.paramTypeNames == listOf("android.view.View") } &&
                data.fields.any { it.name == "tvAlbumDetail" } },
            prefer = { it.simpleName.contains("V2Introduce", ignoreCase = true) },
        )
        find(
            "com.tencent.qqmusic.albumdetail.ui", "albumDetailsFragment",
            predicate = { data -> data.methods.any { it.name == "createView" &&
                it.paramTypeNames == listOf("android.view.LayoutInflater", "android.view.ViewGroup", "android.os.Bundle") } },
            prefer = { it.simpleName.contains("More", ignoreCase = true) },
        )
        find("com.tencent.qqmusic.albumdetail.ui.view", "albumActionSheet") { data ->
            data.methods.any { it.name == "onCreate" && it.paramTypeNames == listOf("android.os.Bundle") }
        }
        find("com.tencent.qqmusic.fragment.mymusic.userinfo", "listenDaysView") { data ->
            !data.name.contains("$") && data.simpleName.contains("ListenDays", ignoreCase = true)
        }
        find("com.tencent.qqmusic.ui.commercial", "identityTextView") { data ->
            !data.name.contains("$") && data.simpleName.contains("LightText", ignoreCase = true)
        }
        // 7903 moved the home earning icon from the old ViewStub into a controller
        // that creates HomeEarningView directly. Keep the semantic classes in the
        // DexKit role table for the feature hook to consume.
        find("com.tencent.qqmusic.ui.desktopheader", "homeEarningView") { data ->
            !data.name.contains("$") && data.simpleName.contains("HomeEarningView", ignoreCase = true)
        }
        find("com.tencent.qqmusic.ui.desktopheader", "homeEarningController") { data ->
            !data.name.contains("$") && data.simpleName.contains("HomeEarningController", ignoreCase = true)
        }
        find("com.tencent.qqmusic.modular.module.musichall.views.widget", "cornerArtView") { data ->
            !data.name.contains("$") && data.simpleName.contains("BgCornerImageView", ignoreCase = true)
        }
        find("com.tencent.qqmusic.modular.module.musichall.views.widget", "mainArtView") { data ->
            !data.name.contains("$") && data.simpleName.contains("BgMainImageView", ignoreCase = true)
        }
        resolveDialogBuilder()
        resolveWebPageClients()
    }

    /** Locate the host's QQMusicDialog builder by its public method contract. */
    private fun HookInfo.resolveDialogBuilder() {
        val candidates = dexHelper.classesInPackage("com.tencent.qqmusic.ui")
            .mapNotNull { data ->
                val methods = data.methods
                val score = listOf(
                    methods.any { it.paramTypeNames == listOf("java.lang.String") },
                    methods.any { it.paramTypeNames == listOf("android.view.View") },
                    methods.any { it.paramTypeNames == listOf("boolean") },
                    methods.any { it.paramCount == 0 && it.returnTypeName == "android.app.Dialog" },
                    methods.any {
                        it.paramTypeNames == listOf("java.lang.String", "android.view.View\$OnClickListener")
                    },
                ).count { it }
                if (score < 4) null else data to score
            }
        val selected = candidates.maxWithOrNull(
            compareBy<Pair<org.luckypray.dexkit.result.ClassData, Int>> { it.second }
                .thenBy { it.first.simpleName.contains("QQMusicDialogBuilder", ignoreCase = true) },
        )?.first
        if (selected == null) {
            ModuleDiagnostics.event("dexkitDiscovery", "role=qqMusicDialogBuilder source=dexkit candidates=0 result=MISS")
            Log.w("DexKit QQ 音乐弹窗 Builder 未命中")
            return
        }
        hostClasses["qqMusicDialogBuilder"] = selected.name
        ModuleDiagnostics.event(
            "dexkitDiscovery",
            "role=qqMusicDialogBuilder source=dexkit candidates=${candidates.size} selected=${selected.name}",
        )
        if (candidates.size > 1) {
            Log.w("DexKit QQ 音乐弹窗 Builder 有 ${candidates.size} 个候选，取 ${selected.name}")
        } else {
            Log.d("DexKit QQ 音乐弹窗 Builder -> ${selected.name}")
        }
    }

    /** Locate host WebView callback implementations by callback method signatures. */
    private fun HookInfo.resolveWebPageClients() {
        val packages = listOf(
            "com.tencent.qqmusic.fragment.webview.callbacks",
            "com.tencent.qqmusic.fragment.webview.refactory",
            "com.tme.rif.service.webbridge",
            "com.tme.lib_webcontain_webview.engine.webview.core",
        )
        val candidates = packages.flatMap { packageName ->
            dexHelper.classesInPackage(packageName)
        }.filter { data ->
            data.methods.any { method ->
                !Modifier.isAbstract(method.modifiers) && (
                    (method.name == "onPageStarted" && method.paramCount >= 2) ||
                        (method.name == "shouldInterceptRequest" && method.paramCount >= 2)
                    )
            }
        }.distinctBy { it.name }
        webPageClients.clear()
        webPageClients.addAll(candidates.map { it.name })
        ModuleDiagnostics.event(
            "dexkitDiscovery",
            "role=webPageClients source=dexkit candidates=${candidates.size} " +
                "selected=${candidates.joinToString { it.name }}",
        )
        if (candidates.isEmpty()) {
            Log.w("DexKit 网页回调类未命中，将使用稳定回退列表")
        } else {
            Log.d("DexKit 网页回调类：${candidates.joinToString { it.name }}")
        }
    }

}
