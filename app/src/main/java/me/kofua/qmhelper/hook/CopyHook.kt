package me.kofua.qmhelper.hook

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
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
import me.kofua.qmhelper.utils.HookEnv
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.copyToClipboard
import me.kofua.qmhelper.utils.findFieldOrNull
import me.kofua.qmhelper.utils.findMethodExactOrNull
import me.kofua.qmhelper.utils.from as loadHostClass
import me.kofua.qmhelper.utils.runCatchingOrNull
import me.kofua.qmhelper.utils.sPrefs
import me.kofua.qmhelper.utils.string
import me.kofua.qmhelper.utils.themeIdForDialog
import me.kofua.qmhelper.utils.toJSONObject
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.Collections
import java.util.WeakHashMap

/** 为评论和专辑文字提供可选中部分内容的复制对话框。 */
object CopyHook : HostFeatureHook("CopyHook") {

    private const val KEY = "copy_enhance"
    private const val EXPANDABLE_TEXT = "com.tencent.expandabletextview.ExpandableTextView"
    private const val ALBUM_INTRO_V2 =
        "com.tencent.qqmusic.albumdetail.ui.viewholders.AlbumV2IntroduceViewHolder"
    private const val ALBUM_DETAILS =
        "com.tencent.qqmusic.albumdetail.ui.view.AlbumIntroduceActionSheet"

    private const val ALBUM_DETAILS_FRAGMENT =
        "com.tencent.qqmusic.albumdetail.ui.AlbumDetailMoreFragment"

    @Volatile
    private var originalExpandableText: Field? = null

    // 只在宿主的 UI 线程访问。弱引用允许离开的专辑页面正常回收。
    private val albumTextViews = Collections.newSetFromMap(WeakHashMap<TextView, Boolean>())

    internal fun isSupported(host: HostApi): Boolean {
        val plugin = hookInfo.dataPlugin
        if (plugin.handleJsRequest.name.isNotEmpty() &&
            host.methodOf(plugin.clazz.from(classLoader), plugin.handleJsRequest) != null
        ) return true
        return listOf(
            hookInfo.albumIntroViewHolder.clazz.name,
            hookInfo.albumTagViewHolder.clazz.name,
            ALBUM_DETAILS_FRAGMENT, ALBUM_INTRO_V2, ALBUM_DETAILS,
        ).filter(String::isNotEmpty).any { it.loadHostClass(classLoader) != null }
    }

    override fun install(host: HostApi): AdapterResult {
        if (!sPrefs.getBoolean(KEY, false)) return AdapterResult.skipped()

        val installed = listOf(
            hookCommentCopy(host),
            hookExpandableTouch(host),
            hookLegacyAlbumIntro(host),
            hookAlbumTags(host),
            hookAlbumDetailsFragment(host),
            hookNamedAlbumText(host, ALBUM_INTRO_V2, "onHolderCreated", View::class.java, "tvAlbumDetail"),
            hookNamedAlbumText(
                host, ALBUM_DETAILS, "onCreate", Bundle::class.java, "introduceTextView", "recommendTextView",
            ),
        ).count { it }
        if (installed == 0) return AdapterResult.failed("长按自由复制未挂载")
        Log.done("长按复制：已接管 $installed 处")
        return AdapterResult.ok(installed)
    }

    private fun hookCommentCopy(host: HostApi): Boolean {
        val plugin = hookInfo.dataPlugin
        val method = host.methodOf(plugin.clazz.from(classLoader), plugin.handleJsRequest)
        return host.hookBefore(method) { param ->
            if (param.args.getOrNull(2) != "setClipboard") return@hookBefore
            val args = param.args.getOrNull(3) as? Array<*> ?: return@hookBefore
            val text = (args.firstOrNull() as? String)
                ?.runCatchingOrNull { toJSONObject() }
                ?.optString("text")?.replace("\\n", "\n")
                ?.takeIf { it.isNotBlank() } ?: return@hookBefore
            val runtime = RobustReflection.get(param.thisObject, plugin.runtime.name) ?: return@hookBefore
            val activity = RobustReflection.call(runtime, plugin.activity.name) as? Activity ?: return@hookBefore
            if (showCopyDialog(activity, text)) param.result = null
        }
    }

    private fun hookExpandableTouch(host: HostApi): Boolean {
        val owner = host.clazz(ClassLocator(EXPANDABLE_TEXT)) ?: return false
        val method = findMethodExactOrNull(owner, "onTouchEvent", MotionEvent::class.java)
            ?.takeIf { it.declaringClass == owner } ?: return false
        val sourceText = owner.declaredFields.singleOrNull {
            it.type == CharSequence::class.java && !Modifier.isStatic(it.modifiers)
        }?.let { owner.findFieldOrNull(it.name) }
        originalExpandableText = sourceText

        return host.hookAfter(method) { param ->
            val textView = param.thisObject as? TextView ?: return@hookAfter
            val motion = param.args.firstOrNull() as? MotionEvent ?: return@hookAfter
            // 该控件会先处理手势再返回 false。保留 DOWN 才能收到后续的长按和取消事件。
            if (motion.actionMasked == MotionEvent.ACTION_DOWN &&
                param.result == false && textView in albumTextViews
            ) {
                param.result = true
            }
        }
    }

