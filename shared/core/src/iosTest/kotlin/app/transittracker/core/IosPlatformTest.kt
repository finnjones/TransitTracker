@file:OptIn(ExperimentalForeignApi::class)

package app.transittracker.core

import app.cash.sqldelight.driver.native.NativeSqliteDriver
import app.transittracker.model.DepartureQuery
import app.transittracker.model.Mode
import app.transittracker.timetable.PackContent
import app.transittracker.timetable.PackMeta
import app.transittracker.timetable.PackRoute
import app.transittracker.timetable.PackService
import app.transittracker.timetable.PackStop
import app.transittracker.timetable.PackTrip
import app.transittracker.timetable.PackWriter
import app.transittracker.timetable.Pattern
import app.transittracker.timetable.TimeProfile
import co.touchlab.sqliter.DatabaseConfiguration
import co.touchlab.sqliter.JournalMode
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.runBlocking
import platform.Foundation.NSData
import platform.Foundation.NSFileManager
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import platform.Foundation.create
import platform.posix.memcpy
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The iOS platform glue the core runs on (the twin of the Android `AndroidPlatformTest`), on the simulator. */
class IosPlatformTest {
    private val fm = NSFileManager.defaultManager
    private val dir: String = "${NSTemporaryDirectory().trimEnd('/')}/tt-ios-core-${NSUUID().UUIDString}".also {
        fm.createDirectoryAtPath(it, true, null, null)
    }

    @AfterTest
    fun cleanUp() {
        fm.removeItemAtPath(dir, null)
    }

    @Test
    fun keyValueStorePersistsAcrossInstances() = runBlocking {
        val file = "$dir/kv/store.json"
        val kv = IosFileKeyValueStore(file)
        assertNull(kv.get("a"))
        kv.put("a", "1")
        kv.put("b", "two words = and: colons \"quoted\" \\ é 🚆\nnext line")
        kv.put("a", null)
        val again = IosFileKeyValueStore(file)
        assertNull(again.get("a"))
        assertEquals("two words = and: colons \"quoted\" \\ é 🚆\nnext line", again.get("b"))
        // Only the store file is left behind (Foundation renames its temp file over it).
        assertEquals(listOf("store.json"), list("$dir/kv"))
    }

    @Test
    fun splitStoreRoutesKeys() = runBlocking {
        val backedUp = IosFileKeyValueStore("$dir/backup.json")
        val local = IosFileKeyValueStore("$dir/local.json")
        val kv = SplitKeyValueStore(backedUp, local) { it.startsWith("ui.") }
        kv.put("ui.theme", "DAY")
        kv.put(KvKeys.DEVICE_TOKEN, "secret")
        assertEquals("DAY", kv.get("ui.theme"))
        assertEquals("secret", kv.get(KvKeys.DEVICE_TOKEN))
        assertEquals("DAY", backedUp.get("ui.theme"))
        assertNull(backedUp.get(KvKeys.DEVICE_TOKEN))
        assertFalse(read("$dir/backup.json").decodeToString().contains("secret"))
    }

    @Test
    fun fileStoreReplacesAtomicallyAndDeletes() = runBlocking {
        val root = "$dir/packs"
        val store = IosFileStore(root)
        val first = store.writeTemp(byteArrayOf(1, 2, 3))
        assertTrue(fm.fileExistsAtPath(first))
        val path = store.replace(first, "syd.sqlite")
        assertEquals(store.resolve("syd.sqlite"), path)
        assertFalse(fm.fileExistsAtPath(first))
        assertContentEquals(byteArrayOf(1, 2, 3), read(path))
        val second = store.writeTemp(byteArrayOf(4, 5))
        store.replace(second, "syd.sqlite")
        assertContentEquals(byteArrayOf(4, 5), read(path))
        assertTrue(store.exists("syd.sqlite"))
        val temp = store.writeTemp(byteArrayOf(9))
        store.delete(temp)
        assertFalse(fm.fileExistsAtPath(temp))
        store.delete("syd.sqlite")
        assertFalse(store.exists("syd.sqlite"))
        store.delete("never-there.sqlite")
        // Packs are downloaded again rather than restored from a backup.
        assertTrue(isExcludedFromBackup(root))
    }

    @Test
    fun fileStoreWritesAnEmptyFile() = runBlocking {
        val store = IosFileStore("$dir/packs")
        val path = store.replace(store.writeTemp(ByteArray(0)), "empty")
        assertContentEquals(ByteArray(0), read(path))
    }

    @Test
    fun excludeFromBackupMarksADirectory() {
        val sub = "$dir/no_backup"
        fm.createDirectoryAtPath(sub, true, null, null)
        assertFalse(isExcludedFromBackup(sub))
        excludeFromBackup(sub)
        assertTrue(isExcludedFromBackup(sub))
    }

    @Test
    fun zstdFrameWithContentSize() {
        assertContentEquals(pattern(), IosZstdDecompressor.decompress(hex(SIZED)))
    }

    @Test
    fun zstdStreamedFrameWithoutContentSize() {
        assertContentEquals(pattern(), IosZstdDecompressor.decompress(hex(STREAMED)))
    }

    @Test
    fun zstdConcatenatedFrames() {
        val expected = pattern() + "second frame ".repeat(10).encodeToByteArray()
        assertContentEquals(expected, IosZstdDecompressor.decompress(hex(STREAMED) + hex(SMALL)))
    }

