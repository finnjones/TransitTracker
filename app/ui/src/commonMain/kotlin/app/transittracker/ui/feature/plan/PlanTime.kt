package app.transittracker.ui.feature.plan

import app.transittracker.model.PlanTimeKind
import app.transittracker.ui.format.formatClock
import app.transittracker.ui.format.formatDayDate
import app.transittracker.ui.settings.ClockFormat
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atTime
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/*
 * The When part of Plan a journey (plan 5.6 step 1): LEAVE NOW, LEAVE AT or ARRIVE BY a time.
 * Times are set on a wheel (day, hour, minute in fives), never before the current five minutes,
 * at most a week ahead.
 */

enum class WhenKind(val label: String) { NOW("LEAVE NOW"), LEAVE_AT("LEAVE AT"), ARRIVE_BY("ARRIVE BY") }

const val TIME_STEP_MINUTES = 5
private const val MIN = 60_000L
private const val STEP = TIME_STEP_MINUTES * MIN
private const val WEEK = 7 * 24 * 60 * MIN

fun floorToStep(ms: Long): Long = ms - ms.mod(STEP)

/** The next five-minute mark after [nowMs] ("07:38" -> "07:40"): the first LEAVE AT / ARRIVE BY time. */
fun initialPickedTime(nowMs: Long): Long = floorToStep(nowMs) + STEP

/** [pickedMs] moved by [deltaMinutes], kept between the current five minutes and a week ahead. */
fun stepTime(pickedMs: Long, deltaMinutes: Int, nowMs: Long): Long {
    val earliest = floorToStep(nowMs)
    val latest = floorToStep(nowMs + WEEK)
    return (floorToStep(pickedMs) + deltaMinutes * MIN).coerceIn(earliest, latest)
}

// ---------------------------------------------------------------- the wheel

/** Today and the seven days after it: the wheel's day column. */
const val WHEEL_DAYS = 8

/** A position of the time wheel: [day] days after today, [hour], and [minute] (a multiple of five). */
data class WheelTime(val day: Int, val hour: Int, val minute: Int)

/** Where the wheel stands for [pickedMs]. */
@OptIn(ExperimentalTime::class)
fun wheelTime(pickedMs: Long, nowMs: Long, zone: TimeZone): WheelTime {
    val t = Instant.fromEpochMilliseconds(pickedMs).toLocalDateTime(zone)
    val today = Instant.fromEpochMilliseconds(nowMs).toLocalDateTime(zone).date
    return WheelTime(today.daysUntil(t.date).coerceIn(0, WHEEL_DAYS - 1), t.hour, t.minute - t.minute % TIME_STEP_MINUTES)
}

/**
 * The time a wheel position stands for, kept between the current five minutes and a week ahead.
 * When the clocks go back, a time that comes twice is its first occurrence unless that has passed.
 */
@OptIn(ExperimentalTime::class)
fun fromWheel(w: WheelTime, nowMs: Long, zone: TimeZone): Long {
    val today = Instant.fromEpochMilliseconds(nowMs).toLocalDateTime(zone).date
    val local = today.plus(w.day, DateTimeUnit.DAY).atTime(w.hour, w.minute)
    val first = local.toInstant(zone).toEpochMilliseconds()
    // The same wall-clock time again, after a shift back of up to two hours (in quarter hours).
    val again = (1..8).map { first + it * 15 * MIN }.firstOrNull { Instant.fromEpochMilliseconds(it).toLocalDateTime(zone) == local }
    val ms = if (again != null && first < floorToStep(nowMs)) again else first
    return stepTime(ms, 0, nowMs)
}

/** The day column's words: "TODAY", "TOMORROW", "FRI 13 NOV", ... */
fun wheelDays(nowMs: Long, zone: TimeZone): List<String> =
    List(WHEEL_DAYS) { dayWords(fromWheelUnclamped(it, nowMs, zone), nowMs, zone) }

@OptIn(ExperimentalTime::class)
private fun fromWheelUnclamped(day: Int, nowMs: Long, zone: TimeZone): Long {
    val today = Instant.fromEpochMilliseconds(nowMs).toLocalDateTime(zone).date
    return today.plus(day, DateTimeUnit.DAY).atTime(12, 0).toInstant(zone).toEpochMilliseconds()
}

/** The request's time and kind: null (now) for LEAVE NOW. */
fun planTime(kind: WhenKind, pickedMs: Long): Pair<Long?, PlanTimeKind> = when (kind) {
    WhenKind.NOW -> null to PlanTimeKind.DEPART_AT
    WhenKind.LEAVE_AT -> pickedMs to PlanTimeKind.DEPART_AT
    WhenKind.ARRIVE_BY -> pickedMs to PlanTimeKind.ARRIVE_BY
}

/** "TODAY", "TOMORROW", or "FRI 13 NOV". */
@OptIn(ExperimentalTime::class)
fun dayWords(ms: Long, nowMs: Long, zone: TimeZone): String {
    val day = Instant.fromEpochMilliseconds(ms).toLocalDateTime(zone).date
    val today = Instant.fromEpochMilliseconds(nowMs).toLocalDateTime(zone).date
    return when (today.daysUntil(day)) {
        0 -> "TODAY"
        1 -> "TOMORROW"
        else -> formatDayDate(ms, zone)
    }
}

/**
 * The options header line (Options mockup): "LEAVING NOW · 07:38", "LEAVE AT 08:15",
 * "ARRIVE BY 09:00 · TOMORROW".
 */
fun whenWords(timeMs: Long?, kind: PlanTimeKind, nowMs: Long, zone: TimeZone, format: ClockFormat): String {
    if (timeMs == null) return "LEAVING NOW · " + formatClock(nowMs, zone, format)
    val head = if (kind == PlanTimeKind.ARRIVE_BY) "ARRIVE BY " else "LEAVE AT "
    val day = dayWords(timeMs, nowMs, zone)
    return head + formatClock(timeMs, zone, format) + if (day == "TODAY") "" else " · $day"
}
