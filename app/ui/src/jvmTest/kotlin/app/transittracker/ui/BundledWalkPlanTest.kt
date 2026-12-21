package app.transittracker.ui

import app.transittracker.ui.feature.map.BasemapStore
import app.transittracker.ui.feature.walk.WalkSamples
import app.transittracker.ui.feature.walk.lineSentence
import app.transittracker.ui.feature.walk.walkPlan
import app.transittracker.ui.feature.walk.walkSummary
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

/** The recorded Bondi walk, in words, on the base map bundled with the app. */
class BundledWalkPlanTest {
    @Test
    fun theRecordedWalkInWords() {
        runBlocking { BasemapStore.load() }
        val map = assertNotNull(BasemapStore.state.value, "the bundled base map did not load")
        val plan = assertNotNull(walkPlan(WalkSamples.toStop, map))
        assertEquals(
            listOf("Walk along Roscoe St", "Left into O'Brien St", "Turn right", "Right into Glenayr Ave"),
            plan.lines.mapIndexed { i, line -> lineSentence(line, i == 0) },
        )
        assertEquals("Along Roscoe St, left into O'Brien St, then right into Glenayr Ave", walkSummary(plan))
    }
}
