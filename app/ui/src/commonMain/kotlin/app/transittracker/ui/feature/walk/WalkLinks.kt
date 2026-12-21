package app.transittracker.ui.feature.walk

import app.transittracker.model.ItineraryLeg
import app.transittracker.model.LatLng
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * OPEN IN MAPS is offered only for a walk that ends at a stop. A journey's last walk ends at its
 * destination, which can be a saved place or the phone's own position: that never goes in a link.
 */
fun opensInMaps(leg: ItineraryLeg): Boolean = leg.to.stopId != null

/**
 * The link that opens Google Maps ([apple] false) or Apple Maps with walking directions to [to].
 * It carries the destination only: the maps app finds where the phone is itself.
 */
fun walkingDirectionsUrl(to: LatLng, apple: Boolean): String {
    val destination = "${degrees(to.lat)},${degrees(to.lon)}"
    return if (apple) {
        "https://maps.apple.com/directions?destination=$destination&mode=walking"
    } else {
        "https://www.google.com/maps/dir/?api=1&destination=$destination&travelmode=walking"
    }
}

/** Six decimals from integers, so neither the phone's locale nor float printing (exponents) shows. */
private fun degrees(value: Double): String {
    val micro = (abs(value) * 1_000_000).roundToLong()
    val sign = if (value < 0 && micro != 0L) "-" else ""
    return sign + (micro / 1_000_000) + "." + (micro % 1_000_000).toString().padStart(6, '0')
}
