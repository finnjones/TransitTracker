package app.transittracker.server.planner

import app.transittracker.model.WalkLevel
import app.transittracker.model.WalkStep
import app.transittracker.model.WalkStepKind
import app.transittracker.model.WalkTurn

/** TfNSW `pathDescriptions` -> [WalkStep]s. */
internal object WalkSteps {
    /** The planner's bookkeeping entries ("Leave Low platform bus 379"): not part of the walk. */
    private val BOOKKEEPING = setOf("LEAVE", "ENTER", "ORIGIN", "ENTER_CABLE_CAR")

    /** Kinds that matter even when they cover no distance (a lift, a flight of stairs). */
    private val KEPT_AT_ZERO = setOf(WalkStepKind.LIFT, WalkStepKind.STAIRS, WalkStepKind.ESCALATOR)

    /** [coordCount]: points in the path the indices refer to. */
    fun from(descriptions: List<PathDescriptionDto>?, coordCount: Int): List<WalkStep> {
        val out = ArrayList<WalkStep>()
        for (d in descriptions.orEmpty()) {
            if (d.manoeuvre in BOOKKEEPING) continue
            val kind = kind(d)
            if ((d.distance ?: 0L) == 0L && kind !in KEPT_AT_ZERO) continue
            val step = WalkStep(
                turn = turn(d.turnDirection),
                kind = kind,
                level = level(d),
                street = d.name?.trim()?.takeIf { it.isNotEmpty() && it.first().isUpperCase() },
                meters = (d.distance ?: 0L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
                seconds = (d.duration ?: 0L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(),
                pathIndex = (d.fromCoordsIndex ?: 0).coerceIn(0, maxOf(coordCount - 1, 0)),
            )
            val prev = out.lastOrNull()
            if (prev != null && joins(prev, step)) {
                out[out.lastIndex] = prev.copy(meters = prev.meters + step.meters, seconds = prev.seconds + step.seconds)
            } else {
                out += step
            }
        }
        return out
    }

    fun shifted(steps: List<WalkStep>, by: Int): List<WalkStep> = steps.map { it.copy(pathIndex = it.pathIndex + by) }

    private fun joins(prev: WalkStep, next: WalkStep): Boolean =
        prev.kind == WalkStepKind.PATH && next.kind == WalkStepKind.PATH &&
            prev.level == WalkLevel.SAME && next.level == WalkLevel.SAME &&
            next.turn == WalkTurn.STRAIGHT && prev.street == next.street

    private fun kind(d: PathDescriptionDto): WalkStepKind {
        val indoor = d.properties.strings("INDOOR_TYPE")
        return when {
            "LIFT" in indoor -> WalkStepKind.LIFT
            "ESCALATOR" in indoor -> WalkStepKind.ESCALATOR
            "STAIRS" in indoor -> WalkStepKind.STAIRS
            "RAMP" in indoor -> WalkStepKind.RAMP
            "TRAFFICLIGHT" in d.properties.strings("OUTDOOR_TYPE") -> WalkStepKind.LIGHTS
            else -> WalkStepKind.PATH
        }
    }

    private fun level(d: PathDescriptionDto): WalkLevel {
        val change = d.properties.strings("FLOOR_LEVEL_CHANGE_DIRECTION")
        return when {
            "UP" in change -> WalkLevel.UP
            "DOWN" in change -> WalkLevel.DOWN
            else -> WalkLevel.SAME
        }
    }

    private fun turn(name: String?): WalkTurn = WalkTurn.entries.firstOrNull { it.name == name } ?: WalkTurn.STRAIGHT
}
