package io.github.ih8legal.chillcabin.hooks

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger

class OnceTest {
    @Test fun computesOnce() {
        val o = Once<String>(); val n = AtomicInteger()
        assertNull(o.valueOrNull)
        assertEquals("a", o.get { n.incrementAndGet(); "a" })
        assertEquals("a", o.get { n.incrementAndGet(); "b" })
        assertEquals(1, n.get()); assertEquals("a", o.valueOrNull)
    }

    @Test fun concurrentCallersShareOneCompute() {
        val o = Once<Int>(); val n = AtomicInteger(); val go = CountDownLatch(1)
        val results = IntArray(8)
        val threads = (0 until 8).map { i ->
            Thread { go.await(); results[i] = o.get { Thread.sleep(50); n.incrementAndGet() } }.apply { start() }
        }
        go.countDown(); threads.forEach { it.join() }
        assertEquals(1, n.get())
        assertTrue(results.all { it == 1 })
    }

    @Test fun failureIsNotRemembered() {
        val o = Once<String>()
        try { o.get { throw IllegalStateException("x") }; fail() } catch (_: IllegalStateException) {}
        assertEquals("ok", o.get { "ok" })
    }

    @Test fun throttledRereadsOnlyAfterInterval() {
        var now = 0L; var reads = 0
        val t = Throttled(5_000L, { now }) { ++reads }
        assertEquals(1, t.value()); now = 4_999; assertEquals(1, t.value())
        now = 5_000; assertEquals(2, t.value()); assertEquals(2, reads)
    }

    @Test fun throttledReadFailureKeepsOldValue() {
        var now = 0L; var fail = false
        val t = Throttled(10L, { now }) { if (fail) error("x") else 7 }
        assertEquals(7, t.value()); fail = true; now = 100
        assertEquals(7, t.value())
    }

    @Test fun throttledIsSafeAcrossThreads() {
        // Shared by several GL threads: concurrent first callers must not race the read.
        val reads = AtomicInteger(); val go = CountDownLatch(1)
        val t = Throttled(60_000L, { 0L }) { Thread.sleep(100); reads.incrementAndGet() }
        val out = arrayOfNulls<Int>(8)
        val threads = (0 until 8).map { i -> Thread { go.await(); out[i] = t.value() }.apply { start() } }
        go.countDown(); threads.forEach { it.join() }
        assertEquals(1, reads.get())
        assertTrue(out.all { it == 1 })
    }

    @Test fun dexApksKeepsBaseAndDexSplits() {
        val sel = DexApks.select(listOf("/a/base.apk", "/a/split_config.en.apk", "/a/split_feature.apk", "/a/base.apk")) {
            it.endsWith("feature.apk")
        }
        assertEquals(listOf("/a/base.apk", "/a/split_feature.apk"), sel)
    }

    @Test fun dexApksKeepsUnreadable() {
        // If a split cannot be inspected, pass it on: the resolver records the failure and skips caching.
        val sel = DexApks.select(listOf("/a/base.apk", "/a/odd.apk")) { if (it.endsWith("odd.apk")) error("io") else true }
        assertEquals(listOf("/a/base.apk", "/a/odd.apk"), sel)
    }
}
