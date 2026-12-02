@file:OptIn(ExperimentalForeignApi::class)

package app.transittracker.timetable

import app.cash.sqldelight.driver.native.NativeSqliteDriver
import app.transittracker.model.DepartureQuery
import app.transittracker.model.LatLng
import app.transittracker.model.Mode
import co.touchlab.sqliter.DatabaseConfiguration
import co.touchlab.sqliter.JournalMode
import co.touchlab.sqliter.SynchronousFlag
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import platform.Foundation.NSData
import platform.Foundation.NSDate
import platform.Foundation.NSFileManager
import platform.Foundation.NSFileModificationDate
import platform.Foundation.NSTemporaryDirectory
import platform.Foundation.NSUUID
import platform.Foundation.create
import platform.Foundation.timeIntervalSince1970
import platform.posix.memcpy
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The iOS pack opener over the system SQLite (the twin of the Android `AndroidTimetablesTest`):
 * a pack written the way the pipeline writes it (PackWriter + VACUUM, here through SQLDelight's
 * native driver) is opened with [IosTimetables.open], queried (also from several threads at
 * once), and must be byte for byte unchanged afterwards, with no journal or other side files
 * next to it.
 */
class IosTimetablesTest {
    private val fm = NSFileManager.defaultManager
    private val dir: String = "${NSTemporaryDirectory().trimEnd('/')}/tt-ios-pack-${NSUUID().UUIDString}".also {
        fm.createDirectoryAtPath(it, true, null, null)
    }
    private val opened = ArrayList<TimetablePack>()

    @AfterTest
    fun cleanUp() {
        opened.forEach { runCatching { it.close() } }
        fm.removeItemAtPath(dir, null)
    }

    @Test
    fun readerQueriesWork() {
        val tt = open()
        assertEquals("v1", tt.version)
        assertEquals("test", tt.name)
        val deps = tt.departures(DepartureQuery(setOf("X"), setOf("Z"), "20261111", 0, 30 * 3600))
        assertEquals(listOf("T1", "T3", "T2"), deps.map { it.tripId })
        assertEquals("X1", deps.first().originStopId)
        assertEquals(8 * 3600, deps.first().departureSecs)
        // Typed arguments: a route filter (text), a time window (integers) and a limit.
        val metro = tt.departures(DepartureQuery(setOf("X"), setOf("Z"), "20261111", 0, 30 * 3600, routeIds = setOf("R2")))
        assertEquals(listOf("T3"), metro.map { it.tripId })
        val window = tt.departures(DepartureQuery(setOf("X"), setOf("Z"), "20261111", 8 * 3600 + 1800, 9 * 3600 + 1800))
        assertEquals(listOf("T2"), window.map { it.tripId })

        val t1 = assertNotNull(tt.trip("T1"))
        assertEquals("SH1", t1.shapeId)
        assertEquals(listOf("X1", "Y", "Z"), t1.stopTimes.map { it.stopId })
        assertNull(tt.trip("missing"))
        assertEquals(setOf(Mode.TRAIN, Mode.METRO), tt.stop("X")?.modes)
        assertEquals(listOf("X", "X1", "X2"), tt.searchStops("xavier").map { it.id })
        assertEquals(listOf("R1", "R2"), tt.routes().map { it.id })
        assertEquals(3, tt.shape("SH1")?.size)
        assertEquals(180, tt.transfers("X1").single().minTransferSecs)
        assertEquals(listOf("X", "X1", "X2"), tt.stopsNear(LatLng(-33.88, 151.20), 100.0).map { it.id })
    }

    @Test
    fun concurrentQueriesFromManyThreads() = runBlocking {
        val tt = open()
        val results = (1..64).map { i ->
            async(Dispatchers.Default) {
                if (i % 2 == 0) {
                    tt.departures(DepartureQuery(setOf("X"), setOf("Z"), "20261111", 0, 30 * 3600)).map { it.tripId }
                } else {
                    tt.trip("T${i % 3 + 1}")!!.stopTimes.map { it.stopId }
                }
            }
        }.awaitAll()
        results.forEachIndexed { index, r ->
            val i = index + 1
            if (i % 2 == 0) assertEquals(listOf("T1", "T3", "T2"), r) else assertEquals(3, r.size)
        }
    }

    @Test
    fun theFileIsNeverModified() {
        val path = write()
        val before = read(path)
        val modified = modificationDate(path)
        val tt = IosTimetables.open(path)
        tt.departures(DepartureQuery(setOf("X"), setOf("Z"), "20261111", 0, 30 * 3600))
        tt.trip("T1")
        tt.searchStops("platform")
        tt.close()
        assertContentEquals(before, read(path))
        assertEquals(modified, modificationDate(path))
        assertEquals(listOf("pack.sqlite"), list(dir))
    }

    @Test
    fun writesAreRefused() {
        val driver = IosReadOnlySqliteDriver(write())
        try {
            assertFailsWith<UnsupportedOperationException> { driver.execute(null, "DELETE FROM meta", 0) }
            assertFailsWith<UnsupportedOperationException> { driver.newTransaction() }
        } finally {
            driver.close()
        }
    }

