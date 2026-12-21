package app.transittracker.ui.feature.walk

import app.transittracker.core.decodePolyline
import app.transittracker.model.ItineraryLeg
import app.transittracker.model.LatLng
import app.transittracker.model.LegKind
import app.transittracker.model.WalkLevel
import app.transittracker.model.WalkStepKind
import app.transittracker.model.WalkTurn
import app.transittracker.ui.feature.map.Basemap
import app.transittracker.ui.feature.map.MapPath
import app.transittracker.ui.feature.map.MapProjection
import kotlin.math.roundToInt

/*
 * A walk leg and the base map, turned into lines of words. Pure: nothing here draws.
 */

enum class WalkLineKind { PATH, STAIRS, ESCALATOR, LIFT, RAMP, LIGHTS, CROSS }

data class WalkLine(
    val kind: WalkLineKind,
    val turn: WalkTurn,
    val level: WalkLevel,
    /** Short form: "Roscoe St". */
    val street: String?,
    val meters: Int,
    /** Metres along the path where the line starts. */
    val startM: Double,
    /** The street is the one the walker is already on: a bend, not a new street. */
    val sameStreet: Boolean = false,
)

data class WalkPlan(
    val path: MapPath,
    val lines: List<WalkLine>,
    val meters: Int,
    val seconds: Int,
    val toName: String,
    val to: LatLng,
    /** "Campbell Pde": what the first line walks away from, when known. */
    val awayFrom: String?,
    val crossings: List<Crossing>,
)

/** Metres before or after a lights line that a crossing may be and still be the lights' crossing. */
private const val LIGHTS_SLACK = 10.0

private val stopSeparators = listOf(" at ", " opp ", " before ", " after ", " near ")

/** "Glenayr Ave at Hall St" -> "Glenayr Ave"; null when the name is not of that form. */
fun stopStreet(stopName: String): String? {
    val cut = stopSeparators.map { stopName.indexOf(it) }.filter { it >= 0 }.minOrNull() ?: return null
    return stopName.substring(0, cut).trim().ifEmpty { null }
}

/** Null when [leg] is not a walk or has no path of two points or more. [map] null: no names are added, no crossings. */
fun walkPlan(leg: ItineraryLeg, map: Basemap?): WalkPlan? {
    if (leg.kind != LegKind.WALK) return null
    val encoded = leg.path ?: return null
    val points = decodePolyline(encoded)
    if (points.size < 2) return null
    val path = MapPath(points.map { MapProjection.Sydney.project(it) })
    val streets = map?.let { WalkStreets(it, path) }

    val steps = leg.steps
    val last = path.points.size - 1
    val starts = steps.map { path.cumulative[it.pathIndex.coerceIn(0, last)] }
    val named = ArrayList<WalkLine>()
    if (steps.isEmpty()) {
        named += WalkLine(WalkLineKind.PATH, WalkTurn.STRAIGHT, WalkLevel.SAME, null, 0, 0.0)
    }
    for ((i, step) in steps.withIndex()) {
        val kind = WalkLineKind.valueOf(step.kind.name)
        var street = step.street
        if (street == null && step.kind == WalkStepKind.PATH && streets != null) {
            street = streets.along(starts[i], starts.getOrNull(i + 1) ?: path.length)
        }
        val line = WalkLine(kind, step.turn, step.level, street?.let { shortStreet(it) }, step.meters, starts[i])
        val before = named.lastOrNull()
        if (before != null && kind == WalkLineKind.PATH && step.turn == WalkTurn.STRAIGHT && line.street != null &&
            before.kind == WalkLineKind.PATH && before.street == line.street
        ) {
            named[named.size - 1] = before.copy(meters = before.meters + line.meters)
        } else {
            named += line
        }
    }
    val meters = leg.distanceM ?: path.length.roundToInt()
    if (steps.isEmpty()) named[0] = named[0].copy(meters = meters)
    markSameStreet(named)

    val crossings = streets?.crossings(also = stopStreet(leg.to.name)).orEmpty()
    // A crossing at the lights is said by the lights' line, not by a line of its own.
    val unsaid = ArrayList<Crossing>()
    val lit = HashSet<Int>()
    for (c in crossings) {
        val at = named.indexOfFirst {
            it.kind == WalkLineKind.LIGHTS && c.distance >= it.startM - LIGHTS_SLACK && c.distance <= it.startM + it.meters + LIGHTS_SLACK
        }
        if (at < 0) {
            unsaid += c
        } else if (lit.add(at)) {
            named[at] = named[at].copy(street = shortStreet(c.street))
        }
    }
    val lines = ArrayList<WalkLine>()
    var next = 0
    for (line in named) {
        while (next < unsaid.size && unsaid[next].distance < line.startM) lines += crossLine(unsaid[next++])
        lines += line
    }
    while (next < unsaid.size) lines += crossLine(unsaid[next++])

    val awayFrom = streets?.behindStart(not = named.first().street)?.let { shortStreet(it) }
    return WalkPlan(path, lines, meters, leg.durationS, leg.to.name, leg.to.position, awayFrom, crossings)
}

