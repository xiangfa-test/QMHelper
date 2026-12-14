package me.kofua.qmhelper

import me.kofua.qmhelper.host.RobustReflection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 安全反射层：读不到/写不进都要安静地返回默认值，绝不打断 hook。
 */
class RobustReflectionTest {

    @Suppress("unused")
    private class Holder {
        @JvmField
        var text: String = "hello"
        @JvmField
        var number: Int = 7
        @JvmField
        var flag: Boolean = true
        @JvmField
        var asNumber: Any = 42

        fun greet(name: String): String = "hi $name"
        fun boom(): String = throw IllegalStateException("boom")
    }

    private val holder = Holder()

    @Test
    fun `读已有字段`() {
        assertEquals("hello", RobustReflection.get(holder, "text"))
        assertEquals("hello", RobustReflection.getString(holder, "text"))
        assertEquals(7, RobustReflection.getInt(holder, "number"))
        assertTrue(RobustReflection.getBoolean(holder, "flag"))
    }

    @Test
    fun `读不存在的字段返回默认值`() {
        assertNull(RobustReflection.get(holder, "nope"))
        assertEquals("", RobustReflection.getString(holder, "nope"))
        assertEquals(-1, RobustReflection.getInt(holder, "nope", -1))
        assertFalse(RobustReflection.getBoolean(holder, "nope"))
    }

    @Test
    fun `类型不符时按默认值返回`() {
        // text 是 String，按 Int 读应回默认值
        assertEquals(99, RobustReflection.getInt(holder, "text", 99))
    }

    @Test
    fun `写字段与类型转换`() {
        assertTrue(RobustReflection.set(holder, "number", 13))
        assertEquals(13, holder.number)
        // Int 字段写 Long 值应自动收敛
        assertTrue(RobustReflection.set(holder, "number", 21L))
        assertEquals(21, holder.number)
        // 字符串字段写数字应转成字符串
        assertTrue(RobustReflection.set(holder, "text", 1234))
        assertEquals("1234", holder.text)
    }

    @Test
    fun `写不存在的字段返回 false`() {
        assertFalse(RobustReflection.set(holder, "nope", 1))
    }

    @Test
    fun `方法调用成功与异常都安全`() {
        assertEquals("hi iris", RobustReflection.call(holder, "greet", "iris"))
        assertNull(RobustReflection.call(holder, "boom"))
        assertNull(RobustReflection.call(holder, "noSuchMethod"))
        assertNull(RobustReflection.call(null, "anything"))
    }

    @Test
    fun `静态字段与方法`() {
        assertEquals("static-value", RobustReflection.staticField(Static::class.java, "CONST"))
        assertNull(RobustReflection.staticField(Static::class.java, "MISSING"))
        assertNull(RobustReflection.staticField(null, "CONST"))
    }

    private object Static {
        @JvmField
        val CONST: String = "static-value"
    }

    private open class Parent {
        private val inherited = "parent"
        private val shadow = "base"
        private fun message(n: Int) = "number $n"
    }

    private class Child : Parent() {
        private val shadow = "child"
    }

    @Test fun inheritedMembersAndOptionalProbes() {
        val target = Child()
        val result = me.kofua.qmhelper.hook.HookReporter.run("probe") {
            assertEquals("parent", RobustReflection.get(target, "inherited"))
            assertEquals("child", RobustReflection.get(target, "shadow"))
            assertEquals("number 4", RobustReflection.call(target, "message", 4))
            assertNull(RobustReflection.get(target, "optional"))
        }
        assertEquals(me.kofua.qmhelper.hook.HookStatus.SKIPPED, result.status)
        assertTrue(result.misses.isEmpty())
    }
}
