package app.transittracker.timetable

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals

/** The iOS LRU cache behind [concurrentLruCache]. */
class IosCachesTest {
    @Test
    fun evictsTheLeastRecentlyUsedEntry() {
        val cache = concurrentLruCache<Int, String>(2)
        var computed = 0
        fun get(k: Int) = cache.getOrPut(k) { computed++; "v$k" }
        get(1)
        get(2)
        get(1) // 1 is now more recent than 2
        get(3) // evicts 2
        assertEquals(3, computed)
        get(1)
        assertEquals(3, computed)
        get(2)
        assertEquals(4, computed)
    }

    @Test
    fun clearEmptiesTheCache() {
        val cache = concurrentLruCache<Int, Int>(4)
        cache.getOrPut(1) { 1 }
        cache.clear()
        assertEquals(2, cache.getOrPut(1) { 2 })
    }

    @Test
    fun concurrentCallersAgreeOnOneValue() = runBlocking {
        val cache = concurrentLruCache<Int, Any>(16)
        val values = (1..200).map { i ->
            async(Dispatchers.Default) { cache.getOrPut(i % 8) { Any() } }
        }.awaitAll()
        // Every caller for a key ends up with the same instance (first one stored wins).
        (0 until 8).forEach { k ->
            assertEquals(1, values.filterIndexed { index, _ -> (index + 1) % 8 == k }.toSet().size)
        }
    }
}
