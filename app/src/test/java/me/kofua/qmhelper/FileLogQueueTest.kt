package me.kofua.qmhelper

import me.kofua.qmhelper.utils.fileLogQueue
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

class FileLogQueueTest {
    @Test fun overloadCountsOnlyEvictedRecordsAndKeepsNewest() {
        val lost = AtomicLong()
        val queue = fileLogQueue<Int>(lost)
        repeat(128) { assertTrue(queue.trySend(it).isSuccess) }
        assertEquals(0L, lost.get())
        repeat(40) { assertTrue(queue.trySend(128 + it).isSuccess) }
        assertEquals(40L, lost.getAndSet(0))
        for (i in 40 until 168) assertEquals(i, queue.tryReceive().getOrThrow())
        assertTrue(queue.tryReceive().isFailure)
        assertEquals(0L, lost.get())
    }
}
