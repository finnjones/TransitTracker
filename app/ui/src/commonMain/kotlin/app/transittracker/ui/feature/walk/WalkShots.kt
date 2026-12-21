package app.transittracker.ui.feature.walk

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import app.transittracker.ui.app.AppDeps
import app.transittracker.ui.app.AppPage
import app.transittracker.ui.app.PagePreview
import app.transittracker.ui.gallery.SampleData
import app.transittracker.ui.gallery.Shot
import app.transittracker.ui.nav.JourneyEnd
import app.transittracker.ui.nav.Route
import app.transittracker.ui.theme.DayColors

/**
 * Screenshots of the walk (All steps, and the Journey page's walk rows) with the recorded Bondi
 * walk ([WalkSamples]), on `AppDeps.fake()` at Wed 11 Nov 07:38.
 */
object WalkShots {
    private val t0 = SampleData.NOW_MS / 60_000 * 60_000

    @Composable
    private fun page(route: Route) {
        val d = remember { AppDeps.fake() }
        PagePreview(d) { AppPage(route) }
    }

    private val steps = Route.WalkSteps(WalkSamples.toStop, "379", "00B5EF")

    private val journey: Route.JourneyDetail by lazy {
        val itinerary = WalkSamples.journey(t0)
        val from = itinerary.legs.first().from
        val to = itinerary.legs.last().to
        Route.JourneyDetail(JourneyEnd(from.name, from.position), JourneyEnd(to.name, to.position), itinerary)
    }

    val shots: List<Shot> = listOf(
        Shot("walk-steps") { page(steps) },
        Shot("walk-steps-day", DayColors) { page(steps) },
        Shot("walk-steps-large", fontScale = 2f) { page(steps) },
        Shot("walk-steps-no-steps") { page(steps.copy(leg = WalkSamples.toStop.copy(steps = emptyList()))) },
        Shot("walk-steps-change") { page(steps.copy(line = null)) },
        Shot("plan-journey-walk") { page(journey) },
        Shot("plan-journey-walk-large", fontScale = 1.3f) { page(journey) },
    )
}
