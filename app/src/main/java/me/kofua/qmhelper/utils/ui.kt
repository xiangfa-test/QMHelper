package me.kofua.qmhelper.utils

import android.app.Activity
import me.kofua.qmhelper.ui.MusicDialog
import android.app.Dialog
import android.view.View
import androidx.annotation.StringRes
import androidx.annotation.StyleRes
import kotlinx.coroutines.suspendCancellableCoroutine
import me.kofua.qmhelper.hookInfo
import me.kofua.qmhelper.qmPackage
import kotlin.coroutines.resume

typealias ButtonClickListener = (v: View) -> Unit

val isBlackSkinInUse: Boolean
    get() = qmPackage.skinManagerClass?.callStaticMethod(hookInfo.skinManager.getSkinId) == "901"

@get:StyleRes
val themeIdForDialog: Int
    get() = if (isBlackSkinInUse)
        android.R.style.Theme_Material_Dialog_Alert
    else
        android.R.style.Theme_Material_Light_Dialog_Alert

internal fun Activity.showHostMessageDialog(
    showMethod: String,
    title: String,
    message: String,
    posText: String,
    negText: String,
    posClick: ButtonClickListener?,
    negClick: ButtonClickListener?,
): Dialog? =
    callMethodOrNullAs<Dialog?>(
        showMethod,
        title,
        message,
        posText,
        negText,
        posClick?.let { View.OnClickListener(it) },
        negClick?.let { View.OnClickListener(it) },
        false,
        false
    )

fun Activity.showMessageDialog(
    title: String,
    message: String,
    posText: String,
    negText: String = "",
    negClick: ButtonClickListener? = null,
    posClick: ButtonClickListener? = null,
): Dialog? {
    if (isDestroyed || isFinishing) return null
    // 同意前尚未初始化宿主定位，沿用强制更新弹窗的稳定入口。
    val method = if (Log.consentEntryOnly) "showMessageDialog" else hookInfo.appStarterActivity.showMessageDialog.name
    return method.ifNotEmpty { showMethod ->
        showHostMessageDialog(showMethod, title, message, posText, negText, posClick, negClick)
    } ?: MusicDialog(this, title, useHostSkin = !Log.consentEntryOnly).apply {
        message(message)
        if (negText.isNotBlank()) action(negText, click = negClick)
        action(posText, primary = true, click = posClick)
        show()
    }
}

suspend fun Activity.showMessageDialogX(
    title: String,
    message: String,
    posText: String,
    negText: String = "",
) = suspendCancellableCoroutine { cont ->
    val dialog = showMessageDialog(
        title, message, posText, negText,
        { cont.resume(false) },
        { cont.resume(true) },
    )
    cont.invokeOnCancellation { dialog?.dismiss() }
}

fun Activity.showMessageDialog(
    @StringRes title: Int,
    @StringRes message: Int,
    @StringRes posText: Int,
    @StringRes negText: Int? = null,
    negClick: ButtonClickListener? = null,
    posClick: ButtonClickListener? = null,
) = showMessageDialog(
    string(title),
    string(message),
    string(posText),
    negText?.let { string(it) } ?: "",
    negClick,
    posClick,
)

suspend fun Activity.showMessageDialogX(
    @StringRes title: Int,
    @StringRes message: Int,
    @StringRes posText: Int,
    @StringRes negText: Int? = null,
) = showMessageDialogX(
    string(title),
    string(message),
    string(posText),
    negText?.let { string(it) } ?: "",
)
