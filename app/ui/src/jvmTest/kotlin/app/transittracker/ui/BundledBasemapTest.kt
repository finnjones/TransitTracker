package app.transittracker.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import app.transittracker.core.decodePolyline
import app.transittracker.model.LatLng
import app.transittracker.ui.feature.map.BaseKind
import app.transittracker.ui.feature.map.BasemapColors
import app.transittracker.ui.feature.map.BasemapStore
import app.transittracker.ui.feature.map.MapBox
import app.transittracker.ui.feature.map.MapCamera
import app.transittracker.ui.feature.map.MapPath
import app.transittracker.ui.feature.map.MapProjection
import app.transittracker.ui.feature.map.rasteriseBasemap
import app.transittracker.ui.feature.walk.WalkStreets
import app.transittracker.ui.res.Res
import kotlinx.coroutines.runBlocking
import kotlin.math.hypot
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The base map bundled with the app loads, and draws Sydney where Sydney is. */
class BundledBasemapTest {
    private val water = Color(0xFF0000FF)
    private val colors = BasemapColors(water, Color.Gray, Color.Gray, Color.White, Color.Red)

    @Test
    fun theBundledMapLoadsAndTheHarbourIsWater() {
        runBlocking { BasemapStore.load() }
        val map = assertNotNull(BasemapStore.state.value, "the bundled base map did not load")
        assertTrue(map.size > 50_000, "${map.size} features")
        for (kind in BaseKind.entries.filter { it != BaseKind.HOLE }) assertTrue(kind in map.kinds, "no $kind")

        fun isWater(at: LatLng): Boolean {
            // A 21 x 21 dot view at 10 m a dot, centred on the place: its middle pixel.
            val image = rasteriseBasemap(map, MapCamera(MapProjection.Sydney.project(at), 10.0), 21, 21, colors)
            return image.toPixelMap()[10, 10] == water
        }
        assertTrue(isWater(LatLng(-33.853, 151.217)), "Sydney Harbour, off the Opera House")
        assertTrue(isWater(LatLng(-33.835, 151.10)), "the Parramatta River")
        assertTrue(isWater(LatLng(-33.99, 151.20)), "Botany Bay")
        assertTrue(!isWater(LatLng(-33.8731, 151.2111)), "Hyde Park")
        assertEquals(false, isWater(LatLng(-33.8150, 151.0011)), "Parramatta")
    }

    @Test
    fun theBundledMapNamesItsStreets() {
        runBlocking { BasemapStore.load() }
        val map = assertNotNull(BasemapStore.state.value, "the bundled base map did not load")
        val named = (0 until map.size).count { map.nameOf(it) != null }
        assertTrue(named > 20_000, "$named named features")

        // Some local street called Roscoe Street runs within 300 m of Bondi.
        val p = MapProjection.Sydney.project(LatLng(-33.8895, 151.2735))
        val near = MapBox(p.x - 300, p.y - 300, p.x + 300, p.y + 300)
        val roscoe = (0 until map.size).filter { map.kinds[it] == BaseKind.LOCAL && map.nameOf(it) == "Roscoe Street" && map.meets(it, near) }
        assertTrue(
            roscoe.any { i ->
                (map.starts[i] until map.starts[i + 1]).any { k -> hypot(map.xs[k] - p.x, map.ys[k] - p.y) <= 300.0 }
            },
            "no Roscoe Street point within 300 m of Bondi",
        )

        val bytes = runBlocking { Res.readBytes(BasemapStore.FILE) }
        assertTrue(bytes.size <= 3_700_000, "${bytes.size} bytes")
    }

    /**
     * The 456 m walk from Central's bus stop to Bondi Beach in testdata/planner/live/trip-central-bondi-beach.json
     * (the last leg of the first journey, 29 coordinates).
     */
    private val bondiWalk = "r{ymE{_hz[XTDGDIBE@C@C@CT_@@GAULgI?G@EDIBGOMlCsEBGHEHKP[DETa@BM@M?GCE]S"

    @Test
    fun theRecordedWalkRunsAlongRoscoeStreet() {
        runBlocking { BasemapStore.load() }
        val map = assertNotNull(BasemapStore.state.value, "the bundled base map did not load")
        val path = MapPath(decodePolyline(bondiWalk).map { MapProjection.Sydney.project(it) })
        assertEquals(29, path.points.size)
        // TfNSW names that stretch (from the 17th point to the end) Roscoe Street itself.
        assertEquals("Roscoe Street", WalkStreets(map, path).along(path.cumulative[16], path.length))
    }
}
