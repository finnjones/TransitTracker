package app.transittracker.ui.feature.walk

import app.transittracker.core.encodePolyline
import app.transittracker.model.LatLng
import app.transittracker.ui.feature.map.Basemap
import app.transittracker.ui.feature.map.MapPath
import app.transittracker.ui.feature.map.MapPoint
import app.transittracker.ui.feature.map.MapProjection

/**
 * Small made-up maps for the walk tests. Positions are metres east ([x]) and south ([y]) of
 * [origin], a corner of Bondi; north is negative y.
 */
object WalkTestMaps {
    val origin: MapPoint = MapProjection.Sydney.project(LatLng(-33.89, 151.27))

    /** A street of base map kind [kind] (the file's letter: M, S, L, W) through [points] (x, y metres from [origin]). */
    class Street(val name: String?, val kind: Char, val points: List<Pair<Double, Double>>)

    fun at(x: Double, y: Double): MapPoint = MapPoint(origin.x + x, origin.y + y)

    /** The map text (format 2) of [streets], and the map read from it. */
    fun basemap(streets: List<Street>): Basemap {
        val names = streets.mapNotNull { it.name }.distinct()
        val text = buildString {
            appendLine("TTBASEMAP 2 -34.20 150.55 -33.40 151.40")
            for (n in names) appendLine("N$n")
            for (s in streets) {
                val line = s.kind + encodePolyline(s.points.map { (x, y) -> MapProjection.Sydney.unproject(at(x, y)) })
                appendLine(if (s.name == null) line else line + "\t" + names.indexOf(s.name).toString(36))
            }
        }
        return checkNotNull(Basemap.parse(text))
    }

    fun path(vararg points: Pair<Double, Double>): MapPath = MapPath(points.map { (x, y) -> at(x, y) })

    /**
     * Roscoe Street (LOCAL) east to west, ending at Campbell Parade (MAIN) which runs north to
     * south at x = 0; Glenayr Avenue (LOCAL) runs north to south 300 m west of it.
     */
    val gridStreets = listOf(
        Street("Roscoe Street", 'L', listOf(-400.0 to 0.0, 0.0 to 0.0)),
        Street("Campbell Parade", 'M', listOf(0.0 to -200.0, 0.0 to 200.0)),
        Street("Glenayr Avenue", 'L', listOf(-300.0 to -200.0, -300.0 to 200.0)),
    )

    val gridMap: Basemap by lazy { basemap(gridStreets) }

    /**
     * The standard walk: [north] m north of Roscoe Street, running west from x = [fromX] to
     * x = [toX]. By default it starts 20 m west of Campbell Parade and ends 20 m west of Glenayr
     * Avenue, 300 m long, with Glenayr Avenue 280 m along it.
     */
    fun standardPath(fromX: Double = -20.0, toX: Double = -320.0, north: Double = 8.0): MapPath =
        path(fromX to -north, toX to -north)
}
