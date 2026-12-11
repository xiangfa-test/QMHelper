package me.kofua.qmhelper.host

import me.kofua.qmhelper.data.*
import me.kofua.qmhelper.utils.DexHelper
import me.kofua.qmhelper.utils.isStatic

internal class OnDemandHookDiscovery(private val dexHelper: DexHelper) {
    /** These methods are used by delayed sign-in or explicit file operations. */
    fun build(): HookInfo = HookInfo().apply {
        locateHookGroup("请求头") {
            webRequestHeaders = WebRequestHeaders().apply {
                val getUAMethod = dexHelper.findMethodUsingString(
                    " ReleasedForAndroid["
                ).firstOrNull()?.let { dexHelper.decodeMethodIndex(it) } ?: return@apply
                val clazz = getUAMethod.declaringClass
                val getCookiesMethod = clazz.declaredMethods.find { m ->
                    m.returnType == String::class.java && m.parameterTypes.let { it.size == 1 && it[0] == String::class.java }
                } ?: return@apply
                val instanceField = clazz.declaredFields.find { it.type == clazz } ?: return@apply
                this.clazz = clazz { name = clazz.name }
                instance = field { name = instanceField.name }
                getCookies = method { name = getCookiesMethod.name }
                getUA = method { name = getUAMethod.name }
            }
        }
        locateHookGroup("账号状态") {
            userManager = UserManager().apply {
                val candidates = dexHelper.findMethodUsingString(
                    "getMusicUin",
                    matchPrefix = true,
                    returnType = String::class.java,
                    parameterCount = 0,
                    findFirst = false,
                )
                for (getMusicUinMethod in candidates) {
                    val owner = getMusicUinMethod.declaringClass
                    val getMethod = owner.declaredMethods.firstOrNull {
                        it.isStatic && it.returnType == owner && it.parameterTypes.isEmpty()
                    } ?: continue
                    val isLoginMethod = dexHelper.findMethodUsingString(
                        "isLogin",
                        matchPrefix = true,
                        declaringClass = owner,
                        returnType = Boolean::class.javaPrimitiveType,
                        parameterCount = 0,
                    ).firstOrNull() ?: continue
                    clazz = clazz { name = owner.name }
                    get = method { name = getMethod.name }
                    getMusicUin = method { name = getMusicUinMethod.name }
                    isLogin = method { name = isLoginMethod.name }
                    break
                }
            }
        }
        locateHookGroup("本地音乐索引") {
            eKeyManager = AudioStreamEKeyManager().apply {
                val getFileEKeyMethod = dexHelper.findMethodUsingString(
                    "getFileEKey filePath is empty!"
                ).firstOrNull()?.let { dexHelper.decodeMethodIndex(it) }
                    ?: return@apply
                val eKeyManagerClass = getFileEKeyMethod.declaringClass
                val instanceField = eKeyManagerClass.declaredFields.find {
                    it.type == eKeyManagerClass
                } ?: return@apply
                clazz = clazz { name = eKeyManagerClass.name }
                instance = field { name = instanceField.name }
                getFileEKey = method { name = getFileEKeyMethod.name }
            }
        }
        locateHookGroup("本地音乐处理") {
            eKeyDecryptor = EKeyDecryptor().apply {
                val decryptFileMethod = dexHelper.findMethodUsingString(
                    "decryptFile srcFilePath = "
                ).firstOrNull()?.let { dexHelper.decodeMethodIndex(it) } ?: return@apply
                val companionClass = decryptFileMethod.declaringClass
                val decryptorClass = companionClass.declaringClass ?: return@apply
                val instanceField = decryptorClass.declaredFields.find {
                    it.type == companionClass
                } ?: return@apply
                clazz = clazz { name = decryptorClass.name }
                instance = field { name = instanceField.name }
                decryptFile = method { name = decryptFileMethod.name }
            }
        }
    }
}
