package me.kofua.qmhelper.host

import android.app.Activity
import android.app.Dialog
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import me.kofua.qmhelper.data.*
import me.kofua.qmhelper.paramTypes
import me.kofua.qmhelper.utils.*
import java.lang.Class as JavaClass
import java.lang.reflect.Modifier
import java.lang.reflect.Method

/** Discovers host methods and fields when no valid locator cache is available. */
internal class HookInfoDiscovery(
    private val classLoader: ClassLoader,
    private val dexHelper: DexHelper,
) {
    fun build(): HookInfo = HookInfo().apply {
        locateHookGroup("首页和开屏") { resolveHomeAndSplash() }
        locateHookGroup("我的页下拉") { resolveMinePullEntrance() }
        locateHookGroup("我的页个人卡片") { resolveMineHeaderAndCard() }
        locateHookGroup("宿主页面类") { resolveHostClasses() }
        val settingClass = locateHookGroup("宿主设置") {
            NativeSettingsDiscovery(classLoader, dexHelper).resolve(this)
        }
        locateHookGroup("更多页轻量占位") { MoreSettingsDiscovery(classLoader, dexHelper).resolve(this) }
        locateHookGroup("播放页和启动") { resolvePlayerAndStartup() }
        locateHookGroup("响应和下载广告") { resolveResponsesAndDownloadAds() }
        locateHookGroup("下载完成回调") { resolveDownloadHooks() }
        locateHookGroup("内容视图") { resolveContentViews(settingClass) }
        locateHookGroup("存储和广告") { resolveStorageAndAds() }
        FeatureHookDiscovery(dexHelper).resolve(this)
    }

    /** Page/view anchors are selected by their method contract, then cached by semantic role. */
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

    private fun HookInfo.resolveHomeAndSplash() {
        baseFragment = BaseFragment().apply {
            val resumeMethod = dexHelper.findMethodUsingString(
                "[onResume]this[%s]", true
            ).firstOrNull()?.run {
                dexHelper.findMethodInvoking(
                    this,
                    parameterShorty = "V",
                    findFirst = false
                ).asSequence().firstNotNullOfOrNull {
                    dexHelper.decodeMethodIndex(it)?.takeIf { m -> m.isAbstract }
                }
            } ?: return@apply
            clazz = clazz { name = resumeMethod.declaringClass.name }
            resume = method {
                name = resumeMethod.name
                paramTypes = resumeMethod.paramTypes
            }
        }
        splashAdapter = clazz {
            val splashAdapterClass =
                "com.tencentmusic.ad.adapter.madams.splash.OperExpertSplashAdapter"
                    .probeClass(classLoader) ?: dexHelper.findMethodUsingString(
                    "postSplashResult", true
                ).asSequence().firstNotNullOfOrNull {
                    dexHelper.decodeMethodIndex(it)
                }?.declaringClass ?: return@clazz
            name = splashAdapterClass.name
        }
    }

    private fun HookInfo.resolveMinePullEntrance() {
        // 21.1.0.3 moved the second-floor pull controller out of mytabpull.l.
        // The new listener checks j.q() before handling every gesture. Keep this
        // direct anchor ahead of the old string-derived path so a stale event
        // class cannot be mistaken for the actual availability gate.
        val canPull = run {
            val controller = dexHelper.findMethodUsingString(
                "resendEvent CanPullToEntranceEvent when login",
                findFirst = false,
            ).map { it.declaringClass }.distinct().singleOrNull {
                it.name.startsWith("com.tencent.qqmusic.fragment.mymusic.")
            } ?: return

            val onTouch = findMethodExactOrNull(controller, "onTouch", View::class.java, MotionEvent::class.java)
                ?: return
            dexHelper.findMethodInvoked(
                onTouch,
                returnType = Boolean::class.javaPrimitiveType,
                parameterCount = 0,
                declaringClass = controller,
                findFirst = false,
            ).distinct().singleOrNull() ?: return
        }
        minePullEntrance = MinePullEntrance().apply {
            clazz = clazz { name = canPull.declaringClass.name }
            this.canPull = method {
                name = canPull.name
                paramTypes = canPull.paramTypes
            }
        }
    }

    private fun HookInfo.resolveMineHeaderAndCard() {
        val header = "[handle20thEntranceData] dailySign="
        val profile = "MyMusicUserInfoEntranceController"
        val anchors = dexHelper.findStringAnchors(listOf(header, profile))
        fun owner(anchor: String, packagePrefix: String) =
            anchors[anchor].orEmpty().map { it.declaredClassName }.distinct().singleOrNull {
                it.startsWith(packagePrefix) && '$' !in it
            }

        owner(header, "com.tencent.qqmusic.fragment.mymusic.recommend.")?.let {
            mineHeader = clazz { name = it }
        }
        owner(profile, "com.tencent.qqmusic.fragment.mymusic.userinfo.")?.let {
            mineProfileCard = clazz { name = it }
        }
    }

    private fun HookInfo.resolvePlayerAndStartup() {
        vipWeakReminder = VipWeakReminder().apply {
            val show = dexHelper.findMethodUsingString(
                "[showDialogIfReady] show dialog, renderType=",
                returnType = Void.TYPE,
                parameterCount = 7,
                findFirst = false,
            ).singleOrNull { candidate ->
                val types = candidate.parameterTypes
                !candidate.isStatic &&
                    types[1] == String::class.java &&
                    (2..5).all { types[it] == View::class.java } &&
                    types[6].name == "com.tme.qqmusic.knative.data.KuiklyRouterInfo"
            } ?: return@apply
            clazz = clazz { name = show.declaringClass.name }
            showDialog = method {
                name = show.name
                paramTypes = show.paramTypes
            }
        }
        userInfoHolder = UserInfoHolder().apply {
            // 方法名 showTaskAndVipBubble 未混淆，直接按名取。
            val showBubbleMethod = run {
                    // 兜底：老链路（refreshVipIcons 宿主 + 短签名 VL 的 final 方法）
                    val clazz = dexHelper.findMethodUsingString("refreshVipIcons")
                        .firstOrNull()?.let { dexHelper.decodeMethodIndex(it) }
                        ?.declaringClass ?: return@apply
                    val clazzIndex = dexHelper.encodeClassIndex(clazz)
                    dexHelper.findMethodUsingString(
                        "3",
                        parameterShorty = "VL",
                        declaringClass = clazzIndex,
                        findFirst = false
                    ).asSequence().firstNotNullOfOrNull {
                        dexHelper.decodeMethodIndex(it)?.takeIf { m -> m.isFinal }
                    }
                } ?: return@apply
            clazz = clazz { name = showBubbleMethod.declaringClass.name }
            showBubble = method {
                name = showBubbleMethod.name
                paramTypes = showBubbleMethod.paramTypes
            }
        }
        topAreaDelegate = TopAreaDelegate().apply {
            // 21.x：initLiveGuide 搬到 playernew/view/live/g0；锚点 "[initLiveGuide]" 仍存活，两方法共用取第一个。
            val initLiveGuideMethod = dexHelper.findMethodUsingString("[initLiveGuide]")
                .firstOrNull()?.let { dexHelper.decodeMethodIndex(it) } ?: return@apply
            val clazz = initLiveGuideMethod.declaringClass
            val classIndex = dexHelper.encodeClassIndex(clazz)
            this.clazz = clazz { name = clazz.name }
            initLiveGuide = method {
                name = initLiveGuideMethod.name
                paramTypes = initLiveGuideMethod.paramTypes
            }
            // Legacy hosts colocated the two guides. A share miss must not discard the live guide.
            val showShareGuideMethod = dexHelper.findMethodUsingString(
                "ACTION_QQFRIEND",
                declaringClass = classIndex,
            ).asSequence().firstNotNullOfOrNull {
                dexHelper.decodeMethodIndex(it)
            } ?: return@apply
            showShareGuide = method {
                name = showShareGuideMethod.name
                paramTypes = showShareGuideMethod.paramTypes
            }
        }
        spManager = SpManager().apply {
            val clazz = dexHelper.findMethodUsingString("SPManager").firstOrNull()
                ?.let { dexHelper.decodeMethodIndex(it) }?.declaringClass ?: return@apply
            val getMethod = clazz.declaredMethods.find {
                it.isStatic && it.returnType == clazz && it.parameterTypes.isEmpty()
            } ?: return@apply
            this.clazz = clazz { name = clazz.name }
            get = method { name = getMethod.name }
        }
        appStarterActivity = AppStarterActivity().apply {
            val doOnCreateMethod = dexHelper
                .findMethodUsingString("Appstarter activity oncreate")
                .firstOrNull()?.let { dexHelper.decodeMethodIndex(it) }
                ?: return@apply
            val addSecondFragmentMethod = dexHelper
                .findMethodUsingString("[addSecondFragment] gotoFirstFragment").firstOrNull()
                ?.let { dexHelper.decodeMethodIndex(it) } ?: return@apply
            val appStarterActivityClass = doOnCreateMethod.declaringClass
            val showMessageDialogMethod = appStarterActivityClass.methods.find { m ->
                Dialog::class.java.isAssignableFrom(m.returnType) && m.parameterTypes.let {
                    it.size == 8 && it[0] == String::class.java && it[7] == Boolean::class.javaPrimitiveType
                }
            } ?: return@apply
            clazz = clazz { name = appStarterActivityClass.name }
            doOnCreate = method {
                name = doOnCreateMethod.name
                paramTypes = doOnCreateMethod.paramTypes
            }
            addSecondFragment = method { name = addSecondFragmentMethod.name }
            showMessageDialog = method { name = showMessageDialogMethod.name }
        }
        modeFragment = clazz {
            // 「简洁模式 / 运行模式」设置页：21.x 改为 morefeatures.mode.ModeSettingFragmentNew，旧锚点已消失。
            name = dexHelper.findMethodUsingString("runningModeSetting").firstOrNull()
                    ?.let { dexHelper.decodeMethodIndex(it) }?.declaringClass?.name
                ?: dexHelper.findMethodUsingString("ModeSettingFragmentNew").firstOrNull()
                    ?.let { dexHelper.decodeMethodIndex(it) }?.declaringClass?.name
                ?: return@clazz
            Log.d("modeFragment 命中：$name")
        }
    }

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
    private fun HookInfo.resolveDownloadHooks() {
        val candidates = dexHelper.classesInPackage("com.tencent.qqmusic.business.musicdownload")
        val taskMatches = candidates.asSequence().mapNotNull { data ->
            val getter = data.methods.singleOrNull { method ->
                method.name == "getFilePath" && method.paramTypeNames.isEmpty() &&
                    method.returnTypeName == "java.lang.String"
            } ?: return@mapNotNull null
            data to getter
        }.toList()
        val task = taskMatches.singleOrNull() ?: run {
            ModuleDiagnostics.event(
                "dexkitDiscovery",
                "role=downloadTask source=dexkit candidates=${taskMatches.size} result=MISS",
            )
            Log.w("下载回调：DexKit 未找到唯一任务类，候选=${taskMatches.size}")
            return
        }
        downloadHooks.task = clazz { name = task.first.name }
        downloadHooks.pathGetter = method {
            name = task.second.name
            paramTypes = task.second.paramTypeNames.toTypedArray()
        }

        val listenerMatches = candidates.asSequence().mapNotNull { data ->
            val finish = data.methods.singleOrNull { method ->
                method.name == "onFinish" && method.paramTypeNames.size == 1 &&
                    method.returnTypeName == "void"
            } ?: return@mapNotNull null
            data to finish
        }.toList()
        val listener = listenerMatches.singleOrNull()
        if (listener != null) {
            downloadHooks.listener = clazz { name = listener.first.name }
            downloadHooks.listenerFinish = method {
                name = listener.second.name
                paramTypes = listener.second.paramTypeNames.toTypedArray()
            }
        }

        val managerMatches = candidates.asSequence().mapNotNull { data ->
            val handle = data.methods.singleOrNull { method ->
                method.paramTypeNames.size == 1 && method.paramTypeNames.single() == task.first.name
            } ?: return@mapNotNull null
            data to handle
        }.toList()
        val manager = managerMatches.singleOrNull()
        if (manager != null) {
            downloadHooks.manager = clazz { name = manager.first.name }
            downloadHooks.managerHandle = method {
                name = manager.second.name
                paramTypes = manager.second.paramTypeNames.toTypedArray()
            }
        }
        if (listener == null) Log.w("下载回调：未找到唯一 onFinish 类，候选=${listenerMatches.size}")
        if (manager == null) Log.w("下载回调：未找到唯一任务处理类，候选=${managerMatches.size}")
        ModuleDiagnostics.event(
            "dexkitDiscovery",
            "role=downloadCallbacks source=dexkit task=${task.first.name} " +
                "listener=${listener?.first?.name.orEmpty()} listenerCandidates=${listenerMatches.size} " +
                "manager=${manager?.first?.name.orEmpty()} managerCandidates=${managerMatches.size}",
        )
        Log.d("下载回调：DexKit 定位 task=${task.first.name} listener=${listener?.first?.name} manager=${manager?.first?.name}")
    }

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
