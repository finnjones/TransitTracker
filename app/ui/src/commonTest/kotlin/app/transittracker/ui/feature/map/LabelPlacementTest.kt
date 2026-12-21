package app.transittracker.ui.feature.map

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Street names on the map: [placeStreetLabels]. */
class LabelPlacementTest {
    private val bounds = Box(0f, 0f, 300f, 200f)

    /** Map points are screen pixels here. */
    private val identity: (MapPoint) -> Pair<Float, Float> = { it.x.toFloat() to it.y.toFloat() }

    @Test
    fun aLabelWiderThanTheMapIsDropped() {
        val l = SceneStreetLabel("A VERY LONG STREET NAME INDEED", MapPoint(150.0, 100.0))
        assertTrue(placeStreetLabels(listOf(l), listOf(340f to 14f), identity, emptyList(), bounds).isEmpty())
    }

    @Test
    fun aLabelOverTheEdgeSlidesIn() {
        val l = SceneStreetLabel("ROSCOE ST", MapPoint(280.0, 100.0))
        val placed = placeStreetLabels(listOf(l), listOf(100f to 14f), identity, emptyList(), bounds).single()
        assertEquals(l, placed.label)
        assertEquals(0, placed.index)
        assertTrue(placed.box.inside(bounds))
        assertEquals(100f, placed.box.width)
    }

    @Test
    fun aLabelInACornerSlidesInBothWays() {
        val l = SceneStreetLabel("ROSCOE ST", MapPoint(290.0, 5.0))
        val placed = placeStreetLabels(listOf(l), listOf(100f to 14f), identity, emptyList(), bounds).single()
        assertTrue(placed.box.inside(bounds))
    }

    @Test
    fun aLabelCentredOnItsPoint() {
        val l = SceneStreetLabel("ROSCOE ST", MapPoint(150.0, 100.0))
        val b = placeStreetLabels(listOf(l), listOf(100f to 14f), identity, emptyList(), bounds).single().box
        assertEquals(Box(100f, 93f, 200f, 107f), b)
    }

    @Test
    fun overlappingLabelsKeepTheFirst() {
        val a = SceneStreetLabel("ROSCOE ST", MapPoint(150.0, 100.0))
        val b = SceneStreetLabel("HALL ST", MapPoint(150.0, 100.0))
        val placed = placeStreetLabels(listOf(a, b), listOf(100f to 14f, 80f to 14f), identity, emptyList(), bounds)
        assertEquals(listOf(a), placed.map { it.label })

        val taken = listOf(Box(140f, 90f, 160f, 110f))
        assertTrue(placeStreetLabels(listOf(a), listOf(100f to 14f), identity, taken, bounds).isEmpty())
    }

    @Test
    fun aDroppedLabelLeavesRoomForTheNext() {
        val wide = SceneStreetLabel("WIDE", MapPoint(150.0, 100.0))
        val next = SceneStreetLabel("NEXT", MapPoint(150.0, 100.0))
        val placed = placeStreetLabels(listOf(wide, next), listOf(400f to 14f, 60f to 14f), identity, emptyList(), bounds)
        assertEquals(listOf(next), placed.map { it.label })
        // The index points into the list given, past the one dropped.
        assertEquals(listOf(1), placed.map { it.index })
    }

    // ---- a flag kept off a line

    private val stop = Box(100f, 50f, 112f, 62f)
    private val flagSides = listOf(LabelSide.BELOW, LabelSide.ABOVE, LabelSide.RIGHT, LabelSide.LEFT)

    @Test
    fun aPieceThroughABoxMeetsIt() {
        val b = Box(10f, 10f, 20f, 20f)
        assertTrue(segmentMeets(b, 0f, 15f, 30f, 15f))
        assertTrue(segmentMeets(b, 15f, 15f, 15f, 16f))
        assertTrue(!segmentMeets(b, 0f, 0f, 30f, 5f))
        assertTrue(!segmentMeets(b, 0f, 15f, 9f, 15f))
    }

    @Test
    fun aFlagGoesAboveALineArrivingFromBelow() {
        // The line comes up to the stop from straight below it.
        val line = listOf(106f to 190f, 106f to 56f)
        val sides = sidesClearOf(stop, 80f, 30f, flagSides, 4f, bounds, line, 2f)
        assertEquals(listOf(LabelSide.ABOVE, LabelSide.RIGHT, LabelSide.LEFT, LabelSide.BELOW), sides)
    }

    @Test
    fun theLengthOfAPieceInsideABox() {
        val b = Box(10f, 10f, 20f, 20f)
        assertEquals(10f, lengthInside(b, 0f, 15f, 30f, 15f), 1e-4f)
        assertEquals(5f, lengthInside(b, 15f, 0f, 15f, 15f), 1e-4f)
        assertEquals(0f, lengthInside(b, 0f, 0f, 30f, 5f))
    }

    @Test
    fun whenEverySideCoversTheLineTheLeastCoveringComesFirst() {
        // A loop round the stop: under ABOVE 46 px of it, BELOW 80, RIGHT 93, LEFT 95.
        val loop = listOf(100f to 30f, 180f to 30f, 180f to 70f, 30f to 70f, 30f to 30f)
        assertEquals(
            listOf(LabelSide.ABOVE, LabelSide.BELOW, LabelSide.RIGHT, LabelSide.LEFT),
            sidesClearOf(stop, 80f, 30f, flagSides, 4f, bounds, loop, 0f),
        )
        // Equal cover keeps the order given: RIGHT and LEFT 30 px each, BELOW and ABOVE 80 each.
        val square = listOf(30f to 30f, 180f to 30f, 180f to 80f, 30f to 80f, 30f to 30f)
        assertEquals(
            listOf(LabelSide.RIGHT, LabelSide.LEFT, LabelSide.BELOW, LabelSide.ABOVE),
            sidesClearOf(stop, 80f, 30f, flagSides, 4f, bounds, square, 0f),
        )
    }

    @Test
    fun aFlagClearOfTheLineKeepsItsOrder() {
        // The line leaves to the right, level with the stop: below is clear.
        val line = listOf(106f to 56f, 290f to 56f)
        assertEquals(listOf(LabelSide.BELOW, LabelSide.ABOVE, LabelSide.LEFT, LabelSide.RIGHT), sidesClearOf(stop, 80f, 30f, flagSides, 4f, bounds, line, 2f))
        // No line: the order given.
        assertEquals(flagSides, sidesClearOf(stop, 80f, 30f, flagSides, 4f, bounds, emptyList(), 2f))
    }

    @Test
    fun eachPlacedLabelKeepsItsOwnIndex() {
        val a = SceneStreetLabel("ROSCOE ST", MapPoint(50.0, 30.0))
        val b = SceneStreetLabel("ROSCOE ST", MapPoint(200.0, 150.0))
        val placed = placeStreetLabels(listOf(a, b), listOf(60f to 14f, 60f to 14f), identity, emptyList(), bounds)
        assertEquals(listOf(0, 1), placed.map { it.index })
        assertEquals(listOf(a, b), placed.map { it.label })
    }
}