    @Test
    fun zstdRejectsTruncatedAndCorruptInput() {
        val whole = hex(STREAMED)
        assertFailsWith<IllegalStateException> { IosZstdDecompressor.decompress(whole.copyOf(whole.size - 8)) }
        assertFailsWith<IllegalStateException> { IosZstdDecompressor.decompress("not zstd at all".encodeToByteArray()) }
        assertContentEquals(ByteArray(0), IosZstdDecompressor.decompress(ByteArray(0)))
    }

    @Test
    fun networkStatusRules() {
        assertTrue(IosNetworkStatus.isUnmetered(satisfied = true, expensive = false, constrained = false))
        assertFalse(IosNetworkStatus.isUnmetered(satisfied = true, expensive = true, constrained = false))
        assertFalse(IosNetworkStatus.isUnmetered(satisfied = true, expensive = false, constrained = true))
        assertFalse(IosNetworkStatus.isUnmetered(satisfied = false, expensive = false, constrained = false))
        // A real monitor starts and stops; its first answer comes asynchronously.
        val status = IosNetworkStatus()
        status.isUnmetered()
        status.stop()
    }

    @Test
    fun openerReadsAPackFromTheFileStore() = runBlocking {
        val store = IosFileStore("$dir/packs")
        val source = "$dir/built"
        fm.createDirectoryAtPath(source, true, null, null)
        val driver = NativeSqliteDriver(
            DatabaseConfiguration(
                name = "built.sqlite",
                version = 1,
                create = {},
                journalMode = JournalMode.DELETE,
                extendedConfig = DatabaseConfiguration.Extended(basePath = source),
            ),
        )
        try {
            PackWriter.write(driver, content())
            driver.execute(null, "VACUUM", 0)
        } finally {
            driver.close()
        }
        val path = store.replace(store.writeTemp(read("$source/built.sqlite")), "test.sqlite")
        val bytes = read(path)
        val tt = IosTimetableOpener.open(path)
        try {
            assertEquals("v9", tt.version)
            val deps = tt.departures(DepartureQuery(setOf("A"), setOf("B"), "20261111", 0, 30 * 3600))
            assertEquals(listOf("T1"), deps.map { it.tripId })
        } finally {
            tt.close()
        }
        assertContentEquals(bytes, read(path))
        assertEquals(listOf("test.sqlite", "tmp"), list("$dir/packs"))
    }

    @Test
    fun httpClientUsesTheDarwinEngine() {
        val client = iosHttpClient()
        try {
            assertTrue(client.engine::class.simpleName.orEmpty().contains("Darwin"), "${client.engine::class.simpleName}")
        } finally {
            client.close()
        }
    }

    private fun list(path: String): List<String> =
        fm.contentsOfDirectoryAtPath(path, null).orEmpty().map { it as String }.sorted()

    private fun read(path: String): ByteArray {
        val data = NSData.create(contentsOfFile = path) ?: error("No file at $path")
        val out = ByteArray(data.length.toInt())
        if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
        return out
    }

    private fun pattern() = ByteArray(200_000) { (it % 251).toByte() }

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private fun content() = PackContent(
        meta = mapOf(PackMeta.NAME to "test", PackMeta.VERSION to "v9"),
        stops = listOf(
            PackStop(1, "A", null, "Alpha", -33.88, 151.20, null, 0, setOf(Mode.TRAIN), 0),
            PackStop(2, "B", null, "Beta", -33.87, 151.21, null, 0, setOf(Mode.TRAIN), 0),
        ),
        routes = listOf(PackRoute(1, "R1", "A1", "T1", "Train line", 2, Mode.TRAIN, null, null, 1)),
        patterns = listOf(Pattern(1, 1, intArrayOf(1, 2))),
        profiles = listOf(TimeProfile(1, intArrayOf(0, 600), intArrayOf(0, 600))),
        services = listOf(PackService(1, "WD", "20261109", BooleanArray(7) { it < 5 })),
        trips = listOf(PackTrip(1, "T1", 1, 1, 8 * 3600, 1, "Beta", 0, null)),
        transfers = emptyList(),
        shapes = emptyList(),
    )

    private companion object {
        // Made with the zstd 1.5.7 CLI from 200,000 bytes of (i % 251): `zstd -19 -c data.bin`
        // records the content size; `cat data.bin | zstd -19 -c` streams and does not.
        const val BODY =
            "2c0800b40f000102030405060708090a0b0c0d0e0f101112131415161718191a1b1c1d1e1f202122232425262728292a2b2c2d2e2f" +
                "303132333435363738393a3b3c3d3e3f404142434445464748494a4b4c4d4e4f505152535455565758595a5b5c5d5e5f" +
                "606162636465666768696a6b6c6d6e6f707172737475767778797a7b7c7d7e7f808182838485868788898a8b8c8d8e8f" +
                "909192939495969798999a9b9c9d9e9fa0a1a2a3a4a5a6a7a8a9aaabacadaeafb0b1b2b3b4b5b6b7b8b9babbbcbdbebf" +
                "c0c1c2c3c4c5c6c7c8c9cacbcccdcecfd0d1d2d3d4d5d6d7d8d9dadbdcdddedfe0e1e2e3e4e5e6e7e8e9eaebecedeeef" +
                "f0f1f2f3f4f5f6f7f8f9fa01007b817f7f6ea45500000001003d0dd1ffb906027fd22ed4"
        const val SIZED = "28b52ffda4400d0300$BODY"
        const val STREAMED = "28b52ffd0468$BODY"

        // "second frame " x 10, `zstd -c`.
        const val SMALL = "28b52ffd2482a50000687365636f6e64206672616d6520010012d2f905b2410c5a"
    }
}
