package app.transittracker.ui.feature.map

/** A rectangle in screen pixels (left, top inclusive; right, bottom exclusive). */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    fun overlaps(o: Box, gap: Float = 0f): Boolean =
        left < o.right + gap && o.left < right + gap && top < o.bottom + gap && o.top < bottom + gap

    fun inside(o: Box): Boolean = left >= o.left && top >= o.top && right <= o.right && bottom <= o.bottom

    fun contains(x: Float, y: Float): Boolean = x >= left && x < right && y >= top && y < bottom
}

/** Where a label may go relative to its marker. */
enum class LabelSide { RIGHT, LEFT, BELOW, ABOVE }

/**
 * One label to place: [anchor] is its marker's box, [width] x [height] the label's size,
 * [sides] the places to try in order, [priority] lower first (your stops before the rest).
 */
data class LabelRequest(
    val id: String,
    val anchor: Box,
    val width: Float,
    val height: Float,
    val priority: Int,
    val sides: List<LabelSide> = DEFAULT_SIDES,
)

val DEFAULT_SIDES = listOf(LabelSide.RIGHT, LabelSide.LEFT, LabelSide.ABOVE, LabelSide.BELOW)

/** The box of a label of [w] x [h] on [side] of [anchor], [gap] pixels away. */
fun labelBox(anchor: Box, w: Float, h: Float, side: LabelSide, gap: Float): Box {
    val cy = (anchor.top + anchor.bottom) / 2
    val cx = (anchor.left + anchor.right) / 2
    return when (side) {
        LabelSide.RIGHT -> Box(anchor.right + gap, cy - h / 2, anchor.right + gap + w, cy + h / 2)
        LabelSide.LEFT -> Box(anchor.left - gap - w, cy - h / 2, anchor.left - gap, cy + h / 2)
        LabelSide.BELOW -> Box(cx - w / 2, anchor.bottom + gap, cx + w / 2, anchor.bottom + gap + h)
        LabelSide.ABOVE -> Box(cx - w / 2, anchor.top - gap - h, cx + w / 2, anchor.top - gap)
    }
}

/**
 * Places labels so that none collide (plan 5.5: station names that do not collide):
 *
 * 1. Requests go in [LabelRequest.priority] order (ties keep the given order).
 * 2. Each tries its sides in order; the first box that lies inside [bounds], overlaps no label
 *    already placed (with [gap] pixels clear), no marker other than its own ([markers]) and no
 *    [obstacles] (controls drawn over the map) wins. A box that runs off the edge slides along
 *    its side, by up to half its length, to come back on screen ([slideInside]): a flag over a
 *    stop near the edge stays over its stop instead of being dropped.
 * 3. A label with no free side is left out: the marker stays, the name is dropped. Zooming in
 *    makes room, so names come back.
 *
 * Returns the placed boxes by id. Pure.
 */
fun placeLabels(
    requests: List<LabelRequest>,
    bounds: Box,
    markers: List<Box> = emptyList(),
    obstacles: List<Box> = emptyList(),
    gap: Float = 4f,
): Map<String, Box> {
    val placed = LinkedHashMap<String, Box>()
    val sorted = requests.withIndex().sortedWith(compareBy({ it.value.priority }, { it.index })).map { it.value }
    for (r in sorted) {
        for (side in r.sides) {
            val b = slideInside(labelBox(r.anchor, r.width, r.height, side, gap), side, bounds) ?: continue
            if (placed.values.any { it.overlaps(b, gap) }) continue
            if (markers.any { it != r.anchor && it.overlaps(b) }) continue
            if (obstacles.any { it.overlaps(b) }) continue
            placed[r.id] = b
            break
        }
    }
    return placed
}

/**
 * [b] (a label on [side] of its marker) moved along that side, by at most half its own length,
 * so it lies inside [bounds]: across for a label above or below, up or down for one beside.
 * The label still reaches past its marker's centre. Null when no such move fits.
 */
fun slideInside(b: Box, side: LabelSide, bounds: Box): Box? {
    if (b.inside(bounds)) return b
    val across = side == LabelSide.ABOVE || side == LabelSide.BELOW
    val (lo, hi, min, max) = if (across) listOf(b.left, b.right, bounds.left, bounds.right) else listOf(b.top, b.bottom, bounds.top, bounds.bottom)
    val limit = (hi - lo) / 2
    val shift = when {
        lo < min -> min - lo
        hi > max -> max - hi
        else -> 0f
    }
    if (kotlin.math.abs(shift) > limit) return null
    val moved = if (across) b.copy(left = b.left + shift, right = b.right + shift) else b.copy(top = b.top + shift, bottom = b.bottom + shift)
    return moved.takeIf { it.inside(bounds) }
}

