package me.kofua.qmhelper.utils

import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.BatchFindMethodUsingStrings
import org.luckypray.dexkit.query.FindClass
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.enums.StringMatchType
import org.luckypray.dexkit.query.matchers.ClassMatcher
import org.luckypray.dexkit.query.matchers.InterfacesMatcher
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.query.matchers.MethodsMatcher
import org.luckypray.dexkit.result.ClassData
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Member
import java.lang.reflect.Method

/** Q音 混淆类/方法/字段的运行时索引（DexKit）；旧 long 索引接口以恒等语义保留。 */
class DexHelper(private val classLoader: ClassLoader) : AutoCloseable {

    private val bridge: DexKitBridge? = run {
        val loaded = StartupDiagnostics.measure("加载", "DexKit 原生库") { NativeLib.ensureLoaded() }
        if (!loaded) return@run null
        try {
            StartupDiagnostics.measure("加载", "DexKit 索引") {
                DexKitBridge.create(classLoader, true)
            }.also {
                Log.d("DexKit 索引就绪（classloader=${classLoader.javaClass.name}）")
            }
        } catch (t: Throwable) {
            Log.e("DexKit 初始化失败")
            Log.e(t)
            null
        }
    }

    val isReady: Boolean get() = bridge?.isValid == true

    // ------------------------------------------------------------------ 查找

    /** 按方法体内引用过的字符串定位方法；[matchPrefix] 为 false 时用 Contains（Q音 新文案带后缀，等值会失配）。 */
    fun findMethodUsingString(
        str: String,
        matchPrefix: Boolean = false,
        returnType: Class<*>? = null,
        parameterCount: Int = -1,
        parameterShorty: String? = null,
        declaringClass: Class<*>? = null,
        parameterTypes: Array<Class<*>>? = null,
        findFirst: Boolean = true,
    ): List<Method> {
        val raw = queryUsingString(str, if (matchPrefix) StringMatchType.StartsWith else StringMatchType.Contains)
        return raw.asSequence()
            .filter { it.matchesReturnType(returnType) }
            .filter { parameterCount < 0 || it.paramCount == parameterCount }
            .filter { parameterShorty == null || it.protoShortyOf() == parameterShorty }
            .filter { declaringClass == null || it.declaredClassName == declaringClass.name }
            .filter { parameterTypes.isNullOrEmpty() || it.matchesParamTypes(parameterTypes) }
            .mapNotNull { md ->
                val m = md.toMethodOrNull()
                if (m == null) Log.d("DexKit 解析失败: ${md.methodSign}")
                m
            }
            .let { if (findFirst) it.take(1).toList() else it.toList() }
            .also {
                Log.d(
                    "DexKit 字符串定位 [$str] raw=${raw.size} ok=${it.size}" +
                        if (raw.isNotEmpty()) " 首个=${raw.first().methodSign}" else ""
                )
            }
    }

    internal fun findStringAnchors(anchors: Collection<String>): Map<String, List<MethodData>> {
        val dexKit = bridge ?: return emptyMap()
        return runCatching {
            val query = BatchFindMethodUsingStrings().apply {
                groups(anchors.associateWith { listOf(it) }, StringMatchType.Contains, false)
            }
            dexKit.batchFindMethodUsingStrings(query)
        }.onFailure { Log.e(it) }.getOrDefault(emptyMap())
    }

    internal fun classData(name: String) = runCatching { bridge?.getClassData(name) }.getOrNull()

    /** Returns classes from a host package so callers can select by structure instead of a
     *  version-specific, obfuscated class name. The result is empty when DexKit is unavailable. */
    internal fun classesInPackage(packageName: String): List<ClassData> = runCatching {
        bridge?.findClass(FindClass().searchPackages(packageName)).orEmpty()
    }.onFailure { Log.w("DexKit 类包扫描失败 [$packageName]：${it.message}") }.getOrDefault(emptyList())

    internal fun implementations(type: String, packageName: String): List<ClassData> =
        bridge?.findClass(
            FindClass().searchPackages(packageName)
                .matcher(ClassMatcher().interfaces(InterfacesMatcher().add(type))),
        ).orEmpty()

    /** Finds host RecyclerView adapters by contract instead of an obfuscated class name. */
    internal fun recyclerAdapters(packageName: String): List<ClassData> = runCatching {
        bridge?.findClass(
            FindClass().searchPackages(packageName).matcher(
                ClassMatcher()
                    .superClass("androidx.recyclerview.widget.RecyclerView\$Adapter")
                    .addFieldForType("java.util.List")
                    .addMethod(MethodMatcher().name("getItemCount").returnType("int"))
                    .addMethod(MethodMatcher().name("getItemViewType").paramCount(1).returnType("int"))
                    .addMethod(MethodMatcher().name("onCreateViewHolder").paramCount(2))
                    .addMethod(MethodMatcher().name("onBindViewHolder").paramCount(2)),
            ),
        ).orEmpty()
    }.onFailure { Log.w("DexKit RecyclerView adapter 定位失败：${it.message}") }.getOrDefault(emptyList())

    private fun queryUsingString(str: String, matchType: StringMatchType): List<MethodData> {
        val dexKit = bridge ?: return emptyList()
        return try {
            val query = BatchFindMethodUsingStrings().apply {
                groups(mapOf("q" to listOf(str)), matchType, false)
            }
            dexKit.batchFindMethodUsingStrings(query)["q"]?.toList().orEmpty()
        } catch (t: Throwable) {
            Log.e("DexKit 批量字符串搜索失败 [$str]")
            Log.e(t)
            emptyList()
        }
    }

