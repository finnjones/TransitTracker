package app.transittracker.ui.feature.walk

import app.transittracker.core.encodePolyline
import app.transittracker.model.ItineraryLeg
import app.transittracker.model.LegKind
import app.transittracker.model.LegPoint
import app.transittracker.model.WalkStep
import app.transittracker.ui.feature.map.MapProjection
import app.transittracker.ui.feature.plan.WalkRowExtras
import app.transittracker.ui.feature.plan.walkRowExtras
import app.transittracker.ui.feature.walk.WalkTestMaps.at
import app.transittracker.ui.nav.Route
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What a walk row of the Journey page adds, and the All steps route. */
class WalkRowTest {
    private fun point(name: String, x: Double, y: Double) =
        LegPoint(name, MapProjection.Sydney.unproject(at(x, y)), scheduledMs = 0)

    /** A walk west along Roscoe Street of [meters] metres. */
    private fun leg(meters: Int, steps: List<WalkStep> = listOf(WalkStep(street = "Roscoe Street", meters = meters))): ItineraryLeg {
        val path = listOf(-20.0 to -8.0, -20.0 - meters to -8.0)
        return ItineraryLeg(
            kind = LegKind.WALK,
            from = point("Start", path.first().first, path.first().second),
            to = point("Glenayr Ave at Hall St", path.last().first, path.last().second),
            durationS = meters,
            distanceM = meters,
            path = encodePolyline(path.map { (x, y) -> MapProjection.Sydney.unproject(at(x, y)) }),
            steps = steps,
        )
    }

    @Test
    fun noPlanNoExtras() {
        assertEquals(WalkRowExtras(null, false, null, false), walkRowExtras(null, beforeFirstRide = true))
    }

    @Test
    fun theFirstWalkGetsTheButton() {
        val plan = assertNotNull(walkPlan(WalkSamples.toStop, null))
        assertEquals(456, plan.meters)
        val x = walkRowExtras(plan, beforeFirstRide = true)
        assertEquals("SEE THE WALK", x.button)
        assertNotNull(x.summary)
        assertTrue(x.map)
        assertTrue(x.opens)
    }

    @Test
    fun aShortFirstWalkHasNoButton() {
        val plan = assertNotNull(walkPlan(leg(40), null))
        val x = walkRowExtras(plan, beforeFirstRide = true)
        assertNull(x.button)
        assertTrue(x.opens)
    }

    @Test
    fun aChangeWalkOnlyOpens() {
        val plan = assertNotNull(walkPlan(WalkSamples.toStop, null))
        val x = walkRowExtras(plan, beforeFirstRide = false)
        assertNull(x.button)
        assertTrue(x.opens)
    }

    @Test
    fun aWalkWithoutStepsStillHasItsMap() {
        val plan = assertNotNull(walkPlan(leg(200, steps = emptyList()), null))
        val x = walkRowExtras(plan, beforeFirstRide = true)
        assertNull(x.summary)
        assertTrue(x.map)
    }

    @Test
    fun theRouteSurvivesSaving() {
        val r: Route = Route.WalkSteps(WalkSamples.toStop, "379", "00B5EF")
        assertEquals(r, Json.decodeFromString(Route.serializer(), Json.encodeToString(Route.serializer(), r)))
    }

    @Test
    fun theAllStepsMapGivesUpHeightFirst() {
        assertEquals(240, allStepsMapHeightDp(1f))
        assertEquals(185, allStepsMapHeightDp(1.3f))
        assertEquals(120, allStepsMapHeightDp(2f))
        assertEquals(120, allStepsMapHeightDp(3f))
    }
}
