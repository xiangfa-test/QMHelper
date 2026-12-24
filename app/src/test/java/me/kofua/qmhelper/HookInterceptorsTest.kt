package me.kofua.qmhelper

import io.github.libxposed.api.XposedInterface
import me.kofua.qmhelper.utils.afterInterceptor
import me.kofua.qmhelper.utils.beforeInterceptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Test
import java.lang.reflect.Executable

class HookInterceptorsTest {
    @org.junit.Test fun rateLimitSeparatesSourcesAndExpiresIndividually() {
        val limit = me.kofua.qmhelper.utils.CallbackLimit()
        check(limit.accept("a", 0))
        check(!limit.accept("a", 1))
        for (key in listOf("b", "c", "d")) check(limit.accept(key, 2))
        check(!limit.accept("e", 3))
        check(limit.accept("a", 30_000_000_000L))
        check(!limit.accept("b", 30_000_000_001L))
        check(limit.accept("b", 30_000_000_002L))
    }

    @Test
    fun callbacksWithoutArgumentAccessAvoidCopies() {
        val chain = TestChain { it.single() }
        assertEquals("original", beforeInterceptor {}.intercept(chain))
        assertEquals("original", afterInterceptor {}.intercept(chain))
        assertEquals(0, chain.argumentReads)
        assertEquals(2, chain.proceedCalls)
    }

    @Test
    fun beforeHookForwardsEditedArguments() {
        val chain = TestChain { it.single() }
        val interceptor = beforeInterceptor { it.args[0] = "edited" }

        assertEquals("edited", interceptor.intercept(chain))
        assertEquals(listOf("original"), chain.args)
        assertEquals(1, chain.proceedCalls)
    }

    @Test
    fun beforeHookCanShortCircuitWithNull() {
        val chain = TestChain { error("Host call should be skipped") }

        assertNull(beforeInterceptor { it.result = null }.intercept(chain))
        assertEquals(0, chain.proceedCalls)
    }

    @Test
    fun afterHookReadsAndReplacesTheDelegatedValue() {
        val chain = TestChain { "response" }
        val interceptor = afterInterceptor { call ->
            assertEquals("response", call.result)
            assertEquals(1, chain.proceedCalls)
            call.result = null
        }

        assertNull(interceptor.intercept(chain))
        assertEquals(1, chain.proceedCalls)
    }

    @Test
    fun afterHookPassesThroughTheOriginalValue() {
        val original = Any()
        val chain = TestChain { original }

        assertSame(original, afterInterceptor {}.intercept(chain))
        assertEquals(1, chain.proceedCalls)
    }

    @Test
    fun downstreamFailurePropagatesWithoutCallingTheAfterCallback() {
        val original = IllegalStateException("Host failure")
        val chain = TestChain { throw original }

        val thrown = assertThrows(IllegalStateException::class.java) {
            afterInterceptor { error("After hook should not run") }.intercept(chain)
        }

        assertSame(original, thrown)
        assertEquals(1, chain.proceedCalls)
    }

    @Test fun callbackFailuresDoNotReplayHostOrCommitEdits() {
        val chain = TestChain { it.single() }
        assertEquals("original", beforeInterceptor {
            it.args[0] = "bad"
            it.result = "bad"
            error("callback")
        }.intercept(chain))
        assertEquals("original", afterInterceptor {
            it.result = "bad"
            error("callback")
        }.intercept(chain))
        assertEquals(2, chain.proceedCalls)
    }

    @Test fun failedCrashWriteStillDelegatesOnceAndStackOmitsMessages() {
        val crash = IllegalStateException("private-query", IllegalArgumentException("private-account"))
        val report = me.kofua.qmhelper.utils.CrashReport.stack(crash)
        assertEquals(false, report.contains("private-"))
        assertEquals(true, report.contains("IllegalArgumentException"))
        val errors = mutableListOf<Throwable>()
        val handler = me.kofua.qmhelper.utils.CrashReport.forwarding({ _, error -> errors.add(error) }) { error("disk") }
        handler.uncaughtException(Thread.currentThread(), crash)
        assertEquals(listOf<Throwable>(crash), errors)
    }

    private class TestChain(private val downstream: (Array<out Any?>) -> Any?) : XposedInterface.Chain {
        private val initialArgs = listOf("original")
        var proceedCalls = 0
            private set

        override fun getExecutable(): Executable = Any::class.java.getDeclaredConstructor()
        override fun getThisObject(): Any? = null
        var argumentReads = 0
        override fun getArgs(): List<Any?> = initialArgs.also { argumentReads++ }
        override fun getArg(index: Int): Any? = initialArgs[index]

        override fun proceed(): Any? = proceed(initialArgs.toTypedArray())
        override fun proceed(args: Array<out Any?>): Any? {
            proceedCalls++
            return downstream(args)
        }

        override fun proceedWith(thisObject: Any): Any? = error("Receiver must be preserved")
        override fun proceedWith(thisObject: Any, args: Array<out Any?>): Any? = error("Receiver must be preserved")
    }
}
