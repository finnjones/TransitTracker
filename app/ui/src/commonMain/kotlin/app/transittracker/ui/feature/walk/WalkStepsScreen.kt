package app.transittracker.ui.feature.walk

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.transittracker.model.WallClock
import app.transittracker.model.WalkTurn
import app.transittracker.ui.app.LocalAppDeps
import app.transittracker.ui.components.ButtonKind
import app.transittracker.ui.components.PageHeader
import app.transittracker.ui.components.PixelButton
import app.transittracker.ui.components.PixelIcon
import app.transittracker.ui.components.PixelIconButton
import app.transittracker.ui.components.PixelIconData
import app.transittracker.ui.components.PixelIcons
import app.transittracker.ui.components.PixelText
import app.transittracker.ui.components.RouteBadge
import app.transittracker.ui.components.SolidDivider
import app.transittracker.ui.components.pixelBorder
import app.transittracker.ui.components.pixelFill
import app.transittracker.ui.feature.map.BasemapStore
import app.transittracker.ui.feature.map.PixelMap
import app.transittracker.ui.motion.flapRow
import app.transittracker.ui.nav.LocalNavigator
import app.transittracker.ui.nav.Route
import app.transittracker.ui.platform.PlatformServices
import app.transittracker.ui.theme.TtTheme
import kotlin.math.roundToInt

/** All steps (design 3.3): one walk as a list of lines under a still map with its street names. */
@Composable
fun WalkStepsScreen(route: Route.WalkSteps) {
    val nav = LocalNavigator.current
    val basemap by BasemapStore.state.collectAsState()
    LaunchedEffect(Unit) { BasemapStore.load() }
    val plan = remember(route.leg, basemap) { walkPlan(route.leg, basemap) }
    if (plan == null) {
        // Only a walk with a path opens this page; a route restored from elsewhere may not have one.
        Column(Modifier.fillMaxSize().background(TtTheme.colors.screen)) {
            PageHeader(route.title, onBack = { nav.back() })
            PixelText(
                "This walk has no path to show.", Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                TtTheme.type.reading15, TtTheme.colors.textSecondary,
            )
        }
        return
    }
    val deps = LocalAppDeps.current
    WalkStepsPage(
        plan, route.line, route.lineColor, deps.clock, onBack = { nav.back() },
        onOpenInMaps = if (opensInMaps(route.leg)) ({ openInMaps(plan, deps.platform) }) else null,
    )
}

/** OPEN IN MAPS: walking directions to the stop. The link carries the stop's position, never the phone's. */
fun openInMaps(plan: WalkPlan, platform: PlatformServices) {
    platform.openUrl(walkingDirectionsUrl(plan.to, platform.usesAppleMaps))
}

/** The map's height: 240 dp, giving up height as the text grows (design 3.7), never under 120 dp. */
internal fun allStepsMapHeightDp(fontScale: Float): Int = (240f / fontScale).roundToInt().coerceAtLeast(120)

/** [onOpenInMaps] null: no OPEN IN MAPS footer (the walk does not end at a stop). */
@Composable
fun WalkStepsPage(
    plan: WalkPlan, line: String?, lineColor: String?, clock: WallClock, onBack: () -> Unit,
    onOpenInMaps: (() -> Unit)? = null,
) {
    val c = TtTheme.colors
    val fontScale = LocalDensity.current.fontScale
    val minutes = (plan.seconds + 59) / 60
    val scene = remember(plan, line) { walkScene(plan, flag = if (line != null) "YOUR STOP" else null, labels = true) }
    Column(Modifier.fillMaxSize().background(c.screen)) {
        Row(
            Modifier.fillMaxWidth().flapRow(0).padding(start = 12.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PixelIconButton(PixelIcons.ChevronLeft, "Back", onBack)
            Column(
                Modifier.weight(1f).semantics(mergeDescendants = true) { heading() },
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                PixelText(
                    "ALL STEPS · ${plan.meters} M · $minutes MIN",
                    style = TtTheme.type.section.copy(fontSize = TtTheme.type.label10.fontSize), color = c.textSecondary,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    PixelText(plan.toName, Modifier.weight(1f, fill = false), TtTheme.type.title20, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (line != null) RouteBadge(line, lineColor, null)
                }
            }
        }
        SolidDivider()
        PixelMap(
            scene, clock, mapSentence(plan, line),
            Modifier.fillMaxWidth().height(allStepsMapHeightDp(fontScale).dp).flapRow(1),
            still = true,
        )
        SolidDivider()
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(plan.lines) { i, walkLine -> LineRow(plan, i, walkLine, Modifier.flapRow(2 + i)) }
        }
        if (onOpenInMaps != null) {
            SolidDivider()
            PixelButton(
                onOpenInMaps,
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                ButtonKind.SECONDARY,
                contentDescription = "Open in maps",
            ) { color -> PixelText("OPEN IN MAPS", style = TtTheme.type.label12Bold, color = color, textAlign = TextAlign.Center, maxLines = 1) }
        }
    }
}

private fun mapSentence(plan: WalkPlan, line: String?): String =
    "Map of the walk to ${plan.toName}" + (if (line != null) ", where you catch the $line" else "")

/** CROSS and LIGHTS have no length of their own. */
private fun WalkLine.showsMeters(): Boolean = kind != WalkLineKind.CROSS && kind != WalkLineKind.LIGHTS

@Composable
private fun LineRow(plan: WalkPlan, index: Int, line: WalkLine, modifier: Modifier) {
    val c = TtTheme.colors
    val sentence = lineSentence(line, first = index == 0)
    val detail = lineDetail(plan, index)
    val meters = if (line.showsMeters()) line.meters else null
    val spoken = listOfNotNull(sentence, detail, meters?.let { if (it == 1) "1 metre" else "$it metres" }).joinToString(", ")
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp)
            .pixelBorder(if (index == 0) c.text else c.divider)
            .padding(horizontal = 12.dp, vertical = 8.dp)
            .clearAndSetSemantics { contentDescription = spoken },
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).pixelFill(c.raised).pixelBorder(c.divider), contentAlignment = Alignment.Center) {
            PixelIcon(lineIcon(line), tint = c.text)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            PixelText(sentence, style = TtTheme.type.name17)
            if (detail != null) PixelText(detail, style = TtTheme.type.row15, color = c.textSecondary)
        }
        if (meters != null) PixelText("$meters M", style = TtTheme.type.row15Strong, maxLines = 1)
    }
}

/** The icon of a line: its turn for a path, else what it is. */
private fun lineIcon(line: WalkLine): PixelIconData = when (line.kind) {
    WalkLineKind.STAIRS, WalkLineKind.ESCALATOR -> PixelIcons.Stairs
    WalkLineKind.LIFT -> PixelIcons.Lift
    WalkLineKind.CROSS, WalkLineKind.LIGHTS -> PixelIcons.Crossing
    WalkLineKind.PATH, WalkLineKind.RAMP -> when (line.turn) {
        WalkTurn.STRAIGHT -> PixelIcons.TurnStraight
        WalkTurn.LEFT, WalkTurn.SLIGHT_LEFT, WalkTurn.SHARP_LEFT -> PixelIcons.TurnLeft
        WalkTurn.RIGHT, WalkTurn.SLIGHT_RIGHT, WalkTurn.SHARP_RIGHT -> PixelIcons.TurnRight
        WalkTurn.U_TURN -> PixelIcons.TurnBack
    }
}
