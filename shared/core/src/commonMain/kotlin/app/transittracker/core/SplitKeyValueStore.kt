package app.transittracker.core

/**
 * A [KeyValueStore] over two stores: keys for which [toFirst] is true go to [first], all others
 * to [second]. The Android app keeps display settings, trips and places in a file that may be
 * backed up and everything else (the device token above all) in one that never is.
 */
class SplitKeyValueStore(
    private val first: KeyValueStore,
    private val second: KeyValueStore,
    private val toFirst: (String) -> Boolean,
) : KeyValueStore {
    override suspend fun get(key: String): String? = (if (toFirst(key)) first else second).get(key)

    override suspend fun put(key: String, value: String?) = (if (toFirst(key)) first else second).put(key, value)
}
