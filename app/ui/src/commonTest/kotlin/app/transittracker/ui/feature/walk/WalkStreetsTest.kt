package app.transittracker.ui.feature.walk

import app.transittracker.ui.feature.map.MapPath
import app.transittracker.ui.feature.walk.WalkTestMaps.Street
import app.transittracker.ui.feature.walk.WalkTestMaps.gridMap
import app.transittracker.ui.feature.walk.WalkTestMaps.path
import app.transittracker.ui.feature.walk.WalkTestMaps.standardPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WalkStreetsTest {
    private fun streets(path: MapPath) = WalkStreets(gridMap, path)

    @Test
    fun aFootpathBesideAStreetTakesItsName() {
        assertEquals("Roscoe Street", streets(standardPath()).along(0.0, 200.0))
    }

    @Test
    fun aPathThroughAParkHasNoName() {
        assertNull(streets(standardPath(north = 60.0)).along(0.0, 280.0))
        assertNull(streets(path(-20.0 to -100.0, -200.0 to 80.0)).along(0.0, 250.0))
    }

    @Test
    fun crossingALocalStreetCountsOnlyWhenItIsTheStops() {
        val s = streets(standardPath())
        assertTrue(s.crossings().isEmpty())
        val crossings = s.crossings("Glenayr Ave")
        assertEquals(1, crossings.size)
        assertEquals("Glenayr Avenue", crossings[0].street)
        assertEquals(280.0, crossings[0].distance, 10.0)
    }

    @Test
    fun crossingAMainRoadAlwaysCounts() {
        val crossings = streets(standardPath(fromX = 20.0)).crossings()
        assertEquals(listOf("Campbell Parade"), crossings.map { it.street })
        assertEquals(20.0, crossings[0].distance, 3.0)
    }

    @Test
    fun walkingAlongAStreetIsNotCrossingIt() {
        val weave = path(-20.0 to -2.0, -60.0 to 2.0, -100.0 to -2.0, -140.0 to 2.0, -180.0 to -2.0, -220.0 to 2.0)
        assertTrue(streets(weave).crossings("Roscoe St").none { it.street == "Roscoe Street" })
    }

    @Test
    fun aDualCarriagewayIsOneCrossing() {
        val map = WalkTestMaps.basemap(
            listOf(
                Street("Anzac Parade", 'M', listOf(0.0 to -100.0, 0.0 to 100.0)),
                Street("Anzac Parade", 'M', listOf(12.0 to -100.0, 12.0 to 100.0)),
            ),
        )
        val crossings = WalkStreets(map, path(-30.0 to 0.0, 50.0 to 0.0)).crossings()
        assertEquals(listOf("Anzac Parade"), crossings.map { it.street })
        assertEquals(30.0, crossings[0].distance, 1.0) // the first line
    }

    @Test
    fun theStreetBehindYou() {
        assertEquals("Campbell Parade", streets(standardPath()).behindStart(not = "Roscoe Street"))
        assertNull(streets(standardPath(fromX = -320.0, toX = -20.0)).behindStart(not = "Roscoe Street"))
    }

    @Test
    fun aParallelLaneIsNotBehindYou() {
        // A lane 30 m north of the path, running beside it (drifting a little further away).
        val map = WalkTestMaps.basemap(
            listOf(
                Street("Roscoe Street", 'L', listOf(-400.0 to 0.0, 0.0 to 0.0)),
                Street("Mitchell Lane", 'L', listOf(0.0 to -38.0, -400.0 to -42.0)),
            ),
        )
        assertNull(WalkStreets(map, standardPath()).behindStart(not = "Roscoe Street"))
    }

    @Test
    fun noStreetsNoAnswers() {
        val water = WalkTestMaps.basemap(listOf(Street(null, 'W', listOf(0.0 to 0.0, 500.0 to 0.0, 500.0 to 500.0, 0.0 to 0.0))))
        val onWater = WalkStreets(water, standardPath())
        assertNull(onWater.along(0.0, 200.0))
        assertTrue(onWater.crossings("Glenayr Ave").isEmpty())
        assertNull(onWater.behindStart(null))
        // A path far outside the streets of the map.
        val away = WalkStreets(gridMap, path(50_000.0 to 50_000.0, 50_300.0 to 50_000.0))
        assertNull(away.along(0.0, 300.0))
        assertTrue(away.crossings("Glenayr Ave").isEmpty())
        assertNull(away.behindStart(null))
    }

    @Test
    fun shortForms() {
        assertEquals("Roscoe St", shortStreet("Roscoe Street"))
        assertEquals("Campbell Pde", shortStreet("Campbell Parade"))
        assertEquals("The Avenue", shortStreet("The Avenue"))
        assertEquals("Broadway", shortStreet("Broadway"))
        assertEquals("Bourke Street Mall", shortStreet("Bourke Street Mall"))
    }
}