    private fun MethodData.matchesReturnType(type: Class<*>?): Boolean =
        type == null || returnTypeName == type.name

    private fun MethodData.matchesParamTypes(types: Array<Class<*>>): Boolean {
        if (paramTypeNames.size != types.size) return false
        return types.indices.all { i ->
            val want = types[i].name
            val got = paramTypeNames[i]
            got == want || got == types[i].simpleName
        }
    }

    /** DexKit 不直接给短签名，这里自行拼接。 */
    private fun MethodData.protoShortyOf(): String = buildString {
        append(returnTypeName.shortyOf())
        paramTypeNames.forEach { append(it.shortyOf()) }
    }

    private fun String.shortyOf(): Char = when (this) {
        "void" -> 'V'
        "boolean" -> 'Z'
        "byte" -> 'B'
        "char" -> 'C'
        "short" -> 'S'
        "int" -> 'I'
        "long" -> 'J'
        "float" -> 'F'
        "double" -> 'D'
        else -> 'L'
    }

    /** 定位调用了 [target] 的方法。 */
    fun findMethodInvoking(
        target: Member,
        returnType: Class<*>? = null,
        parameterCount: Int = -1,
        parameterShorty: String? = null,
        declaringClass: Class<*>? = null,
        parameterTypes: Array<Class<*>>? = null,
        findFirst: Boolean = true,
    ): List<Method> = query(findFirst) { matcher ->
        matcher.invokeMethods(MethodsMatcher().add(matcherOf(target)))
        if (returnType != null) matcher.returnType(returnType)
        if (parameterCount >= 0) matcher.paramCount(parameterCount)
        if (parameterShorty != null) matcher.protoShorty(parameterShorty)
        if (declaringClass != null) matcher.declaredClass(declaringClass)
        if (parameterTypes != null && parameterTypes.isNotEmpty()) matcher.paramTypes(*parameterTypes)
    }

    /** 定位被 [target] 调用的方法。 */
    fun findMethodInvoked(
        target: Member,
        returnType: Class<*>? = null,
        parameterCount: Int = -1,
        parameterShorty: String? = null,
        declaringClass: Class<*>? = null,
        parameterTypes: Array<Class<*>>? = null,
        findFirst: Boolean = true,
    ): List<Method> = query(findFirst) { matcher ->
        matcher.callerMethods(MethodsMatcher().add(matcherOf(target)))
        if (returnType != null) matcher.returnType(returnType)
        if (parameterCount >= 0) matcher.paramCount(parameterCount)
        if (parameterShorty != null) matcher.protoShorty(parameterShorty)
        if (declaringClass != null) matcher.declaredClass(declaringClass)
        if (parameterTypes != null && parameterTypes.isNotEmpty()) matcher.paramTypes(*parameterTypes)
    }

    // ------------------------------------------------------------------ 兼容层

    /** 旧接口兼容：恒等返回。 */
    fun decodeMethodIndex(member: Member): Member? = member

    fun encodeMethodIndex(member: Member): Member = member

    fun encodeClassIndex(clazz: Class<*>): Class<*> = clazz

    fun decodeClassIndex(clazz: Class<*>): Class<*>? = clazz

    fun decodeFieldIndex(field: Field): Field? = field

    fun encodeFieldIndex(field: Field): Field = field

    /** 预热全部索引。 */
    fun createFullCache() = runCatching { bridge?.initFullCache() }.onFailure {
        Log.w("initFullCache 失败（不影响使用）: ${it.message}")
    }

    override fun close() {
        runCatching { bridge?.close() }
    }

    // ------------------------------------------------------------------ 内部

    /** 包装为 DexKit matcher（重载歧义，显式分派）。 */
    private fun matcherOf(target: Member): MethodMatcher = when (target) {
        is Method -> MethodMatcher(target)
        is Constructor<*> -> MethodMatcher(target)
        else -> throw IllegalArgumentException("不支持的成员: $target")
    }

    private inline fun query(findFirst: Boolean, matcher: (MethodMatcher) -> Unit): List<Method> {
        val dexKit = bridge ?: return emptyList()
        return try {
            val query = FindMethod().apply {
                this.findFirst = findFirst
                this.matcher(MethodMatcher().apply(matcher))
            }
            dexKit.findMethod(query)
                .mapNotNull { it.toMethodOrNull() }
        } catch (t: Throwable) {
            Log.e("DexKit 查询失败")
            Log.e(t)
            emptyList()
        }
    }

    /** [MethodData] → [Method]；descriptor 解析失败时沿父类手工匹配（Q音 有方法挂在父类上）。 */
    private fun MethodData.toMethodOrNull(): Method? {
        runCatching { getMethodInstance(classLoader) }.getOrNull()?.let { return it.also { m -> m.isAccessible = true } }
        val declared = runCatching { declaredClass?.getInstance(classLoader) }.getOrNull() ?: return null
        val wanted = paramTypeNames
        var current: Class<*>? = declared
        while (current != null) {
            current.declaredMethods.firstOrNull { m ->
                m.name == methodName && m.parameterTypes.map { it.simpleName } == wanted.map { it.substringAfterLast('.') }
            }?.let { return it.also { m -> m.isAccessible = true } }
            current = current.superclass
        }
        return null
    }
}
