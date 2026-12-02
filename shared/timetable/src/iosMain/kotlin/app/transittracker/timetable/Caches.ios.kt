package app.transittracker.timetable

import platform.Foundation.NSLock

internal actual fun <K : Any, V : Any> concurrentLruCache(maxSize: Int): ConcurrentCache<K, V> = IosLruCache(maxSize)

/**
 * The iOS twin of the JVM and Android LRU caches. Kotlin/Native's [LinkedHashMap] keeps insertion
 * order only, so a hit moves its entry to the end by removing and re-adding it; the first entry
 * is then the least recently used.
 */
private class IosLruCache<K : Any, V : Any>(private val maxSize: Int) : ConcurrentCache<K, V> {
    private val lock = NSLock()
    private val map = LinkedHashMap<K, V>()

    override fun getOrPut(key: K, compute: () -> V): V {
        locked { map.remove(key)?.also { map[key] = it } }?.let { return it }
        val value = compute()
        return locked {
            val existing = map.remove(key)
            val kept = existing ?: value
            map[key] = kept
            while (map.size > maxSize) map.remove(map.keys.first())
            kept
        }
    }

    override fun clear() = locked { map.clear() }

    private inline fun <T> locked(block: () -> T): T {
        lock.lock()
        try {
            return block()
        } finally {
            lock.unlock()
        }
    }
}