/** Whether the straight piece from ([x0], [y0]) to ([x1], [y1]) passes through [b]. */
fun segmentMeets(b: Box, x0: Float, y0: Float, x1: Float, y1: Float): Boolean = clip(b, x0, y0, x1, y1) != null

/** How long a stretch of the straight piece from ([x0], [y0]) to ([x1], [y1]) lies inside [b], in pixels. */
fun lengthInside(b: Box, x0: Float, y0: Float, x1: Float, y1: Float): Float {
    val (t0, t1) = clip(b, x0, y0, x1, y1) ?: return 0f
    return (t1 - t0) * kotlin.math.hypot(x1 - x0, y1 - y0)
}

/** Liang-Barsky: the part of the piece inside [b], as fractions along it; null when it misses [b]. */
private fun clip(b: Box, x0: Float, y0: Float, x1: Float, y1: Float): Pair<Float, Float>? {
    val dx = x1 - x0
    val dy = y1 - y0
    var t0 = 0f
    var t1 = 1f
    for ((p, q) in listOf(-dx to x0 - b.left, dx to b.right - x0, -dy to y0 - b.top, dy to b.bottom - y0)) {
        if (p == 0f) {
            if (q < 0f) return null
            continue
        }
        val r = q / p
        if (p < 0f) {
            if (r > t1) return null
            if (r > t0) t0 = r
        } else {
            if (r < t0) return null
            if (r < t1) t1 = r
        }
    }
    return t0 to t1
}

/**
 * [sides] with those whose label (on that side of [anchor], [gap] away, slid inside [bounds] as
 * [placeLabels] does) keeps [clearance] pixels off [line] first, in the order given; then the
 * sides that cover some of it, least covered first (by length of line under the label, grown by
 * [clearance], in whole pixels; ties in the order given). A label tries the sides in this order,
 * so it covers the line only when no clear side fits, and then as little of it as it can.
 */
fun sidesClearOf(
    anchor: Box,
    width: Float,
    height: Float,
    sides: List<LabelSide>,
    gap: Float,
    bounds: Box,
    line: List<Pair<Float, Float>>,
    clearance: Float,
): List<LabelSide> {
    if (line.size < 2) return sides
    val clear = ArrayList<LabelSide>()
    val covering = ArrayList<Pair<LabelSide, Float>>()
    for (side in sides) {
        // A side that does not fit on the map is left to placeLabels, which skips it.
        val b = slideInside(labelBox(anchor, width, height, side, gap), side, bounds)
        if (b == null) {
            clear += side
            continue
        }
        val grown = Box(b.left - clearance, b.top - clearance, b.right + clearance, b.bottom + clearance)
        val pieces = line.zipWithNext()
        if (pieces.none { (a, c) -> segmentMeets(grown, a.first, a.second, c.first, c.second) }) {
            clear += side
        } else {
            covering += side to pieces.sumOf { (a, c) -> lengthInside(grown, a.first, a.second, c.first, c.second).toDouble() }.toFloat()
        }
    }
    // Compared in whole pixels: a fraction of a pixel is rounding, not a real difference.
    return clear + covering.sortedBy { kotlin.math.round(it.second) }.map { it.first }
}

/** A street name that found room: [index] into the labels given, and its [box]. */
data class PlacedStreetLabel(val index: Int, val label: SceneStreetLabel, val box: Box)

/**
 * Where each street name goes, in order; a label left out is dropped. [sizes]: each label's width
 * and height in px. [taken]: boxes already used (station labels, badges).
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
): List<PlacedStreetLabel> {
    val placed = ArrayList<PlacedStreetLabel>()
    // Across first, with no limit up or down; then up or down within the bounds.
    val acrossOnly = Box(bounds.left, Float.NEGATIVE_INFINITY, bounds.right, Float.POSITIVE_INFINITY)
    for ((i, label) in labels.withIndex()) {
        val (w, h) = sizes.getOrNull(i) ?: continue
        val (x, y) = at(label.point)
        val centred = Box(x - w / 2, y - h / 2, x + w / 2, y + h / 2)
        val across = slideInside(centred, LabelSide.BELOW, acrossOnly) ?: continue
        val b = slideInside(across, LabelSide.RIGHT, bounds) ?: continue
        if (taken.any { it.overlaps(b) } || placed.any { it.box.overlaps(b) }) continue
        placed += PlacedStreetLabel(i, label, b)
    }
    return placed
}
