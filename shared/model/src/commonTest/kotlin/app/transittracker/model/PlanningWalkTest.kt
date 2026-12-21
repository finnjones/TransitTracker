package app.transittracker.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlanningWalkTest {
    private val json = Json { ignoreUnknownKeys = true }

    private fun point(name: String, ms: Long) = LegPoint(name, LatLng(-33.88, 151.2), scheduledMs = ms)

    private val walk = ItineraryLeg(
        kind = LegKind.WALK,
        from = point("Home", 1_000),
        to = point("Strathfield", 2_000),
        durationS = 400,
        distanceM = 380,
        path = "_p~iF~ps|U_ulLnnqC",
        steps = listOf(
            WalkStep(WalkTurn.LEFT, street = "Roscoe Street", meters = 202, seconds = 182, pathIndex = 16),
            WalkStep(),
        ),
    )

    @Serializable
    private data class OldLeg(val kind: LegKind, val durationS: Int)

    @Test
    fun stepsSurviveJson() {
        val text = json.encodeToString(ItineraryLeg.serializer(), walk)
        assertEquals(walk, json.decodeFromString(ItineraryLeg.serializer(), text))
    }

    @Test
    fun aLegFromAnOlderServerHasNoSteps() {
        val full = json.encodeToJsonElement(ItineraryLeg.serializer(), walk).jsonObject
        assertTrue("steps" in full)
        val older = JsonObject(full - "steps")
        val decoded = json.decodeFromJsonElement(ItineraryLeg.serializer(), older)
        assertTrue(decoded.steps.isEmpty())
        assertEquals(walk.copy(steps = emptyList()), decoded)
    }

    @Test
    fun anOlderAppIgnoresSteps() {
        val text = json.encodeToString(ItineraryLeg.serializer(), walk)
        val old = json.decodeFromString(OldLeg.serializer(), text)
        assertEquals(OldLeg(LegKind.WALK, 400), old)
    }
}
