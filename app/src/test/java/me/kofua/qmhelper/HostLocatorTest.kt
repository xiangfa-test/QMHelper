package me.kofua.qmhelper

import me.kofua.qmhelper.hook.HookReporter
import me.kofua.qmhelper.hook.HookStatus
import me.kofua.qmhelper.host.ClassLocator
import me.kofua.qmhelper.host.HostLocator
import me.kofua.qmhelper.host.MethodLocator
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 宿主定位器：类/方法/字段解析 + 失败上报（锚点要能出现在结果里）。
 */
class HostLocatorTest {

    @Suppress("unused")
    private class Target {
        fun plain(): String = "x"
        fun withArgs(a: String, b: Int): String = a + b
        val field: String = "value"
    }

    private val locator = HostLocator(Target::class.java.classLoader)

    @Before
    fun setUp() = HookReporter.remember(emptyList())

    @After
    fun tearDown() = HookReporter.remember(emptyList())

    @Test
    fun `按类名定位成功`() {
        val clazz = locator.clazz(ClassLocator(Target::class.java.name, "测试类"))
        assertNotNull(clazz)
        assertEquals(Target::class.java, clazz)
    }

    @Test
    fun `类不存在时记录 TARGET_NOT_FOUND 且锚点可读`() {
        val result = HookReporter.run("Feature") {
            assertNull(locator.clazz(ClassLocator("com.example.NotThere", "缺失类")))
        }
        assertEquals(HookStatus.TARGET_NOT_FOUND, result.status)
        assertEquals("com.example.NotThere", result.locator)
    }

    @Test
    fun `按签名定位方法成功`() {
        val method = locator.method(
            MethodLocator(Target::class.java.name, "withArgs", listOf(String::class.java, "int")),
        )
        assertNotNull(method)
        assertEquals(2, method!!.parameterCount)
    }

    @Test
    fun `方法签名不符时记录 METHOD_NOT_FOUND 且带签名`() {
        val result = HookReporter.run("Feature") {
            assertNull(
                locator.method(
                    MethodLocator(Target::class.java.name, "withArgs", listOf(String::class.java)),
                ),
            )
        }
        assertEquals(HookStatus.METHOD_NOT_FOUND, result.status)
        assertTrue(result.locator.contains("withArgs"))
        assertTrue(result.locator.contains("java.lang.String"))
    }

    @Test
    fun `方法不存在时记录 METHOD_NOT_FOUND`() {
        val result = HookReporter.run("Feature") {
            assertNull(locator.method(MethodLocator(Target::class.java.name, "noSuchMethod")))
        }
        assertEquals(HookStatus.METHOD_NOT_FOUND, result.status)
    }

    @Test
    fun `字段存在与不存在`() {
        val owner = Target::class.java
        assertNotNull(locator.field(owner, "field"))

        val result = HookReporter.run("Feature") {
            assertNull(locator.field(owner, "missingField"))
        }
        assertEquals(HookStatus.FIELD_NOT_FOUND, result.status)
        assertTrue(result.locator.contains("missingField"))
    }

    @Test
    fun `locator 描述包含注释`() {
        val described = MethodLocator(
            Target::class.java.name,
            "withArgs",
            listOf(String::class.java),
            note = "说明文字",
        ).describe()
        assertTrue(described.contains("withArgs"))
        assertTrue(described.contains("说明文字"))
    }

    @Test fun annotatedLookupReportsOnlyTheDescriptiveAnchor() {
        val spec = MethodLocator(Target::class.java.name, "missing", listOf("int"), "optional label")
        val result = HookReporter.run("label") { assertNull(locator.method(spec)) }
        assertEquals(spec.describe(), result.misses.single().locator)
        assertEquals(HookStatus.METHOD_NOT_FOUND, result.status)
    }

    @Test fun missingMetadataAndConstructorStayDistinct() {
        val api = me.kofua.qmhelper.host.HostApi(Target::class.java.classLoader)
        val spec = me.kofua.qmhelper.data.Method(arrayOf("int")).apply { name = "missing" }
        val result = HookReporter.run("metadata") {
            assertNull(api.methodOf(Target::class.java, spec))
            assertTrue(!api.hookAfterConstructor(Target::class.java, arrayOf("int")) {})
        }
        assertEquals(2, result.misses.size)
        assertTrue(result.misses[0].locator.endsWith("#missing(int)"))
        assertTrue(result.misses[1].locator.endsWith("#<init>(int)"))
    }
}
