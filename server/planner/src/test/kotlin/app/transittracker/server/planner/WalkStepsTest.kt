package app.transittracker.server.planner

import app.transittracker.model.WalkLevel
import app.transittracker.model.WalkStep
import app.transittracker.model.WalkStepKind
import app.transittracker.model.WalkTurn
import kotlinx.serialization.builtins.ListSerializer
import kotlin.test.Test
import kotlin.test.assertEquals

class WalkStepsTest {
    private fun steps(json: String, coordCount: Int = 30): List<WalkStep> =
        WalkSteps.from(TfnswJson.decodeFromString(ListSerializer(PathDescriptionDto.serializer()), json), coordCount)

    private fun entry(
        turn: String = "STRAIGHT", manoeuvre: String = "CONTINUE", name: String = "", distance: Int = 10,
        duration: Int = 9, index: Int = 0, properties: String = "{}",
    ) = """{"turnDirection":"$turn","manoeuvre":"$manoeuvre","name":"$name","distance":$distance,"duration":$duration,"fromCoordsIndex":$index,"properties":$properties}"""

    @Test
    fun bookkeepingAndEmptyEntriesAreDropped() {
        val json = "[" + listOf(
            entry(manoeuvre = "LEAVE", distance = 15),
            entry(manoeuvre = "ENTER", distance = 0),
            """{"turnDirection":"STRAIGHT","manoeuvre":"KEEP","distance":0}""",
        ).joinToString(",") + "]"
        assertEquals(emptyList(), steps(json))
    }

    @Test
    fun aLiftOfNoLengthIsKept() {
        val json = """[{"turnDirection":"UNKNOWN","manoeuvre":"UNKNOWN","name":"elevator downward to level -3","distance":0,"duration":100,"fromCoordsIndex":3,"properties":{"INDOOR_TYPE":"LIFT","FLOOR_LEVEL_CHANGE_DIRECTION":"DOWN"}}]"""
        assertEquals(listOf(WalkStep(kind = WalkStepKind.LIFT, level = WalkLevel.DOWN, seconds = 100, pathIndex = 3)), steps(json))
    }

    @Test
    fun aListOfIndoorTypesStillReadsAsStairs() {
        val json = "[" + entry(distance = 12, properties = """{"INDOOR_TYPE":["PLATFORM_WAY","STAIRS"]}""") + "]"
        assertEquals(WalkStepKind.STAIRS, steps(json).single().kind)
    }

    @Test
    fun trafficLightsAreACrossingWithLights() {
        val json = "[" + entry(name = "traffic light", distance = 6, properties = """{"OUTDOOR_TYPE":"TRAFFICLIGHT"}""") + "]"
        val step = steps(json).single()
        assertEquals(WalkStepKind.LIGHTS, step.kind)
        assertEquals(null, step.street)
    }

    @Test
    fun genericNamesAreNotStreets() {
        val names = listOf("footpath", "service road", "", "O'Brien Street")
        // Alternate turns so nothing joins.
        val json = names.mapIndexed { i, n -> entry(turn = if (i % 2 == 0) "LEFT" else "RIGHT", name = n, index = i) }.joinToString(",", "[", "]")
        assertEquals(listOf(null, null, null, "O'Brien Street"), steps(json).map { it.street })
    }

    @Test
    fun straightOnAlongTheSameStreetIsOneStep() {
        val json = listOf(
            entry("RIGHT", name = "Roscoe Street", distance = 135, duration = 122, index = 16),
            entry("STRAIGHT", name = "Roscoe Street", distance = 28, duration = 25, index = 19),
            entry("STRAIGHT", name = "Roscoe Street", distance = 39, duration = 35, index = 22),
        ).joinToString(",", "[", "]")
        assertEquals(
            listOf(WalkStep(WalkTurn.RIGHT, street = "Roscoe Street", meters = 202, seconds = 182, pathIndex = 16)),
            steps(json),
        )
    }

    @Test
    fun aTurnOrAnotherStreetStartsANewStep() {
        val turned = listOf(
            entry("STRAIGHT", name = "Roscoe Street", index = 0),
            entry("LEFT", name = "Roscoe Street", index = 1),
        ).joinToString(",", "[", "]")
        assertEquals(2, steps(turned).size)
        val otherStreet = listOf(
            entry("STRAIGHT", name = "Roscoe Street", index = 0),
            entry("STRAIGHT", name = "Hall Street", index = 1),
        ).joinToString(",", "[", "]")
        assertEquals(2, steps(otherStreet).size)
    }

    @Test
    fun anIndexPastThePathIsHeldInside() {
        val past = "[" + entry(index = 40) + "]"
        assertEquals(28, steps(past, coordCount = 29).single().pathIndex)
        val missing = """[{"turnDirection":"STRAIGHT","manoeuvre":"CONTINUE","distance":10,"duration":9}]"""
        assertEquals(0, steps(missing).single().pathIndex)
        assertEquals(0, steps(past, coordCount = 0).single().pathIndex)
    }

    @Test
    fun shiftedMovesEveryIndex() {
        assertEquals(12, WalkSteps.shifted(listOf(WalkStep(pathIndex = 2)), 10).single().pathIndex)
    }
}