/** Marks each PATH line whose street is that of the PATH line before it (other kinds of line in between do not count). */
private fun markSameStreet(lines: MutableList<WalkLine>) {
    var before: String? = null
    for ((i, line) in lines.withIndex()) {
        if (line.kind != WalkLineKind.PATH) continue
        val street = line.street
        if (street != null && before != null && street.equals(before, ignoreCase = true)) lines[i] = line.copy(sameStreet = true)
        before = street
    }
}

private fun crossLine(c: Crossing) =
    WalkLine(WalkLineKind.CROSS, WalkTurn.STRAIGHT, WalkLevel.SAME, shortStreet(c.street), 0, c.distance)

private fun WalkLevel.word(): String = when (this) {
    WalkLevel.UP -> " up"
    WalkLevel.DOWN -> " down"
    WalkLevel.SAME -> ""
}

/** The line's sentence; [first] for the walk's first line. */
fun lineSentence(line: WalkLine, first: Boolean): String {
    // On the street already walked, a turn is only a bend: say it without the street.
    val street = if (line.sameStreet && !first) null else line.street
    return when (line.kind) {
        WalkLineKind.STAIRS -> "Take the stairs" + line.level.word()
        WalkLineKind.ESCALATOR -> "Take the escalator" + line.level.word()
        WalkLineKind.LIFT -> "Take the lift" + line.level.word()
        WalkLineKind.RAMP -> "Take the ramp" + line.level.word()
        WalkLineKind.LIGHTS -> if (line.street != null) "Cross ${line.street} at the lights" else "Cross at the lights"
        WalkLineKind.CROSS -> if (street != null) "Cross $street" else "Cross the street"
        WalkLineKind.PATH -> when {
            first -> if (street != null) "Walk along $street" else "Follow the path"
            else -> when (line.turn) {
                WalkTurn.STRAIGHT -> if (street != null) "Continue onto $street" else "Keep going"
                WalkTurn.LEFT -> if (street != null) "Left into $street" else "Turn left"
                WalkTurn.RIGHT -> if (street != null) "Right into $street" else "Turn right"
                WalkTurn.SLIGHT_LEFT -> if (street != null) "Bear left into $street" else "Bear left"
                WalkTurn.SLIGHT_RIGHT -> if (street != null) "Bear right into $street" else "Bear right"
                WalkTurn.SHARP_LEFT -> if (street != null) "Sharp left into $street" else "Sharp left"
                WalkTurn.SHARP_RIGHT -> if (street != null) "Sharp right into $street" else "Sharp right"
                WalkTurn.U_TURN -> if (street != null) "Turn back along $street" else "Turn back"
            }
        }
    }
}

/** The grey line under it: "Away from Campbell Pde" on the first line when it is a path, else null. */
fun lineDetail(plan: WalkPlan, index: Int): String? =
    if (index == 0 && plan.lines[0].kind == WalkLineKind.PATH) plan.awayFrom?.let { "Away from $it" } else null

/** "Along Roscoe St, left into O'Brien St, then cross Glenayr Ave"; null when no line has a street. */
fun walkSummary(plan: WalkPlan): String? {
    val picked = plan.lines.filter { !it.sameStreet && (it.street != null || it.kind == WalkLineKind.CROSS) }.take(3)
    if (picked.isEmpty()) return null
    val parts = picked.mapIndexed { i, line ->
        val sentence = lineSentence(line, first = line === plan.lines.first())
        when {
            i > 0 -> sentence.replaceFirstChar { it.lowercase() }
            sentence.startsWith("Walk along ") -> "Along " + sentence.removePrefix("Walk along ")
            else -> sentence
        }
    }
    return if (parts.size == 1) parts[0] else parts.dropLast(1).joinToString(", ") + ", then " + parts.last()
}