    private fun hookLegacyAlbumIntro(host: HostApi): Boolean {
        val info = hookInfo.albumIntroViewHolder
        val owner = info.clazz.from(classLoader) ?: return false
        val view = owner.findFieldOrNull("tvAlbumDetail")
            ?: host.locator.field(owner, info.tvAlbumDetail.name) ?: return false
        val content = owner.findFieldOrNull("lastTextContent")
            ?: owner.findFieldOrNull(info.lastTextContent.name)
        val method = host.methodOf(owner, info.onHolderCreated)
            ?.takeIf { it.declaringClass == owner } ?: return false
        return host.hookAfter(method) { param ->
            val holder = param.thisObject
            val textView = view.read(holder) as? TextView ?: return@hookAfter
            bindAlbumText(textView) { content?.read(holder) as? CharSequence }
        }
    }

    private fun hookAlbumTags(host: HostApi): Boolean {
        val info = hookInfo.albumTagViewHolder
        val owner = info.clazz.from(classLoader) ?: return false
        val method = findMethodExactOrNull(owner, "onHolderCreated", View::class.java)
            ?.takeIf { it.declaringClass == owner } ?: return false
        val fields = owner.declaredFields.filter {
            TextView::class.java.isAssignableFrom(it.type) && !Modifier.isStatic(it.modifiers)
        }.mapNotNull { owner.findFieldOrNull(it.name) }
        return hookAlbumTextFields(host, method, fields)
    }

    private fun hookAlbumDetailsFragment(host: HostApi): Boolean {
        val owner = ALBUM_DETAILS_FRAGMENT.loadHostClass(classLoader) ?: return false
        val method = findMethodExactOrNull(
            owner, "createView", LayoutInflater::class.java, ViewGroup::class.java, Bundle::class.java,
        )?.takeIf { it.declaringClass == owner } ?: return false
        val fields = owner.declaredFields.filter {
            it.type.name == EXPANDABLE_TEXT && !Modifier.isStatic(it.modifiers)
        }.mapNotNull { owner.findFieldOrNull(it.name) }
        return hookAlbumTextFields(host, method, fields)
    }

    private fun hookNamedAlbumText(
        host: HostApi,
        className: String,
        methodName: String,
        parameterType: Class<*>,
        vararg fieldNames: String,
    ): Boolean {
        val owner = className.loadHostClass(classLoader) ?: return false
        val method = findMethodExactOrNull(owner, methodName, parameterType)
            ?.takeIf { it.declaringClass == owner } ?: return false
        val fields = fieldNames.mapNotNull { host.locator.field(owner, it) }
        return hookAlbumTextFields(host, method, fields)
    }

    private fun hookAlbumTextFields(host: HostApi, method: Method, fields: List<Field>): Boolean {
        if (fields.isEmpty()) return false
        return host.hookAfter(method) { param ->
            fields.forEach { field ->
                (field.read(param.thisObject) as? TextView)?.let { bindAlbumText(it) }
            }
        }
    }

    private fun Field.read(receiver: Any?): Any? = runCatching { get(receiver) }.getOrNull()

    private fun bindAlbumText(textView: TextView, content: (() -> CharSequence?)? = null) {
        albumTextViews.add(textView)
        textView.setOnLongClickListener {
            val unabridged = content?.invoke()?.takeIf { it.isNotBlank() }
                ?: (originalExpandableText?.read(textView) as? CharSequence)?.takeIf { it.isNotBlank() }
            if (!textView.isAttachedToWindow) return@setOnLongClickListener false
            val activity = HookEnv.currentActivity?.takeIf {
                it.window.peekDecorView() === textView.rootView || textView.hasWindowFocus()
            }
            showCopyDialog(activity ?: textView.context, (unabridged ?: textView.text).toString())
        }
    }

    private fun showCopyDialog(context: Context, text: String): Boolean {
        if (text.isBlank() || (context is Activity && (context.isFinishing || context.isDestroyed))) {
            return false
        }

        val dialog = try {
            AlertDialog.Builder(context, themeIdForDialog)
                .setTitle(string(R.string.copy_enhance))
                .setMessage(text)
                .setPositiveButton(string(R.string.share)) { _, _ ->
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, text)
                    }
                    context.startActivity(Intent.createChooser(send, string(R.string.share_copy_content)))
                }
                .setNeutralButton(string(R.string.copy_all)) { _, _ ->
                    text.copyToClipboard()
                    BannerTips.success(R.string.copy_success)
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        } catch (_: WindowManager.BadTokenException) {
            Log.w("自由复制：页面窗口不可用")
            return false
        }

        dialog.findViewById<TextView>(android.R.id.message)?.setTextIsSelectable(true)
        return true
    }
}