    @Test
    fun sqliteItselfRefusesWritesThroughAQuery() {
        // Even a write smuggled through executeQuery fails: the connection is read-only.
        val path = write()
        val before = read(path)
        val driver = IosReadOnlySqliteDriver(path)
        try {
            assertFailsWith<IllegalStateException> {
                driver.executeQuery(null, "DELETE FROM meta", { cursor -> cursor.next() }, 0)
            }
        } finally {
            driver.close()
        }
        assertContentEquals(before, read(path))
    }

    @Test
    fun missingFileFailsAtOpen() {
        assertFailsWith<IllegalArgumentException> { IosTimetables.open("$dir/none.sqlite") }
        assertTrue(list(dir).isEmpty())
    }

    @Test
    fun aClosedDriverRefusesQueries() {
        val driver = IosReadOnlySqliteDriver(write())
        driver.verify()
        driver.close()
        assertFailsWith<IllegalStateException> {
            driver.executeQuery(null, "SELECT 1", { cursor -> cursor.next() }, 0)
        }
    }

    private fun open(): TimetablePack = IosTimetables.open(write()).also { opened += it }

    /** Writes the test pack to `<dir>/pack.sqlite` as `JvmTimetables.write` does it, and returns its path. */
    private fun write(): String {
        val driver = NativeSqliteDriver(
            DatabaseConfiguration(
                name = "pack.sqlite",
                version = 1,
                create = {},
                journalMode = JournalMode.DELETE,
                extendedConfig = DatabaseConfiguration.Extended(
                    basePath = dir,
                    pageSize = 4096,
                    synchronousFlag = SynchronousFlag.OFF,
                ),
            ),
        )
        try {
            PackWriter.write(driver, content())
            driver.execute(null, "VACUUM", 0)
        } finally {
            driver.close()
        }
        return "$dir/pack.sqlite"
    }

    private fun list(path: String): List<String> =
        fm.contentsOfDirectoryAtPath(path, null).orEmpty().map { it as String }.sorted()

    private fun read(path: String): ByteArray {
        val data = NSData.create(contentsOfFile = path) ?: error("No file at $path")
        val out = ByteArray(data.length.toInt())
        if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), data.bytes, data.length) }
        return out
    }

    private fun modificationDate(path: String): Double =
        (fm.attributesOfItemAtPath(path, null)?.get(NSFileModificationDate) as NSDate).timeIntervalSince1970

    private fun content(): PackContent {
        val weekdays = BooleanArray(14) { it % 7 < 5 }
        val stops = listOf(
            PackStop(10, "X", null, "Xavier Station", -33.88, 151.20, null, 1, setOf(Mode.TRAIN, Mode.METRO), 1),
            PackStop(11, "X1", 10, "Xavier Station Platform 1", -33.8801, 151.2001, "1", 0, setOf(Mode.TRAIN), 1),
            PackStop(12, "X2", 10, "Xavier Station Platform 2", -33.8802, 151.2002, "2", 0, setOf(Mode.METRO), 1),
            PackStop(20, "Y", null, "Yarra Street", -33.87, 151.21, null, 0, setOf(Mode.TRAIN, Mode.METRO), 0),
            PackStop(30, "Z", null, "Zetland", -33.86, 151.22, null, 0, setOf(Mode.TRAIN, Mode.METRO), 2),
        )
        val routes = listOf(
            PackRoute(1, "R1", "A1", "T1", "Train line", 2, Mode.TRAIN, "F99D1C", "000000", 1),
            PackRoute(2, "R2", "A2", "M1", "Metro line", 401, Mode.METRO, null, null, 2),
        )
        val patterns = listOf(
            Pattern(1, 1, intArrayOf(11, 20, 30)),
            Pattern(2, 2, intArrayOf(12, 20, 30), intArrayOf(10, 20, 30), intArrayOf(0, 0, 0), intArrayOf(0, 1, 0)),
        )
        val trips = listOf(
            PackTrip(1, "T1", 1, 1, 8 * 3600, 1, "Zetland", 0, 1, wheelchair = 1),
            PackTrip(2, "T2", 1, 1, 9 * 3600, 1, "Zetland", 0, 1),
            PackTrip(3, "T3", 2, 1, 8 * 3600 + 60, 1, "Zetland", 0, null),
        )
        val shape = listOf(LatLng(-33.8801, 151.2001), LatLng(-33.87, 151.21), LatLng(-33.86, 151.22))
        return PackContent(
            meta = mapOf(PackMeta.NAME to "test", PackMeta.VERSION to "v1"),
            stops = stops,
            routes = routes,
            patterns = patterns,
            profiles = listOf(TimeProfile(1, intArrayOf(0, 300, 600), intArrayOf(0, 330, 600))),
            services = listOf(PackService(1, "WD", "20261109", weekdays)),
            trips = trips,
            transfers = listOf(PackTransfer(11, 12, 2, 180)),
            shapes = listOf(PackShape(1, "SH1", Polyline.encode(shape))),
        )
    }
}
