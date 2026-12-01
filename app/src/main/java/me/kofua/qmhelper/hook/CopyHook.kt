package me.kofua.qmhelper.hook

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.util.AttributeSet
import android.view.View
import android.widget.TextView
import me.kofua.qmhelper.R
import me.kofua.qmhelper.from
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.host.AdapterResult
import me.kofua.qmhelper.host.ClassLocator
import me.kofua.qmhelper.host.HostApi
import me.kofua.qmhelper.host.HostFeatureHook
import me.kofua.qmhelper.host.RobustReflection
import me.kofua.qmhelper.utils.BannerTips
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.MethodHookParam
import me.kofua.qmhelper.utils.callMethodAs
import me.kofua.qmhelper.utils.copyToClipboard
import me.kofua.qmhelper.utils.getObjectFieldAs
import me.kofua.qmhelper.utils.getObjectFieldOrNull
import me.kofua.qmhelper.utils.ifNotEmpty
import me.kofua.qmhelper.utils.longClick
import me.kofua.qmhelper.utils.runCatchingOrNull
import me.kofua.qmhelper.utils.sPrefs
import me.kofua.qmhelper.utils.string
import me.kofua.qmhelper.utils.themeIdForDialog
import me.kofua.qmhelper.utils.toJSONObject

typealias OnCopyAllListener = (text: CharSequence) -> Unit

/**
 * 长按自由复制：评论、专辑简介、专辑标签都能弹出可选中文本的对话框。
 *
 * 四个挂载点分别计数；字段读取走 [RobustReflection]，宿主少一个字段不会连累其它挂载点。
 */
object CopyHook : HostFeatureHook("CopyHook") {

    private const val KEY = "copy_enhance"
    private const val CLS_EXPANDABLE = "com.tencent.expandabletextview.ExpandableTextView"

    private var forceInterceptTouchField = ""

    override fun install(host: HostApi): AdapterResult {
        if (!sPrefs.getBoolean(KEY, false)) return AdapterResult.skipped()

        var installed = 0
        installed += hookJsClipboard(host)
        installed += hookExpandableTextView(host)
        installed += hookAlbumIntro(host)
        installed += hookAlbumTag(host)

        if (installed > 0) Log.done("长按复制：已接管 $installed 处")
        return AdapterResult.ok(installed)
    }

    /** 1) JS 桥里的 setClipboard：换成模块自己的复制对话框。 */
    private fun hookJsClipboard(host: HostApi): Int {
        val owner = hookInfo.dataPlugin.clazz.from(classLoader)
        val method = host.methodOf(owner, hookInfo.dataPlugin.handleJsRequest)
        return if (host.hookBefore(method) { param ->
                val dataPlugin = param.thisObject
                val jsMethod = param.args.getOrNull(2) as? String ?: return@hookBefore
                val params = param.args.getOrNull(3) as? Array<*> ?: return@hookBefore
                if (jsMethod != "setClipboard") return@hookBefore
                val text = (params.firstOrNull() as? String)
                    ?.runCatchingOrNull { toJSONObject() }
                    ?.optString("text")?.replace("\\n", "\n")
                    ?: return@hookBefore
                val runtime = RobustReflection.get(dataPlugin, hookInfo.dataPlugin.runtime.name)
                val activity = runtime?.callMethodAs<Activity?>(hookInfo.dataPlugin.activity.name)
                    ?: return@hookBefore
                showCopyDialog(activity, text, param)
                param.result = null
            }
        ) 1 else 0
    }

    /** 2) ExpandableTextView：关掉它自己的触摸拦截，长按才会走系统选择。 */
    private fun hookExpandableTextView(host: HostApi): Int {
        val owner = host.clazz(ClassLocator(CLS_EXPANDABLE, "ExpandableTextView")) ?: return 0
        val params = arrayOf<Any?>(
            Context::class.java,
            AttributeSet::class.java,
            Int::class.javaPrimitiveType,
        )
        return if (host.hookAfterConstructor(owner, params) { param ->
                val target = param.thisObject
                forceInterceptTouchField.ifEmpty {
                    owner.declaredFields.find {
                        it.type == Boolean::class.javaPrimitiveType && it.modifiers == 0 &&
                            RobustReflection.getBoolean(target, it.name)
                    }?.name?.also { forceInterceptTouchField = it }
                }.ifNotEmpty {
                    RobustReflection.set(target, it, false)
                }
            }
        ) 1 else 0
    }

    /** 3) 专辑简介：长按弹出复制对话框。 */
    private fun hookAlbumIntro(host: HostApi): Int {
        val owner = hookInfo.albumIntroViewHolder.clazz.from(classLoader)
        val method = host.methodOf(owner, hookInfo.albumIntroViewHolder.onHolderCreated)
        return if (host.hookAfter(method) { param ->
                val holder = param.thisObject
                val view = holder.getObjectFieldOrNull(
                    hookInfo.albumIntroViewHolder.tvAlbumDetail.name,
                ) as? View ?: return@hookAfter
                view.longClick { v ->
                    val text = holder.getObjectFieldOrNull(
                        hookInfo.albumIntroViewHolder.lastTextContent.name,
                    ) ?: ""
                    showCopyDialog(v.context, text.toString(), null) {
                        it.copyToClipboard()
                        BannerTips.success(R.string.copy_success)
                    }
                    true
                }
            }
        ) 1 else 0
    }

    /** 4) 专辑标签：把里面的 TextView 全部接上长按复制。 */
    private fun hookAlbumTag(host: HostApi): Int {
        val owner = hookInfo.albumTagViewHolder.clazz.from(classLoader)
        val method = host.methodOf(owner, hookInfo.albumTagViewHolder.onHolderCreated)
        return if (host.hookAfter(method) { param ->
                val holder = param.thisObject
                holder.javaClass.declaredFields
                    .filter { TextView::class.java.isAssignableFrom(it.type) }
                    .forEach { field ->
                        (holder.getObjectFieldAs<TextView?>(field.name))?.longClick { v ->
                            showCopyDialog(v.context, v.text, null) {
                                it.copyToClipboard()
                                BannerTips.success(R.string.copy_success)
                            }
                            true
                        }
                    }
            }
        ) 1 else 0
    }

    private fun showCopyDialog(
        context: Context,
        text: CharSequence,
        param: MethodHookParam?,
        onCopyAll: OnCopyAllListener? = null,
    ) {
        AlertDialog.Builder(context, themeIdForDialog).run {
            setTitle(string(R.string.copy_enhance))
            setMessage(text)
            setPositiveButton(string(R.string.share)) { _, _ ->
                context.startActivity(
                    Intent.createChooser(
                        Intent().apply {
                            action = Intent.ACTION_SEND
                            putExtra(Intent.EXTRA_TEXT, text)
                            type = "text/plain"
                        },
                        string(R.string.share_copy_content),
                    ),
                )
            }
            setNeutralButton(string(R.string.copy_all)) { _, _ ->
                param?.invokeOriginalMethod()
                onCopyAll?.invoke(text)
            }
            setNegativeButton(android.R.string.cancel, null)
            show()
        }.apply {
            findViewById<TextView>(android.R.id.message)?.setTextIsSelectable(true)
        }
    }
}