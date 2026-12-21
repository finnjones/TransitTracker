package app.transittracker.ui.feature.walk

import app.transittracker.ui.feature.map.Box
import app.transittracker.ui.feature.map.LabelSide
import app.transittracker.ui.feature.map.LineSegment
import app.transittracker.ui.feature.map.MapBox
import app.transittracker.ui.feature.map.MapPoint
import app.transittracker.ui.feature.map.MapScene
import app.transittracker.ui.feature.map.SceneLine
import app.transittracker.ui.feature.map.SceneStation
import app.transittracker.ui.feature.map.SceneStreetLabel
import app.transittracker.ui.feature.map.StationKind
import app.transittracker.ui.feature.map.slideInside
import app.transittracker.ui.format.DefaultLineColor
import kotlin.math.hypot

/*
 * A walk drawn on the map: the scene, and where its street names go. Pure.
 */

/** Room kept around the path when the map fits the walk, in metres. */
private const val FOCUS_MARGIN_M = 40.0

/** The most street names a walk's map shows. */
private const val MAX_STREET_LABELS = 5

/** How far from a crossing, square to the path (along the crossed street), its name goes. */
private const val CROSSING_LABEL_M = 30.0

/** The walk as a scene: the path as a walk line, the far end as a station with [flag], the start as the Locate ring's point. */
fun walkScene(plan: WalkPlan, flag: String?, labels: Boolean): MapScene {
    val path = plan.path
    val line = SceneLine("walk", DefaultLineColor, listOf(LineSegment("walk", path)), walk = true)
    // With a flag the stop is the large filled marker of where you get on; without, a plain stop.
    val stop = SceneStation(
        id = "walk-to",
        name = plan.toName,
        point = path.points.last(),
        kind = if (flag != null) StationKind.BOARD else StationKind.PLAIN,
        priority = 0,
        flag = flag,
    )
    return MapScene(
        lines = listOf(line),
        stations = listOf(stop),
        you = path.points.first(),
        focus = MapBox.around(path.points)?.grow(FOCUS_MARGIN_M),
        lineWidthDots = 4,
        streetLabels = if (labels) walkStreetLabels(plan) else emptyList(),
    )
}

/** At most five, each street once: the lines' streets at the middle of their stretch, then the crossed streets 30 m along from the crossing. */
fun walkStreetLabels(plan: WalkPlan): List<SceneStreetLabel> {
    val path = plan.path
    val out = ArrayList<SceneStreetLabel>()
    fun add(name: String, point: MapPoint) {
        if (out.size < MAX_STREET_LABELS && out.none { it.name.equals(name, ignoreCase = true) }) out += SceneStreetLabel(name, point)
    }
    // A line's stretch runs to where the next line (not a crossing) starts.
    val walked = plan.lines.filter { it.kind != WalkLineKind.CROSS }
    for ((i, line) in walked.withIndex()) {
        val street = line.street ?: continue
        val end = walked.getOrNull(i + 1)?.startM ?: path.length
        add(street, path.pointAt((line.startM + end) / 2))
    }
    for (c in plan.crossings) add(shortStreet(c.street), alongCrossedStreet(plan, c))
    return out
}

/** A point [CROSSING_LABEL_M] from [c] square to the path: on the crossed street, off the walk line. */
private fun alongCrossedStreet(plan: WalkPlan, c: Crossing): MapPoint {
    val path = plan.path
    val a = path.pointAt(c.distance - 1.0)
    val b = path.pointAt(c.distance + 1.0)
    val dx = b.x - a.x
    val dy = b.y - a.y
    val len = hypot(dx, dy)
    if (len == 0.0) return c.point
    // To the walker's left: south of a path heading west, east of one heading south.
    return MapPoint(c.point.x + dy / len * CROSSING_LABEL_M, c.point.y - dx / len * CROSSING_LABEL_M)
}

/**
 * Where each label goes, in order; a label left out is dropped. [sizes]: each label's width and height in px.
 * [taken]: boxes already used (station labels, badges). Uses `Box` and `slideInside` from LabelPlacement.kt.
 *
 * Each label is centred on its point; one that runs off [bounds] slides back in (by up to half
 * its size, so it still covers its point). It is dropped when it cannot, or when it then
 * overlaps a [taken] box or a label placed before it.
 */
fun placeStreetLabels(
    labels: List<SceneStreetLabel>,
    sizes: List<Pair<Float, Float>>,
    at: (MapPoint) -> Pair<Float, Float>,
    taken: List<Box>,
    bounds: Box,
): List<Pair<SceneStreetLabel, Box>> {
    val placed = ArrayList<Pair<SceneStreetLabel, Box>>()
    // Across first, with no limit up or down; then up or down within the bounds.
    val acrossOnly = Box(bounds.left, Float.NEGATIVE_INFINITY, bounds.right, Float.POSITIVE_INFINITY)
    for ((i, label) in labels.withIndex()) {
        val (w, h) = sizes.getOrNull(i) ?: continue
        val (x, y) = at(label.point)
        val centred = Box(x - w / 2, y - h / 2, x + w / 2, y + h / 2)
        val across = slideInside(centred, LabelSide.BELOW, acrossOnly) ?: continue
        val b = slideInside(across, LabelSide.RIGHT, bounds) ?: continue
        if (taken.any { it.overlaps(b) } || placed.any { it.second.overlaps(b) }) continue
        placed += label to b
    }
    return placed
}
