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
internal class HostPlayerDiscovery(
    private val classLoader: ClassLoader,
    private val dexHelper: DexHelper,
) {
    fun resolve(info: HookInfo) = info.resolvePlayerAndStartup()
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

}

