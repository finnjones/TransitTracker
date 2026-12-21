package app.transittracker.ui.feature.walk

import app.transittracker.ui.feature.map.BaseKind
import app.transittracker.ui.feature.map.Basemap
import app.transittracker.ui.feature.map.MapBox
import app.transittracker.ui.feature.map.MapPath
import app.transittracker.ui.feature.map.MapPoint
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

/*
 * Which streets a walk follows, crosses and leaves behind, read off the base map. Pure geometry:
 * the words are made elsewhere. All distances are metres on the ground (the map plane's unit).
 */

/** A street the path crosses, [distance] metres along it, where it crosses at [point]. */
data class Crossing(val distance: Double, val street: String, val point: MapPoint)

private val shortForms = mapOf(
    "Street" to "St", "Road" to "Rd", "Avenue" to "Ave", "Parade" to "Pde", "Lane" to "Ln",
    "Place" to "Pl", "Highway" to "Hwy", "Drive" to "Dr", "Crescent" to "Cres", "Boulevard" to "Blvd",
    "Terrace" to "Tce", "Court" to "Ct", "Square" to "Sq", "Esplanade" to "Esp",
)

/**
 * A street's name as TfNSW and signs write it short: only the last word is shortened, and only
 * for a name of two or more words that does not start with "The" ("The Avenue" stays whole).
 */
fun shortStreet(name: String): String {
    val words = name.split(' ')
    if (words.size < 2 || words[0] == "The") return name
    val short = shortForms[words.last()] ?: return name
    return (words.dropLast(1) + short).joinToString(" ")
}

/** The named streets near [path], read once from [map]. Distances are metres along [path]. */
class WalkStreets(map: Basemap, val path: MapPath) {
    /** One straight piece of a named street. [key] is its name, short and lower case, to compare by. */
    private class Seg(
        val ax: Double, val ay: Double, val bx: Double, val by: Double,
        val name: String, val key: String, val kind: BaseKind,
    ) {
        val dx = bx - ax
        val dy = by - ay
        val len = hypot(dx, dy)

        fun distanceTo(px: Double, py: Double): Double {
            val len2 = dx * dx + dy * dy
            val t = if (len2 == 0.0) 0.0 else (((px - ax) * dx + (py - ay) * dy) / len2).coerceIn(0.0, 1.0)
            return hypot(px - (ax + dx * t), py - (ay + dy * t))
        }
    }

    private val segs: List<Seg>

    init {
        val found = ArrayList<Seg>()
        val box = MapBox.around(path.points)?.grow(NEAR_BOX)
        if (box != null) {
            for (i in 0 until map.size) {
                val kind = map.kinds[i]
                if (kind != BaseKind.MAIN && kind != BaseKind.SECONDARY && kind != BaseKind.LOCAL) continue
                val name = map.nameOf(i) ?: continue
                if (!map.meets(i, box)) continue
                val key = shortStreet(name).lowercase()
                for (k in map.starts[i] until map.starts[i + 1] - 1) {
                    found += Seg(
                        map.xs[k].toDouble(), map.ys[k].toDouble(), map.xs[k + 1].toDouble(), map.ys[k + 1].toDouble(),
                        name, key, kind,
                    )
                }
            }
        }
        segs = found
    }

    /** The street the path runs along between [from] and [to], or null. */
    fun along(from: Double, to: Double): String? {
        if (segs.isEmpty() || path.points.size < 2) return null
        val a = from.coerceIn(0.0, path.length)
        val b = to.coerceIn(a, path.length)
        val samples = ArrayList<Double>()
        var d = a
        while (d < b) {
            samples += d
            d += SAMPLE_EVERY
        }
        samples += b
        val votes = HashMap<String, Int>()
        val names = HashMap<String, String>()
        for (s in samples) {
            val p = path.pointAt(s)
            val dir = directionAt(s) ?: continue
            var best: Seg? = null
            var bestDistance = ALONG_WITHIN
            for (seg in segs) {
                if (seg.len == 0.0) continue
                val dist = seg.distanceTo(p.x, p.y)
                if (dist > bestDistance) continue
                // Within 25 degrees of the path's direction, either way round.
                if (abs(seg.dx * dir.x + seg.dy * dir.y) / seg.len < COS_ALONG) continue
                best = seg
                bestDistance = dist
            }
            best?.let {
                votes[it.key] = (votes[it.key] ?: 0) + 1
                names.getOrPut(it.key) { it.name }
            }
        }
        val winner = votes.maxByOrNull { it.value } ?: return null
        return if (winner.value * 2 > samples.size) names[winner.key] else null
    }

