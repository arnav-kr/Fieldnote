package dev.fieldnote

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import org.junit.Assert.*
import org.junit.Test

class BoundedCallTest {
    @Test
    fun timedOutJobStopsStreamingIntoTheChat() {
        val out = StringBuffer()
        val release = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val result = boundedCall<String>(200, { out.append(it) }) { emit ->
            emit("early ")
            runCatching { release.await(5, TimeUnit.SECONDS) }
            emit("late")
            finished.countDown()
            "done"
        }
        assertNull(result)
        release.countDown()
        finished.await(5, TimeUnit.SECONDS)
        assertEquals("early ", out.toString())
    }
}
