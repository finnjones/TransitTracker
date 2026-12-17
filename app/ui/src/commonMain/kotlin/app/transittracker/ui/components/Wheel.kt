package app.transittracker.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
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
import kotlinx.coroutines.launch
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
    // Only a move the user made is reported: a finger on the column, then the fling it started.
    // The column's own settling (and a scroll stopped by a tap) never reports a passing row.
    var touching by remember { mutableStateOf(false) }
    var userMoved by remember { mutableStateOf(false) }
    // Bumped after each value offered to the owner, so the column settles on what it accepted.
    var offered by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    fun offer(i: Int) {
        if (i != currentSelected) currentOnSelected(i)
        offered++
    }

    // Report the row a user's drag or fling comes to rest on.
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.collect { moving ->
            if (!moving && userMoved && !touching) {
                userMoved = false
                offer(centred)
            }
        }
    }
    suspend fun settleOn(i: Int) {
        if (touching || userMoved || centred == i) return
        if (reduceMotion) state.scrollToItem(i) else state.animateScrollToItem(i)
    }
    // Follow the owner's value at once when it changes (from this column or from outside)...
    LaunchedEffect(target) { settleOn(target) }
    // ...and after an offer, give the owner a moment, then settle on what it holds (it may have
    // clamped or refused the value, leaving [target] where it was).
    LaunchedEffect(offered) {
        if (offered == 0) return@LaunchedEffect
        delay(SETTLE_MS)
        settleOn(currentSelected)
    }
    // A light tick for each row that passes the middle under the user's finger or fling.
    val haptics = LocalHapticFeedback.current
    val hapticsOn by rememberUpdatedState(TtTheme.motion.haptics)
    LaunchedEffect(state) {
        snapshotFlow { centred }.collect {
            if (hapticsOn && (touching || userMoved)) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    LazyColumn(
        modifier
            .height(WheelRowHeight * VISIBLE_ROWS)
            .clearAndSetSemantics {
                contentDescription = label
                stateDescription = spoken(target)
                progressBarRangeInfo = ProgressBarRangeInfo(target.toFloat(), 0f..last.toFloat(), (count - 2).coerceAtLeast(0))
                setProgress { value ->
                    offer(value.roundToInt().coerceIn(0, last))
                    true
                }
            }
            // Seen before the list's own scrolling (Initial pass). A tap steps from the current
            // value by the rows between it and the middle, so quick taps each count even while
            // the column is still moving; a drag beyond the touch slop is the user's own move.
            .pointerInput(last) {
                val row = WheelRowHeight.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    touching = true
                    var dragged = false
                    var upAt: Offset? = null
                    try {
                        while (true) {
                            val change = awaitPointerEvent(PointerEventPass.Initial).changes.firstOrNull { it.id == down.id } ?: break
                            if (!dragged && (change.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                dragged = true
                                userMoved = true
                            }
                            if (!change.pressed) {
                                upAt = change.position
                                break
                            }
                        }
                    } finally {
                        touching = false
                    }
                    val at = upAt
                    if (dragged) {
                        // A drag that scrolled nothing (sideways, say) starts no fling to report.
                        scope.launch {
                            withFrameNanos {}
                            withFrameNanos {}
                            if (userMoved && !touching && !state.isScrollInProgress) {
                                userMoved = false
                                offer(centred)
                            }
                        }
                    } else if (at != null) {
                        userMoved = false
                        val rows = ((at.y - size.height / 2f) / row).roundToInt()
                        offer((currentSelected + rows).coerceIn(0, last))
                    }
                }
            },
        state = state,
        contentPadding = PaddingValues(vertical = WheelRowHeight),
        flingBehavior = fling,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(count) { i ->
            Box(Modifier.fillMaxWidth().height(WheelRowHeight), contentAlignment = Alignment.Center) {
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
