package app.transittracker.ui.feature.walk

import app.transittracker.model.WalkLevel
import app.transittracker.model.WalkTurn
import app.transittracker.ui.feature.map.Box
import app.transittracker.ui.feature.map.MapPath
import app.transittracker.ui.feature.map.MapPoint
import app.transittracker.ui.feature.map.MapProjection
import app.transittracker.ui.feature.map.SceneStreetLabel
import app.transittracker.ui.feature.walk.WalkTestMaps.at
import app.transittracker.ui.feature.walk.WalkTestMaps.standardPath
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WalkSceneTest {
    private fun line(street: String?, startM: Double, kind: WalkLineKind = WalkLineKind.PATH, meters: Int = 100) =
        WalkLine(kind, WalkTurn.STRAIGHT, WalkLevel.SAME, street, meters, startM)

    private fun plan(
        path: MapPath = standardPath(),
        lines: List<WalkLine> = listOf(line("Roscoe St", 0.0, meters = 300)),
        crossings: List<Crossing> = emptyList(),
    ) = WalkPlan(
        path = path,
        lines = lines,
        meters = 300,
        seconds = 240,
        toName = "Glenayr Ave at Hall St",
        to = MapProjection.Sydney.unproject(path.points.last()),
        awayFrom = null,
        crossings = crossings,
    )

    @Test
    fun theSceneIsThePathTheStopAndTheStart() {
        val p = plan()
        val scene = walkScene(p, flag = "YOUR STOP", labels = true)

        val line = scene.lines.single()
        assertTrue(line.walk)
        assertEquals(p.path.points, line.segments.single().path.points)

        val stop = scene.stations.single()
        assertEquals(p.path.points.last(), stop.point)
        assertEquals("YOUR STOP", stop.flag)
        assertEquals(p.toName, stop.name)

        assertEquals(p.path.points.first(), scene.you)

        val focus = assertNotNull(scene.focus)
        for (pt in p.path.points) {
            assertTrue(focus.minX <= pt.x - 40 + 1e-6 && focus.maxX >= pt.x + 40 - 1e-6, "x of $pt")
            assertTrue(focus.minY <= pt.y - 40 + 1e-6 && focus.maxY >= pt.y + 40 - 1e-6, "y of $pt")
        }
        assertEquals(4, scene.lineWidthDots)
        assertEquals(listOf("Roscoe St"), scene.streetLabels.map { it.name })
    }

    @Test
    fun noFlagNoLabels() {
        val scene = walkScene(plan(), flag = null, labels = false)
        assertNull(scene.stations.single().flag)
        assertTrue(scene.streetLabels.isEmpty())
    }

    @Test
    fun atMostFiveLabelsEachStreetOnce() {
        val names = listOf("A St", "B St", "C St", "A St", "D St", "E St", "F St", "G St")
        val p = plan(
            path = WalkTestMaps.path(0.0 to 0.0, -800.0 to 0.0),
            lines = names.mapIndexed { i, n -> line(n, i * 100.0) },
        )
        assertEquals(listOf("A St", "B St", "C St", "D St", "E St"), walkStreetLabels(p).map { it.name })
    }

    @Test
    fun aLineIsLabelledAtTheMiddleOfItsStretch() {
        val p = plan(lines = listOf(line("Roscoe St", 0.0), line("Hall St", 100.0)))
        val labels = walkStreetLabels(p)
        assertEquals(0.0, labels[0].point.distanceTo(p.path.pointAt(50.0)), 1e-6)
        assertEquals(0.0, labels[1].point.distanceTo(p.path.pointAt(200.0)), 1e-6)
    }

    @Test
    fun crossedStreetsAreLabelled() {
        val crossingPoint = at(-300.0, -8.0)
        val p = plan(
            lines = listOf(line("Roscoe St", 0.0, meters = 280), line("Glenayr Ave", 280.0, kind = WalkLineKind.CROSS, meters = 0)),
            crossings = listOf(Crossing(280.0, "Glenayr Avenue", crossingPoint)),
        )
        val labels = walkStreetLabels(p)
        assertEquals(listOf("Roscoe St", "Glenayr Ave"), labels.map { it.name })
        assertTrue(labels[1].point.distanceTo(crossingPoint) <= 35.0)
    }

    @Test
    fun aStreetBothWalkedAndCrossedIsLabelledOnce() {
        val p = plan(crossings = listOf(Crossing(280.0, "Roscoe Street", at(-300.0, -8.0))))
        assertEquals(listOf("Roscoe St"), walkStreetLabels(p).map { it.name })
    }

    // ---- placing

    private val bounds = Box(0f, 0f, 300f, 200f)
    private fun label(name: String) = SceneStreetLabel(name, MapPoint(0.0, 0.0))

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
        assertEquals(l, placed.first)
        assertTrue(placed.second.inside(bounds))
        assertEquals(100f, placed.second.width)
    }

    @Test
    fun aLabelInACornerSlidesInBothWays() {
        val l = SceneStreetLabel("ROSCOE ST", MapPoint(290.0, 5.0))
        val placed = placeStreetLabels(listOf(l), listOf(100f to 14f), identity, emptyList(), bounds).single()
        assertTrue(placed.second.inside(bounds))
    }

    @Test
    fun aLabelCentredOnItsPoint() {
        val l = SceneStreetLabel("ROSCOE ST", MapPoint(150.0, 100.0))
        val b = placeStreetLabels(listOf(l), listOf(100f to 14f), identity, emptyList(), bounds).single().second
        assertEquals(Box(100f, 93f, 200f, 107f), b)
    }

    @Test
    fun overlappingLabelsKeepTheFirst() {
        val a = SceneStreetLabel("ROSCOE ST", MapPoint(150.0, 100.0))
        val b = SceneStreetLabel("HALL ST", MapPoint(150.0, 100.0))
        val placed = placeStreetLabels(listOf(a, b), listOf(100f to 14f, 80f to 14f), identity, emptyList(), bounds)
        assertEquals(listOf(a), placed.map { it.first })

        val taken = listOf(Box(140f, 90f, 160f, 110f))
        assertTrue(placeStreetLabels(listOf(a), listOf(100f to 14f), identity, taken, bounds).isEmpty())
    }

    @Test
    fun aDroppedLabelLeavesRoomForTheNext() {
        val wide = SceneStreetLabel("WIDE", MapPoint(150.0, 100.0))
        val next = label("NEXT").copy(point = MapPoint(150.0, 100.0))
        val placed = placeStreetLabels(listOf(wide, next), listOf(400f to 14f, 60f to 14f), identity, emptyList(), bounds)
        assertEquals(listOf(next), placed.map { it.first })
    }
}
