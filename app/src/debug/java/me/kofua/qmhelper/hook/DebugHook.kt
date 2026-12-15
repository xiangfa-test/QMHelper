package me.kofua.qmhelper.hook

import android.app.Activity
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import me.kofua.qmhelper.from
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.ClassLocator
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.MethodLocator
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.getObjectField
import me.kofua.qmhelper.utils.hookAfter
import me.kofua.qmhelper.utils.hookBefore
import org.json.JSONObject

/** 调试钩子：点击/长按/页面创建打点并转发 MLog；仅 debug 包且开启 enable_debug_hooks 时安装。 */
object DebugHook : BaseHook("DebugHook") {

    private const val CLS_MLOG = "com.tencent.qqmusiccommon.util.MLog"
    private const val CLS_HIPPY = "com.tencent.qqmusiccommon.hippy.bridge.WebApiHippyBridge"

    override fun install(host: HostApi) {
        host.hookBefore(
            MethodLocator("android.view.View", "setOnLongClickListener", listOf("android.view.View\$OnLongClickListener")),
        ) { param ->
            val listener = param.args.getOrNull(0) as? View.OnLongClickListener ?: return@hookBefore
            param.args[0] = View.OnLongClickListener { view ->
                Log.d("kofua, onLongClicked, view: $view, listener: ${listener.javaClass.name}")
                listener.onLongClick(view)
            }
        }

        host.hookBefore(
            MethodLocator("android.view.View", "setOnClickListener", listOf("android.view.View\$OnClickListener")),
        ) { param ->
            val listener = param.args.getOrNull(0) as? View.OnClickListener ?: return@hookBefore
            param.args[0] = View.OnClickListener { view ->
                Log.d("kofua, onClicked, view: $view, listener: ${listener.javaClass.name}")
                listener.onClick(view)
            }
        }

        host.hookBefore(
            MethodLocator("android.app.Activity", "onCreate", listOf("android.os.Bundle")),
        ) { param -> Log.d("kofua, creating activity: ${param.thisObject}") }

        val baseFragment = hookInfo.baseFragment.clazz.from(classLoader)
        baseFragment?.let { owner ->
            host.hookAfter(
                MethodLocator(
                    owner.name,
                    "onCreateView",
                    listOf("android.view.LayoutInflater", "android.view.ViewGroup", "android.os.Bundle"),
                ),
            ) { param ->
                Log.d("kofua, creating fragment: ${param.thisObject}, view: ${param.result}")
            }
        }

        hookMLog(host)
        hookHippy(host)
    }

    /** MLog → logcat。 */
    private fun hookMLog(host: HostApi) {
        val owner = host.clazz(ClassLocator(CLS_MLOG, "宿主日志入口")) ?: return
        val methods = owner.declaredMethods.filter { m ->
            java.lang.reflect.Modifier.isPublic(m.modifiers) && java.lang.reflect.Modifier.isStatic(m.modifiers) &&
                m.returnType == Void.TYPE && m.parameterTypes.let {
                    it.size >= 2 && it[0] == String::class.java && it[1] == String::class.java
                }
        }
        methods.forEach { m ->
            host.hookBefore(m) { param -> forward(param.executable.name, param.args) }
        }
    }

    private fun forward(name: String, args: Array<Any?>) {
        val tag = args.getOrNull(0) as? String ?: ""
        val message = args.getOrNull(1) as? String ?: ""
        val other = args.getOrNull(2)
        when (name) {
            "d" -> android.util.Log.d(tag, message, other as? Throwable)
            "e" -> android.util.Log.e(tag, message, other as? Throwable)
            "i" -> android.util.Log.i(tag, message, other as? Throwable)
            "v" -> android.util.Log.v(tag, message, other as? Throwable)
            "w" -> android.util.Log.w(tag, message, other as? Throwable)
        }
    }

    private fun hookHippy(host: HostApi) {
        val owner = host.clazz(ClassLocator(CLS_HIPPY, "Hippy 桥")) ?: return
        val invoke = owner.declaredMethods.firstOrNull { it.name == "invoke" } ?: return
        host.hookAfter(invoke) { param ->
            val datas = param.args.getOrNull(0)?.getObjectField("mDatas") as? Map<*, *>
            Log.d("kofua, invoke, hippyMapJson: ${JSONObject(datas ?: emptyMap<String, Any>())}")
        }
    }
}