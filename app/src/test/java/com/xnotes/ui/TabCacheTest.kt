package com.xnotes.ui

import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class TabCacheTest {
    @Test fun onlyTwoRecentTabsAreRetainedAndEachModelTransfersOnce() {
        val discarded = ConcurrentLinkedQueue<Int>()
        runBlocking {
            val cache = TabCache<Int>(this) { discarded.add(it) }
            for (n in 1..3) cache.prepare("tab$n") { n }.join()
            assertNull(cache.take("tab1"))
            assertEquals(2, cache.take("tab2"))
            assertNull(cache.take("tab2"))
            cache.retain(emptySet())
            assertNull(cache.take("tab3"))
        }
        assertEquals(listOf(1, 3), discarded.sorted())
    }

    @Test fun lateReadCannotRepopulateClosedOrReplacedTab() {
        val discarded = ConcurrentLinkedQueue<Int>()
        runBlocking {
            val cache = TabCache<Int>(this) { discarded.add(it) }
            val started = CountDownLatch(1)
            val release = CountDownLatch(1)
            val old = cache.prepare("a") {
                started.countDown()
                release.await(5, TimeUnit.SECONDS)
                1
            }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            cache.retain(emptySet())
            val next = cache.prepare("a") { 2 }
            release.countDown()
            old.join()
            next.join()
            assertEquals(2, cache.take("a"))
        }
        assertEquals(listOf(1), discarded.toList())
    }

    @Test fun failedReadFallsBackAndCanRetry() = runBlocking {
        val cache = TabCache<Int>(this) { fail() }
        cache.prepare("a") { throw java.io.IOException() }.join()
        assertNull(cache.take("a"))
        cache.prepare("a") { 3 }.join()
        assertEquals(3, cache.take("a"))
    }
}
