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
internal class HostHomeDiscovery(
    private val classLoader: ClassLoader,
    private val dexHelper: DexHelper,
) {
    fun resolve(info: HookInfo) = info.resolveHomeAndSplash()
    fun resolveMinePull(info: HookInfo) = info.resolveMinePullEntrance()
    fun resolveMineHeader(info: HookInfo) = info.resolveMineHeaderAndCard()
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

}

