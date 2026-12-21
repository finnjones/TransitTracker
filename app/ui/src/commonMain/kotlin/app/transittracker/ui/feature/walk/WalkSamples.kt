package app.transittracker.ui.feature.walk

import app.transittracker.core.decodePolyline
import app.transittracker.core.encodePolyline
import app.transittracker.model.Itinerary
import app.transittracker.model.ItineraryLeg
import app.transittracker.model.LatLng
import app.transittracker.model.LegKind
import app.transittracker.model.LegPoint
import app.transittracker.model.Mode
import app.transittracker.model.WalkStep
import app.transittracker.model.WalkTurn

/** A recorded walk to a bus stop, for screenshots and tests. */
object WalkSamples {
    private const val MIN = 60_000L

    /**
     * The 456 m walk from the stop "Glenayr Ave at Hall St" to Bondi Beach in
     * testdata/planner/live/trip-central-bondi-beach.json (the last leg of the first journey, 29
     * coordinates), in the recorded order: stop to beach.
     */
    const val RECORDED_PATH = "r{ymE{_hz[XTDGDIBE@C@C@CT_@@GAULgI?G@EDIBGOMlCsEBGHEHKP[DETa@BM@M?GCE]S"

    private val STOP = LatLng(-33.888744, 151.270553)
    private val BEACH = LatLng(-33.890062, 151.274627)
    private val NORTH_BONDI = LatLng(-33.8855, 151.2820)

    /**
     * The recorded 456 m Bondi walk turned round: Bondi Beach to "Glenayr Ave at Hall St", stop 202694, with its four steps reversed.
     * Its own times are 0: a journey times its walks from its rides.
     */
    val toStop: ItineraryLeg = ItineraryLeg(
        kind = LegKind.WALK,
        from = LegPoint("Bondi Beach", BEACH, scheduledMs = 0),
        to = LegPoint("Glenayr Ave at Hall St", STOP, stopId = "202694", scheduledMs = 0),
        durationS = 420,
        distanceM = 456,
        path = encodePolyline(decodePolyline(RECORDED_PATH).reversed()),
        steps = listOf(
            WalkStep(street = "Roscoe Street", meters = 202, seconds = 182, pathIndex = 0),
            WalkStep(WalkTurn.LEFT, street = "O'Brien Street", meters = 11, seconds = 10, pathIndex = 12),
            WalkStep(WalkTurn.RIGHT, meters = 222, seconds = 199, pathIndex = 13),
            WalkStep(WalkTurn.RIGHT, meters = 17, seconds = 15, pathIndex = 27),
        ),
    )

    /** [toStop], then the 379 to North Bondi leaving 9 minutes after [t0]. */
    fun journey(t0: Long): Itinerary {
        val depart = t0 + 9 * MIN
        return Itinerary(
            "walk-sample-${t0 / MIN}",
            listOf(
                toStop,
                ItineraryLeg(
                    LegKind.RIDE,
                    LegPoint("Glenayr Ave at Hall St", STOP, stopId = "202694", scheduledMs = depart),
                    LegPoint("North Bondi", NORTH_BONDI, scheduledMs = depart + 6 * MIN),
                    durationS = 6 * 60,
                    mode = Mode.BUS, routeName = "379", headsign = "North Bondi", routeColor = "00B5EF", stopCount = 5,
                ),
            ),
        )
    }
}
