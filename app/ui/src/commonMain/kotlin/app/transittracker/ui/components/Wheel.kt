package app.transittracker.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.transittracker.ui.theme.TtTheme
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/*
 * The time wheel (Plan a journey's day / hour / minute, a watch's From and Until): columns that
 * scroll and snap, three rows tall, the chosen row in the middle on a Raised band. Drag or flick a
 * column, or tap the row above or below to move one step. A screen reader adjusts each column like
 * a slider.
 */

/** One row of a wheel: a 48 dp touch target. */
val WheelRowHeight: Dp = 48.dp

private const val VISIBLE_ROWS = 3

/** How long a column waits for its owner to accept (or clamp) a new value before settling on it. */
private const val SETTLE_MS = 150L

/**
 * The frame the columns of one wheel sit in: three rows high, with the band behind the middle row.
 * Put [WheelColumn]s (with weights or widths) and separators such as ":" in [content].
 */
@Composable
fun WheelFrame(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val c = TtTheme.colors
    Box(modifier.height(WheelRowHeight * VISIBLE_ROWS)) {
        Box(
            Modifier.fillMaxWidth().height(WheelRowHeight).align(Alignment.Center)
                .pixelFill(c.raised).pixelBorder(c.divider),
        )
        Row(
            Modifier.fillMaxWidth().fillMaxHeight().padding(horizontal = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/**
 * One column of a wheel: [count] rows, [selected] in the middle. When the column comes to rest on
 * another row, [onSelected] gets its index; the owner may clamp the value, and the column then
 * settles on whatever [selected] becomes. [label] names the column for the screen reader ("Hour")
 * and [spoken] reads a row ("8 AM"); [text] is what each row shows.
 */
@Composable
fun WheelColumn(
    count: Int,
    selected: Int,
    onSelected: (Int) -> Unit,
    label: String,
    spoken: (Int) -> String,
    modifier: Modifier = Modifier,
    style: TextStyle = TtTheme.type.title20,
    text: (Int) -> String,
) {
    val c = TtTheme.colors
    val reduceMotion = TtTheme.motion.reduceMotion
    val last = (count - 1).coerceAtLeast(0)
    val target = selected.coerceIn(0, last)
    val state = rememberLazyListState(initialFirstVisibleItemIndex = target)
    val fling = rememberSnapFlingBehavior(state, SnapPosition.Center)
    val centred by remember(state) { derivedStateOf { centredIndex(state.layoutInfo) ?: state.firstVisibleItemIndex } }
    val currentSelected by rememberUpdatedState(target)
    val currentOnSelected by rememberUpdatedState(onSelected)
    var settle by remember { mutableIntStateOf(0) }

    // Report the row the column comes to rest on.
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collect { moving ->
            if (!moving && centred != currentSelected) {
                currentOnSelected(centred)
                settle++
            }
        }
    }
    // Settle on the owner's value: after a report (it may have been clamped or refused) and when
    // it changes from outside, as when another column moves the time into range.
    LaunchedEffect(target, settle) {
        if (settle > 0) delay(SETTLE_MS)
        if (!state.isScrollInProgress && centred != target) {
            if (reduceMotion) state.scrollToItem(target) else state.animateScrollToItem(target)
        }
    }
    // A light tick for each row that passes the middle while the column moves.
    val haptics = LocalHapticFeedback.current
    val hapticsOn = TtTheme.motion.haptics
    LaunchedEffect(state) {
        snapshotFlow { centred }.collect { if (hapticsOn && state.isScrollInProgress) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove) }
    }

    LazyColumn(
        modifier
            .height(WheelRowHeight * VISIBLE_ROWS)
            .clearAndSetSemantics {
                contentDescription = label
                stateDescription = spoken(target)
                progressBarRangeInfo = ProgressBarRangeInfo(target.toFloat(), 0f..last.toFloat(), (count - 2).coerceAtLeast(0))
                setProgress { value ->
                    val i = value.roundToInt().coerceIn(0, last)
                    if (i != currentSelected) currentOnSelected(i)
                    true
                }
            },
        state = state,
        contentPadding = PaddingValues(vertical = WheelRowHeight),
        flingBehavior = fling,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(count) { i ->
            val source = remember { MutableInteractionSource() }
            Box(
                Modifier.fillMaxWidth().height(WheelRowHeight)
                    .clickable(source, null) { if (i != currentSelected) currentOnSelected(i) },
                contentAlignment = Alignment.Center,
            ) {
                PixelText(text(i), style = style, color = if (i == centred) c.text else c.textSecondary, maxLines = 1)
            }
        }
    }
}

/** The row nearest the middle of the column. */
private fun centredIndex(info: LazyListLayoutInfo): Int? {
    val middle = (info.viewportStartOffset + info.viewportEndOffset) / 2
    return info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - middle) }?.index
}
