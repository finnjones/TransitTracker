package app.transittracker.ui.feature.walk

import app.transittracker.model.LatLng
import app.transittracker.model.LegPoint
import app.transittracker.ui.platform.FakePlatformServices
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** OPEN IN MAPS: the link carries the stop's position and nothing of the phone's. */
class WalkLinksTest {
    private val stop = LatLng(-33.888744, 151.270553)

    @Test
    fun google() {
        assertEquals(
            "https://www.google.com/maps/dir/?api=1&destination=-33.888744,151.270553&travelmode=walking",
            walkingDirectionsUrl(stop, apple = false),
        )
    }

    @Test
    fun apple() {
        assertEquals(
            "https://maps.apple.com/directions?destination=-33.888744,151.270553&mode=walking",
            walkingDirectionsUrl(stop, apple = true),
        )
    }

    @Test
    fun sixDecimalsNoExponent() {
        assertEquals(
            "https://www.google.com/maps/dir/?api=1&destination=-33.900000,151.000000&travelmode=walking",
            walkingDirectionsUrl(LatLng(-33.9, 151.0000001), apple = false),
        )
        // Small and negative values keep their sign and leading zeros.
        assertEquals(
            "https://www.google.com/maps/dir/?api=1&destination=-0.000050,0.000001&travelmode=walking",
            walkingDirectionsUrl(LatLng(-0.00005, 0.000001), apple = false),
        )
    }

    @Test
    fun theButtonOpensTheStopNotThePhone() {
        val plan = assertNotNull(walkPlan(WalkSamples.toStop, null))
        val platform = FakePlatformServices(location = LatLng(-33.0, 151.0))
        openInMaps(plan, platform)
        assertEquals(listOf(walkingDirectionsUrl(plan.to, false)), platform.openedUrls)
        assertFalse(platform.openedUrls.single().contains("-33.0"))
    }

    @Test
    fun onlyAWalkToAStopOpensInMaps() {
        assertTrue(opensInMaps(WalkSamples.toStop))
        // The last walk of a journey, to a saved place or WHERE I AM: no stop, no link.
        val toAPlace = WalkSamples.toStop.copy(to = LegPoint("Home", LatLng(-33.89, 151.27), scheduledMs = 0))
        assertFalse(opensInMaps(toAPlace))
    }

    @Test
    fun appleMapsOnAnIphone() {
        val plan = assertNotNull(walkPlan(WalkSamples.toStop, null))
        val platform = FakePlatformServices(usesAppleMaps = true)
        openInMaps(plan, platform)
        assertEquals(listOf(walkingDirectionsUrl(plan.to, true)), platform.openedUrls)
    }
}
