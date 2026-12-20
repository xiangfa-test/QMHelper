package me.kofua.qmhelper

import me.kofua.qmhelper.utils.findConstructorOrNull
import me.kofua.qmhelper.utils.findMethodExactOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** 定位层的参数匹配与重载选择。 */
class ReflectionLocatorTest {

    @Suppress("unused")
    private class Sample {
        fun noArgs() = "no-args"
        fun oneString(value: String?) = value ?: ""
        fun oneInt(value: Int) = value
        fun oneInteger(value: Int?) = value ?: -1
        fun oneLong(value: Long) = value
        fun oneBoolean(value: Boolean) = value
        fun oneByteArray(value: ByteArray?) = value?.size ?: 0
        fun overloaded(value: String) = "string"
        fun overloaded(value: Int) = "int"
        fun overloaded(value: Any?) = "any"
        fun varargLike(first: String, second: String) = first + second
        constructor()
        constructor(value: String)
        constructor(value: Int)
    }

    private open class Parent {
        private fun inherited(value: Long) = value
    }

    private class Child : Parent()

    @Test
    fun exactLookupStillHandlesInheritedWildcardAndArrayNames() {
        val inherited = findMethodExactOrNull(Child::class.java, "inherited", "long")
        assertEquals(42L, inherited?.invoke(Child(), 42L))
        assertNotNull(findMethodExactOrNull(clazz, "oneString", null))
        assertNotNull(findMethodExactOrNull(clazz, "oneByteArray", "byte[]"))
        assertNotNull(findMethodExactOrNull(clazz, "oneByteArray", "[B"))
    }

    private val clazz = Sample::class.java

    @Test
    fun `无参方法可定位`() {
        assertNotNull(findMethodExactOrNull(clazz, "noArgs"))
    }

    @Test
    fun `类名与类对象两种写法都能匹配参数`() {
        assertNotNull(findMethodExactOrNull(clazz, "oneString", String::class.java))
        assertNotNull(findMethodExactOrNull(clazz, "oneString", "java.lang.String"))
        assertNotNull(findMethodExactOrNull(clazz, "oneInt", "int"))
        assertNotNull(findMethodExactOrNull(clazz, "oneLong", "long"))
        assertNotNull(findMethodExactOrNull(clazz, "oneBoolean", "boolean"))
        assertNotNull(findMethodExactOrNull(clazz, "oneByteArray", ByteArray::class.java))
    }

    @Test
    fun `装箱与基本类型区分`() {
        // 非空 Int 编译成基本类型 int
        assertNotNull(findMethodExactOrNull(clazz, "oneInt", "int"))
        // 可空 Int? 编译成装箱的 java.lang.Integer，用 "int" 匹配不到
        assertNull(findMethodExactOrNull(clazz, "oneInteger", "int"))
        assertNotNull(findMethodExactOrNull(clazz, "oneInteger", "java.lang.Integer"))
        // 反过来，用 java.lang.Integer 也匹配不到基本类型 int
        assertNull(findMethodExactOrNull(clazz, "oneInt", "java.lang.Integer"))
    }

    @Test
    fun `重载按参数类型选择`() {
        val asString = findMethodExactOrNull(clazz, "overloaded", String::class.java)
        val asInt = findMethodExactOrNull(clazz, "overloaded", Int::class.javaPrimitiveType)
        val asAny = findMethodExactOrNull(clazz, "overloaded", Any::class.java)
        assertEquals(String::class.java, asString?.parameterTypes?.first())
        assertEquals(Int::class.javaPrimitiveType, asInt?.parameterTypes?.first())
        assertEquals(Any::class.java, asAny?.parameterTypes?.first())
    }

    @Test
    fun `参数个数不符时不匹配`() {
        assertNull(findMethodExactOrNull(clazz, "varargLike", String::class.java))
        assertNotNull(findMethodExactOrNull(clazz, "varargLike", String::class.java, String::class.java))
    }

    @Test
    fun `方法不存在返回 null`() {
        assertNull(findMethodExactOrNull(clazz, "noSuchMethod"))
        assertNull(findMethodExactOrNull(clazz, null))
    }

    @Test
    fun `构造器按参数类型选择`() {
        val noArg = findConstructorOrNull(clazz)
        val stringCtor = findConstructorOrNull(clazz, String::class.java)
        val intCtor = findConstructorOrNull(clazz, "int")
        assertEquals(0, noArg?.parameterCount)
        assertEquals(String::class.java, stringCtor?.parameterTypes?.first())
        assertEquals(Int::class.javaPrimitiveType, intCtor?.parameterTypes?.first())
    }

    @Test
    fun `构造器不存在返回 null`() {
        assertNull(findConstructorOrNull(clazz, Long::class.java, Long::class.java))
    }
}
