package app.transittracker.ui.feature.walk

import app.transittracker.core.encodePolyline
import app.transittracker.model.ItineraryLeg
import app.transittracker.model.LegKind
import app.transittracker.model.LegPoint
import app.transittracker.model.WalkLevel
import app.transittracker.model.WalkStep
import app.transittracker.model.WalkStepKind
import app.transittracker.model.WalkTurn
import app.transittracker.ui.feature.map.MapProjection
import app.transittracker.ui.feature.walk.WalkTestMaps.at
import app.transittracker.ui.feature.walk.WalkTestMaps.gridMap
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class WalkPlanTest {
    private fun point(name: String, x: Double, y: Double) =
        LegPoint(name, MapProjection.Sydney.unproject(at(x, y)), scheduledMs = 0)

    private fun leg(
        steps: List<WalkStep>,
        toName: String = "Glenayr Ave at Hall St",
        vararg path: Pair<Double, Double> = arrayOf(-20.0 to -8.0, -320.0 to -8.0),
        distanceM: Int? = 300,
    ): ItineraryLeg = ItineraryLeg(
        kind = LegKind.WALK,
        from = point("Start", path.first().first, path.first().second),
        to = point(toName, path.last().first, path.last().second),
        durationS = 240,
        distanceM = distanceM,
        path = encodePolyline(path.map { (x, y) -> MapProjection.Sydney.unproject(at(x, y)) }),
        steps = steps,
    )

    private fun step(
        street: String?, meters: Int, pathIndex: Int = 0, turn: WalkTurn = WalkTurn.STRAIGHT,
        kind: WalkStepKind = WalkStepKind.PATH, level: WalkLevel = WalkLevel.SAME,
    ) = WalkStep(turn = turn, kind = kind, level = level, street = street, meters = meters, pathIndex = pathIndex)

    private fun line(
        kind: WalkLineKind, street: String? = null, turn: WalkTurn = WalkTurn.STRAIGHT, level: WalkLevel = WalkLevel.SAME,
    ) = WalkLine(kind, turn, level, street, 0, 0.0)

    @Test
    fun theStopsStreet() {
        assertEquals("Glenayr Ave", stopStreet("Glenayr Ave at Hall St"))
        assertEquals("Campbell Pde", stopStreet("Campbell Pde opp Hall St"))
        assertNull(stopStreet("Bondi Junction Station, Stand D"))
    }

    @Test
    fun everySentence() {
        fun path(turn: WalkTurn, street: String?) = line(WalkLineKind.PATH, street, turn)
        assertEquals("Walk along Roscoe St", lineSentence(path(WalkTurn.STRAIGHT, "Roscoe St"), true))
        assertEquals("Follow the path", lineSentence(path(WalkTurn.STRAIGHT, null), true))
        assertEquals("Continue onto Hall St", lineSentence(path(WalkTurn.STRAIGHT, "Hall St"), false))
        assertEquals("Keep going", lineSentence(path(WalkTurn.STRAIGHT, null), false))
        assertEquals("Left into O'Brien St", lineSentence(path(WalkTurn.LEFT, "O'Brien St"), false))
        assertEquals("Right into O'Brien St", lineSentence(path(WalkTurn.RIGHT, "O'Brien St"), false))
        assertEquals("Turn left", lineSentence(path(WalkTurn.LEFT, null), false))
        assertEquals("Turn right", lineSentence(path(WalkTurn.RIGHT, null), false))
        assertEquals("Bear left into O'Brien St", lineSentence(path(WalkTurn.SLIGHT_LEFT, "O'Brien St"), false))
        assertEquals("Bear right into O'Brien St", lineSentence(path(WalkTurn.SLIGHT_RIGHT, "O'Brien St"), false))
        assertEquals("Bear left", lineSentence(path(WalkTurn.SLIGHT_LEFT, null), false))
        assertEquals("Bear right", lineSentence(path(WalkTurn.SLIGHT_RIGHT, null), false))
        assertEquals("Sharp left into O'Brien St", lineSentence(path(WalkTurn.SHARP_LEFT, "O'Brien St"), false))
        assertEquals("Sharp right into O'Brien St", lineSentence(path(WalkTurn.SHARP_RIGHT, "O'Brien St"), false))
        assertEquals("Sharp left", lineSentence(path(WalkTurn.SHARP_LEFT, null), false))
        assertEquals("Sharp right", lineSentence(path(WalkTurn.SHARP_RIGHT, null), false))
        assertEquals("Turn back along Roscoe St", lineSentence(path(WalkTurn.U_TURN, "Roscoe St"), false))
        assertEquals("Turn back", lineSentence(path(WalkTurn.U_TURN, null), false))
        assertEquals("Take the stairs up", lineSentence(line(WalkLineKind.STAIRS, level = WalkLevel.UP), false))
        assertEquals("Take the stairs", lineSentence(line(WalkLineKind.STAIRS), false))
        assertEquals("Take the escalator down", lineSentence(line(WalkLineKind.ESCALATOR, level = WalkLevel.DOWN), false))
        assertEquals("Take the escalator", lineSentence(line(WalkLineKind.ESCALATOR), true))
        assertEquals("Take the lift down", lineSentence(line(WalkLineKind.LIFT, level = WalkLevel.DOWN), false))
        assertEquals("Take the lift", lineSentence(line(WalkLineKind.LIFT), false))
        assertEquals("Take the ramp up", lineSentence(line(WalkLineKind.RAMP, level = WalkLevel.UP), false))
        assertEquals("Take the ramp", lineSentence(line(WalkLineKind.RAMP), false))
        assertEquals("Cross at the lights", lineSentence(line(WalkLineKind.LIGHTS), false))
        assertEquals("Cross Glenayr Ave at the lights", lineSentence(line(WalkLineKind.LIGHTS, "Glenayr Ave"), false))
        assertEquals("Cross Glenayr Ave", lineSentence(line(WalkLineKind.CROSS, "Glenayr Ave"), false))
        // A bend on the street already walked: the words without the street.
        assertEquals("Keep going", lineSentence(path(WalkTurn.STRAIGHT, "Roscoe St").copy(sameStreet = true), false))
        assertEquals("Turn right", lineSentence(path(WalkTurn.RIGHT, "O'Brien St").copy(sameStreet = true), false))
        assertEquals("Walk along Roscoe St", lineSentence(path(WalkTurn.STRAIGHT, "Roscoe St").copy(sameStreet = true), true))
    }

    @Test
    fun aBendOnTheSameStreetIsAPlainTurn() {
        val plan = assertNotNull(
            walkPlan(
                leg(
                    listOf(
                        step("Roscoe Street", 202),
                        step("O'Brien Street", 11, pathIndex = 0, turn = WalkTurn.LEFT),
                        step("O'Brien Street", 222, pathIndex = 0, turn = WalkTurn.RIGHT),
                        step("Glenayr Avenue", 17, pathIndex = 1, turn = WalkTurn.RIGHT),
                    ),
                ),
                null,
            ),
        )
        assertEquals(
            listOf("Walk along Roscoe St", "Left into O'Brien St", "Turn right", "Right into Glenayr Ave"),
            plan.lines.mapIndexed { i, l -> lineSentence(l, i == 0) },
        )
        assertEquals(listOf(false, false, true, false), plan.lines.map { it.sameStreet })
        assertEquals("Along Roscoe St, left into O'Brien St, then right into Glenayr Ave", walkSummary(plan))
    }

    @Test
    fun unnamedStepsTakeTheMapsStreet() {
        val plan = checkNotNull(walkPlan(leg(listOf(step(null, 280))), gridMap))
        assertEquals(listOf(WalkLineKind.PATH, WalkLineKind.CROSS), plan.lines.map { it.kind })
        assertEquals("Roscoe St", plan.lines[0].street)
        assertEquals("Campbell Pde", plan.awayFrom)
        assertEquals("Away from Campbell Pde", lineDetail(plan, 0))
        assertNull(lineDetail(plan, 1))
    }

    @Test
    fun theCrossingOfTheStopsStreetIsALine() {
        val plan = checkNotNull(walkPlan(leg(listOf(step(null, 280))), gridMap))
        assertEquals(listOf(WalkLineKind.PATH to "Roscoe St", WalkLineKind.CROSS to "Glenayr Ave"), plan.lines.map { it.kind to it.street })
        assertEquals(1, plan.crossings.size)

        val other = checkNotNull(walkPlan(leg(listOf(step(null, 280)), toName = "Hall St at Glenayr Ave"), gridMap))
        assertEquals(listOf(WalkLineKind.PATH), other.lines.map { it.kind })
    }

    @Test
    fun aLightsCrossingIsSaidOnce() {
        // Glenayr Avenue is 280 m along the path; the lights start 5 m before it.
        val l = leg(
            listOf(step("Roscoe Street", 275, 0), step(null, 6, pathIndex = 1, kind = WalkStepKind.LIGHTS)),
            path = arrayOf(-20.0 to -8.0, -295.0 to -8.0, -301.0 to -8.0, -320.0 to -8.0),
        )
        val plan = checkNotNull(walkPlan(l, gridMap))
        val sentences = plan.lines.mapIndexed { i, line -> lineSentence(line, i == 0) }
        assertEquals(listOf("Cross Glenayr Ave at the lights"), sentences.filter { "Glenayr Ave" in it })
        assertEquals(emptyList(), plan.lines.filter { it.kind == WalkLineKind.CROSS })
        assertEquals("Along Roscoe St, then cross Glenayr Ave at the lights", walkSummary(plan))
    }

    @Test
    fun awayFromIsSaidOnlyUnderAPathLine() {
        val l = leg(
            listOf(step(null, 5, 0, kind = WalkStepKind.STAIRS), step("Roscoe Street", 295, 1)),
            path = arrayOf(-20.0 to -8.0, -25.0 to -8.0, -320.0 to -8.0),
            toName = "Hall St at Glenayr Ave",
        )
        val plan = checkNotNull(walkPlan(l, gridMap))
        assertEquals("Campbell Pde", plan.awayFrom)
        assertEquals(WalkLineKind.STAIRS, plan.lines[0].kind)
        assertNull(lineDetail(plan, 0))
    }

    @Test
    fun namedTwiceIsOneLine() {
        val l = leg(
            listOf(step("Roscoe Street", 100, 0), step(null, 180, 1)),
            path = arrayOf(-20.0 to -8.0, -120.0 to -8.0, -320.0 to -8.0),
            toName = "Hall St at Glenayr Ave",
        )
        val plan = checkNotNull(walkPlan(l, gridMap))
        assertEquals(1, plan.lines.size)
        assertEquals(WalkLineKind.PATH, plan.lines[0].kind)
        assertEquals("Roscoe St", plan.lines[0].street)
        assertEquals(280, plan.lines[0].meters)
    }

    @Test
    fun theSummary() {
        fun plan(vararg lines: WalkLine) = WalkPlan(
            path = checkNotNull(walkPlan(leg(emptyList()), null)).path, lines = lines.toList(), meters = 0, seconds = 0,
            toName = "", to = MapProjection.Sydney.unproject(at(0.0, 0.0)), awayFrom = null, crossings = emptyList(),
        )
        val walk = line(WalkLineKind.PATH, "Roscoe St")
        val left = line(WalkLineKind.PATH, "O'Brien St", WalkTurn.LEFT)
        val cross = line(WalkLineKind.CROSS, "Glenayr Ave")
        val right = line(WalkLineKind.PATH, null, WalkTurn.RIGHT)
        assertEquals("Along Roscoe St, left into O'Brien St, then cross Glenayr Ave", walkSummary(plan(walk, left, cross, right)))
        assertEquals("Along Roscoe St", walkSummary(plan(walk, right)))
        assertNull(walkSummary(plan(line(WalkLineKind.PATH), right)))
    }

    @Test
    fun aPathWithoutSteps() {
        val plan = checkNotNull(walkPlan(leg(emptyList(), toName = "Bondi Beach"), gridMap))
        assertEquals(1, plan.lines.size)
        assertEquals(WalkLineKind.PATH, plan.lines[0].kind)
        assertNull(plan.lines[0].street)
        assertEquals("Follow the path", lineSentence(plan.lines[0], true))
        assertEquals(300, plan.lines[0].meters)
        assertEquals(300, plan.meters)
    }

    @Test
    fun withoutAMap() {
        val plan = checkNotNull(walkPlan(leg(listOf(step("Roscoe Street", 150), step(null, 150, 1, WalkTurn.LEFT)), path = arrayOf(-20.0 to -8.0, -170.0 to -8.0, -320.0 to -8.0)), null))
        assertEquals(listOf("Roscoe St", null), plan.lines.map { it.street })
        assertEquals(WalkTurn.LEFT, plan.lines[1].turn)
        assertEquals(emptyList(), plan.crossings)
        assertNull(plan.awayFrom)
        assertEquals("Glenayr Ave at Hall St", plan.toName)
        assertEquals(240, plan.seconds)
    }

    @Test
    fun notAWalkOrNoPath() {
        val walk = leg(emptyList())
        assertNull(walkPlan(walk.copy(kind = LegKind.RIDE), gridMap))
        assertNull(walkPlan(walk.copy(path = null), gridMap))
        assertNull(walkPlan(walk.copy(path = encodePolyline(listOf(walk.from.position))), gridMap))
        assertNotNull(walkPlan(walk, gridMap))
    }
}
