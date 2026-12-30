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
        val settingClass = locateHookGroup("宿主设置") {
            NativeSettingsDiscovery(classLoader, dexHelper).resolve(this)
        }
        locateHookGroup("播放页和启动") { resolvePlayerAndStartup() }
        locateHookGroup("响应和下载广告") { resolveResponsesAndDownloadAds() }
        locateHookGroup("内容视图") { resolveContentViews(settingClass) }
        locateHookGroup("存储和广告") { resolveStorageAndAds() }
        FeatureHookDiscovery(dexHelper).resolve(this)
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
        val newController = "com.tencent.qqmusic.business.ad.mytabsecondfloor.j".from(classLoader)
        val canPull = newController?.let {
            findMethodExactOrNull(it, "q")
                ?.takeIf { method ->
                    method.returnType == Boolean::class.javaPrimitiveType && method.parameterTypes.isEmpty()
                }
        } ?: run {
            val controller = dexHelper.findMethodUsingString(
                "resendEvent CanPullToEntranceEvent when login",
                findFirst = false,
            ).map { it.declaringClass }.distinct().singleOrNull {
                it.name.startsWith("com.tencent.qqmusic.fragment.mymusic.")
            } ?: "com.tencent.qqmusic.fragment.mymusic.my.mytabpull.l".from(classLoader) ?: return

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
            val showBubbleMethod =
                "com.tencent.qqmusic.modular.module.musichall.views.viewholders.cell.MyMusicBubbleViewHolder"
                    .from(classLoader)?.declaredMethods?.find {
                        it.name == "showTaskAndVipBubble"
                    } ?: run {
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
            val candidates = arrayOf(
                "com.tencent.qqmusic.fragment.morefeatures.mode.ModeSettingFragmentNew",
                "com.tencent.qqmusic.fragment.morefeatures.ModeSettingFragment",
            )
            name = candidates.firstNotNullOfOrNull { it.probeClass(classLoader)?.name }
                ?: dexHelper.findMethodUsingString("runningModeSetting").firstOrNull()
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
            val c = "com.tencent.qqmusic.albumdetail.ui.viewholders.AlbumIntroduceViewHolder"
                .probeClass(classLoader) ?: dexHelper.findMethodUsingString("tvAlbumDetail")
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
        }
        albumTagViewHolder = AlbumTagViewHolder().apply {
            val clazz = "com.tencent.qqmusic.albumdetail.ui.viewholders.AlbumTagViewHolder"
                .probeClass(classLoader)?.name ?: dexHelper.findMethodUsingString("tvAlbumInfo")
                .firstOrNull()?.let { dexHelper.decodeMethodIndex(it) }
                ?.declaringClass?.name ?: return@apply
            this.clazz = clazz { name = clazz }
            onHolderCreated = albumIntroViewHolder.onHolderCreated
        }
        settingView = SettingView().apply {
            val clazz = "com.tencent.qqmusic.fragment.morefeatures.settings.view.SettingView"
                .probeClass(classLoader) ?: dexHelper.findMethodUsingString(
                "initView: titleText "
            ).firstOrNull()?.let { dexHelper.decodeMethodIndex(it) }
                ?.declaringClass ?: return@apply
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
        }
    }

    private fun HookInfo.resolveStorageAndAds() {
        storageVolume = clazz {
            name = "com.tencent.qqmusiccommon.storage.StorageVolume".from(classLoader)?.name
                ?: dexHelper.findMethodUsingString("StorageVolume [mStorageId=")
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
