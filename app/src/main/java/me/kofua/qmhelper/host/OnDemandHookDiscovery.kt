package me.kofua.qmhelper.host

import me.kofua.qmhelper.data.*
import me.kofua.qmhelper.utils.DexHelper
import me.kofua.qmhelper.utils.Log
import me.kofua.qmhelper.utils.ModuleDiagnostics
import me.kofua.qmhelper.utils.isStatic
import java.lang.reflect.Modifier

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
        locateHookGroup("本地 eKey 表") {
            eKeyTable = EKeyTable().apply {
                // The table has one String -> String lookup and a self-typed singleton field.
                // Selecting by this contract survives package/class renaming and obfuscation.
                val matches = dexHelper.classesInPackage(
                    "com.tencent.qqmusicplayerprocess.audio.playermanager",
                ).asSequence().mapNotNull { data ->
                    val query = data.methods.singleOrNull { method ->
                        method.returnTypeName == "java.lang.String" &&
                            method.paramTypeNames == listOf("java.lang.String") &&
                            !Modifier.isStatic(method.modifiers)
                    } ?: return@mapNotNull null
                    val instance = data.fields.singleOrNull { field ->
                        field.typeName == data.name && Modifier.isStatic(field.modifiers)
                    } ?: return@mapNotNull null
                    Triple(data, query, instance)
                }.toList()
                val candidate = matches.singleOrNull() ?: matches.maxByOrNull { (data, query, _) ->
                    // A soft score keeps the structural search version-independent while
                    // preferring the host's conventional query method when several tables
                    // expose the same String -> String contract.
                    (if (query.name == "query") 4 else 0) +
                        (if (data.simpleName.contains("EKey", ignoreCase = true)) 2 else 0)
                } ?: run {
                    ModuleDiagnostics.event("dexkitDiscovery", "role=eKeyTable candidates=${matches.size} result=MISS")
                    Log.w("eKey 表：DexKit 未找到候选，数量=${matches.size}")
                    return@apply
                }
                if (matches.size > 1) {
                    Log.w("eKey 表：DexKit 候选不唯一=${matches.size}，按结构评分选择 ${candidate.first.name}#${candidate.second.name}")
                    ModuleDiagnostics.event(
                        "dexkitDiscovery",
                        "role=eKeyTable candidates=${matches.size} result=AMBIGUOUS selected=${candidate.first.name}",
                    )
                }
                clazz = clazz { name = candidate.first.name }
                query = method {
                    name = candidate.second.name
                    paramTypes = candidate.second.paramTypeNames.toTypedArray()
                }
                instance = field { name = candidate.third.name }
                ModuleDiagnostics.event(
                    "dexkitDiscovery",
                    "role=eKeyTable source=dexkit selected=${candidate.first.name} " +
                        "query=${candidate.second.name} instance=${candidate.third.name}",
                )
                Log.d("eKey 表：DexKit 定位 ${candidate.first.name}#${candidate.second.name}")
            }
        }
    }
}
