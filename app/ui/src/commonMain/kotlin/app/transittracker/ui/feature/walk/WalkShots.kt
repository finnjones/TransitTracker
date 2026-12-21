package app.transittracker.ui.feature.walk

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.transittracker.ui.app.AppDeps
import app.transittracker.ui.app.AppPage
import app.transittracker.ui.app.PagePreview
import app.transittracker.ui.components.PixelText
import app.transittracker.ui.gallery.SampleData
import app.transittracker.ui.gallery.Shot
import app.transittracker.ui.nav.JourneyEnd
import app.transittracker.ui.nav.Route
import app.transittracker.ui.theme.DayColors
import app.transittracker.ui.theme.TtTheme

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

    /** Capital C beside the letters it was mistaken for, in each Pixelify weight (row15 400, name17 600, title22 700). */
    @Composable
    private fun capitalC() {
        val lines = listOf("Cross Glenayr Ave", "Oross Glenayr Ave", "Central · Chatswood · Coogee", "OCO COC GCG")
        val type = TtTheme.type
        Column(
            Modifier.fillMaxSize().background(TtTheme.colors.screen).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (style in listOf(type.name17, type.row15, type.title22)) {
                for (line in lines) PixelText(line, style = style)
            }
        }
    }

    val shots: List<Shot> = listOf(
        Shot("walk-steps") { page(steps) },
        Shot("walk-steps-day", DayColors) { page(steps) },
        Shot("walk-steps-large", fontScale = 2f) { page(steps) },
        Shot("walk-steps-no-steps") { page(steps.copy(leg = WalkSamples.toStop.copy(steps = emptyList()))) },
        Shot("walk-steps-change") { page(steps.copy(line = null)) },
        Shot("plan-journey-walk") { page(journey) },
        Shot("plan-journey-walk-large", fontScale = 1.3f) { page(journey) },
        Shot("type-capital-c", heightDp = 360) { capitalC() },
    )
}
