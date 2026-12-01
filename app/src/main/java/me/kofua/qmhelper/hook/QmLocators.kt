package me.kofua.qmhelper.hook

import me.kofua.qmhelper.host.ClassLocator
import me.kofua.qmhelper.host.MethodLocator

/**
 * 宿主定位锚点配置表。
 *
 * 所有 `类名 / 方法签名` 集中写在这里，业务代码只引用常量：
 * 宿主升级后先看这张表改锚点，不用在 hook 逻辑里翻字符串。
 *
 * 已经迁移到 host 层的功能（锁屏、eKey）用这里的配置；还没迁移的老 hook 仍各自持有字符串。
 */
object QmLocators {

    // ------------------------------------------------------------------ 锁屏开关

    /** 宿主播放器偏好里的锁屏总开关。 */
    const val PREF_LOCK_SCREEN_ENABLE = "enableLockScreen"

    /** 偏好文件名（`qqmusicplayer.xml`）。 */
    const val PREF_LOCK_SCREEN_FILE = "qqmusicplayer"

    val sharedPrefsImpl = ClassLocator(
        anchor = "android.app.SharedPreferencesImpl",
        note = "系统偏好实现，用来拦 getBoolean",
    )

    val sharedPrefsEditor = ClassLocator(
        anchor = "android.app.SharedPreferencesImpl\$EditorImpl",
        note = "系统偏好编辑器，用来拦 putBoolean",
    )

    val sharedPrefsPutBoolean = MethodLocator(
        owner = sharedPrefsEditor.anchor,
        methodName = "putBoolean",
        parameterTypes = listOf(String::class.java, "boolean"),
        note = "写 enableLockScreen 的入口",
    )

    val sharedPrefsGetBoolean = MethodLocator(
        owner = sharedPrefsImpl.anchor,
        methodName = "getBoolean",
        parameterTypes = listOf(String::class.java, "boolean"),
        note = "读 enableLockScreen 的入口",
    )

    // ------------------------------------------------------------------ eKey 采集

    val eKeyDecryptor = ClassLocator(
        anchor = "com.tencent.qqmusicplayerprocess.audio.playermanager.EKeyDecryptor",
        note = "构造参数就是当前曲目的 eKey",
    )

    val eKeyDecryptCompanion = ClassLocator(
        anchor = "com.tencent.qqmusicplayerprocess.audio.playermanager.EKeyDecryptor\$a",
        note = "整文件解密入口",
    )

    val eKeyDecryptFile = MethodLocator(
        owner = eKeyDecryptCompanion.anchor,
        methodName = "a",
        parameterTypes = listOf(String::class.java, String::class.java, String::class.java),
        note = "a(srcFilePath, destFilePath, eKey)",
    )

    val eKeyTable = ClassLocator(
        anchor = "com.tencent.qqmusicplayerprocess.audio.playermanager.AudioStreamFileEKeyTable",
        note = "宿主自己的文件锁定表",
    )

    val eKeyTableQuery = MethodLocator(
        owner = eKeyTable.anchor,
        methodName = "query",
        parameterTypes = listOf(String::class.java),
        note = "query(filePath): eKey",
    )

    val eKeyTableInsert = MethodLocator(
        owner = eKeyTable.anchor,
        methodName = "insertOrUpdate",
        parameterTypes = listOf(String::class.java, String::class.java),
        note = "insertOrUpdate(filePath, eKey)",
    )
}