    /**
     * Streets the path crosses, in order. [also]: a street that counts whatever its rank (the
     * stop's); it is compared through [shortStreet], ignoring case.
     */
    fun crossings(also: String? = null): List<Crossing> {
        val alsoKey = also?.let { shortStreet(it).lowercase() }
        val found = ArrayList<Pair<Crossing, String>>()
        val pts = path.points
        for (i in 0 until pts.size - 1) {
            val p = pts[i]
            val rx = pts[i + 1].x - p.x
            val ry = pts[i + 1].y - p.y
            val rLen = hypot(rx, ry)
            if (rLen == 0.0) continue
            for (seg in segs) {
                if (seg.len == 0.0) continue
                if (seg.kind == BaseKind.LOCAL && seg.key != alsoKey) continue
                val denom = rx * seg.dy - ry * seg.dx
                val sinAngle = abs(denom) / (rLen * seg.len)
                if (sinAngle < 1e-9) continue
                val qx = seg.ax - p.x
                val qy = seg.ay - p.y
                val t = (qx * seg.dy - qy * seg.dx) / denom
                val u = (qx * ry - qy * rx) / denom
                if (t < 0.0 || t >= 1.0 || u < 0.0 || u > 1.0) continue
                // Meeting it at 30 to 150 degrees.
                if (abs(rx * seg.dx + ry * seg.dy) / (rLen * seg.len) > COS_CROSS) continue
                val at = path.cumulative[i] + t * rLen
                // From 3 m on one side to 3 m on the other, measured square to the street.
                val step = SIDE / sinAngle
                val before = sideOf(seg, path.pointAt(at - step))
                val after = sideOf(seg, path.pointAt(at + step))
                if (!((before <= -SIDE + 1e-6 && after >= SIDE - 1e-6) || (before >= SIDE - 1e-6 && after <= -SIDE + 1e-6))) continue
                found += Crossing(at, seg.name, MapPoint(p.x + rx * t, p.y + ry * t)) to seg.key
            }
        }
        // A dual carriageway is two lines: crossings of one street close together are one.
        found.sortBy { it.first.distance }
        val kept = ArrayList<Crossing>()
        val lastKept = HashMap<String, Double>()
        for ((crossing, key) in found) {
            val last = lastKept[key]
            if (last != null && crossing.distance - last < ONE_CROSSING) continue
            lastKept[key] = crossing.distance
            kept += crossing
        }
        return kept
    }

    /** A street just behind the start that the path walks away from, other than [not]. */
    fun behindStart(not: String?): String? {
        if (segs.isEmpty() || path.points.size < 2) return null
        val notKey = not?.let { shortStreet(it).lowercase() }
        val start = path.pointAt(0.0)
        val later = path.pointAt(BEHIND_AFTER)
        var best: String? = null
        var bestDistance = BEHIND_WITHIN
        val atStart = HashMap<String, Double>()
        val atLater = HashMap<String, Double>()
        val names = HashMap<String, String>()
        for (seg in segs) {
            if (seg.key == notKey) continue
            atStart[seg.key] = min(atStart[seg.key] ?: Double.MAX_VALUE, seg.distanceTo(start.x, start.y))
            atLater[seg.key] = min(atLater[seg.key] ?: Double.MAX_VALUE, seg.distanceTo(later.x, later.y))
            names.getOrPut(seg.key) { seg.name }
        }
        for ((key, dStart) in atStart) {
            if (dStart > bestDistance) continue
            // Behind only if walking on takes the path clearly away from it (not along a street beside it).
            if ((atLater[key] ?: continue) < dStart + BEHIND_MARGIN) continue
            best = names[key]
            bestDistance = dStart
        }
        return best
    }

    /** The path's unit direction at [distance], skipping repeated points; null for a path with no length. */
    private fun directionAt(distance: Double): MapPoint? {
        val pts = path.points
        var i = path.segmentAt(distance)
        while (i < pts.size - 2 && pts[i].distanceTo(pts[i + 1]) == 0.0) i++
        while (i > 0 && pts[i].distanceTo(pts[i + 1]) == 0.0) i--
        val v = pts[i + 1] - pts[i]
        val len = hypot(v.x, v.y)
        return if (len == 0.0) null else MapPoint(v.x / len, v.y / len)
    }

    /** Which side of [seg]'s line [p] is on, in metres from it (negative one way, positive the other). */
    private fun sideOf(seg: Seg, p: MapPoint): Double = (seg.dx * (p.y - seg.ay) - seg.dy * (p.x - seg.ax)) / seg.len

    private companion object {
        const val NEAR_BOX = 50.0
        const val SAMPLE_EVERY = 10.0
        const val ALONG_WITHIN = 15.0
        // cos 25 degrees and cos 30 degrees.
        const val COS_ALONG = 0.9063077870366499
        const val COS_CROSS = 0.8660254037844387
        const val SIDE = 3.0
        const val ONE_CROSSING = 40.0
        const val BEHIND_WITHIN = 40.0
        const val BEHIND_AFTER = 30.0
        const val BEHIND_MARGIN = 10.0
    }
}
