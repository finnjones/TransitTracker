package app.transittracker.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.runComposeUiTest
import app.transittracker.ui.components.WheelColumn
import app.transittracker.ui.components.WheelFrame
import app.transittracker.ui.theme.TtTheme
import kotlin.test.Test
import kotlin.test.assertEquals

/** The time wheel column: screen readers adjust it like a slider, and a tap on a neighbour moves one step. */
@OptIn(ExperimentalTestApi::class)
class WheelUiTest {
    private fun hour(i: Int) = i.toString().padStart(2, '0')

    @Test
    fun aScreenReaderSetsTheHourLikeASlider() = runComposeUiTest {
        var picked by mutableIntStateOf(8)
        setContent {
            TtTheme {
                WheelFrame { WheelColumn(24, picked, { picked = it }, "Hour", { "$it o'clock" }) { hour(it) } }
            }
        }
        onNodeWithContentDescription("Hour").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "8 o'clock"))
        onNodeWithContentDescription("Hour").performSemanticsAction(SemanticsActions.SetProgress) { it(10f) }
        waitForIdle()
        assertEquals(10, picked)
        onNodeWithContentDescription("Hour").assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "10 o'clock"))
    }

    @Test
    fun tappingTheRowBelowMovesOneStepLater() = runComposeUiTest {
        var picked by mutableIntStateOf(8)
        setContent {
            TtTheme {
                WheelFrame { WheelColumn(24, picked, { picked = it }, "Hour", { "$it o'clock" }) { hour(it) } }
            }
        }
        // Three rows: the bottom sixth of the column is the middle of the row below the centre.
        onNodeWithContentDescription("Hour").performTouchInput { click(Offset(centerX, height * 5f / 6f)) }
        waitForIdle()
        assertEquals(9, picked)
    }

    @Test
    fun draggingTwoRowsUpMovesTwoHoursLater() = runComposeUiTest {
        var picked by mutableIntStateOf(8)
        setContent {
            TtTheme {
                WheelFrame { WheelColumn(24, picked, { picked = it }, "Hour", { "$it o'clock" }) { hour(it) } }
            }
        }
        // A slow drag (no fling) of two rows: a row is a third of the column.
        onNodeWithContentDescription("Hour").performTouchInput {
            swipe(Offset(centerX, height * 5f / 6f), Offset(centerX, height * 5f / 6f - height * 2f / 3f), durationMillis = 1_500)
        }
        waitForIdle()
        assertEquals(10, picked)
    }

    @Test
    fun aRefusedValueSettlesBackOnTheOwnersValue() = runComposeUiTest {
        val offered = mutableListOf<Int>()
        setContent {
            TtTheme {
                // The owner never moves off 8 (as when a time before now is clamped back).
                WheelFrame { WheelColumn(24, 8, { offered += it }, "Hour", { "$it o'clock" }) { hour(it) } }
            }
        }
        onNodeWithContentDescription("Hour").performTouchInput {
            swipe(Offset(centerX, height * 5f / 6f), Offset(centerX, height * 5f / 6f - height * 2f / 3f), durationMillis = 1_500)
        }
        waitForIdle()
        assertEquals(listOf(10), offered)
        mainClock.advanceTimeBy(1_000) // the column waits briefly for the owner, then settles
        waitForIdle()
        // Back on 8: a tap on the row below offers 9 again, not 11.
        onNodeWithContentDescription("Hour").performTouchInput { click(Offset(centerX, height * 5f / 6f)) }
        waitForIdle()
        assertEquals(listOf(10, 9), offered)
    }

    @Test
    fun quickTapsEachMoveOneStep() = runComposeUiTest {
        var picked by mutableIntStateOf(8)
        setContent {
            TtTheme {
                WheelFrame { WheelColumn(24, picked, { picked = it }, "Hour", { "$it o'clock" }) { hour(it) } }
            }
        }
        val hour = onNodeWithContentDescription("Hour")
        fun doubleTap(framesApart: Int) {
            mainClock.autoAdvance = false // the second tap lands while the first is still animating
            hour.performTouchInput { click(Offset(centerX, height * 5f / 6f)) }
            repeat(framesApart) { mainClock.advanceTimeByFrame() }
            hour.performTouchInput { click(Offset(centerX, height * 5f / 6f)) }
            mainClock.autoAdvance = true
            waitForIdle(); mainClock.advanceTimeBy(2_000); waitForIdle()
        }
        doubleTap(1)
        assertEquals(10, picked)
        doubleTap(10)
        assertEquals(12, picked)
        // After a drag too.
        hour.performTouchInput {
            swipe(Offset(centerX, height * 5f / 6f), Offset(centerX, height * 5f / 6f - height * 2f / 3f), durationMillis = 1_500)
        }
        waitForIdle(); mainClock.advanceTimeBy(1_000); waitForIdle()
        assertEquals(14, picked)
        doubleTap(10)
        assertEquals(16, picked)
    }

    @Test
    fun valuesSetFromOutsideAreNeverReportedBack() = runComposeUiTest {
        var picked by mutableIntStateOf(8)
        val offered = mutableListOf<Int>()
        setContent {
            TtTheme {
                WheelFrame { WheelColumn(24, picked, { offered += it; picked = it }, "Hour", { "$it o'clock" }) { hour(it) } }
            }
        }
        val hour = onNodeWithContentDescription("Hour")
        hour.performTouchInput {
            swipe(Offset(centerX, height * 5f / 6f), Offset(centerX, height * 5f / 6f - height * 2f / 3f), durationMillis = 1_500)
        }
        waitForIdle(); mainClock.advanceTimeBy(1_000); waitForIdle()
        assertEquals(listOf(10), offered)
        for (frames in listOf(12, 15, 20, 25)) {
            // The owner moves the value twice while the column is still animating (clamping, another column).
            mainClock.autoAdvance = false
            picked = 20
            repeat(frames) { mainClock.advanceTimeByFrame() }
            picked = 3
            mainClock.autoAdvance = true
            waitForIdle(); mainClock.advanceTimeBy(2_000); waitForIdle()
            assertEquals(listOf(10), offered, "after $frames frames")
            assertEquals(3, picked)
        }
        // And the column rests on 3: the row below offers 4.
        hour.performTouchInput { click(Offset(centerX, height * 5f / 6f)) }
        waitForIdle()
        assertEquals(listOf(10, 4), offered)
    }

    @Test
    fun quickScreenReaderStepsAreNotUndone() = runComposeUiTest {
        var picked by mutableIntStateOf(8)
        setContent {
            TtTheme {
                WheelFrame { WheelColumn(24, picked, { picked = it }, "Hour", { "$it o'clock" }) { hour(it) } }
            }
        }
        val hour = onNodeWithContentDescription("Hour")
        hour.performTouchInput {
            swipe(Offset(centerX, height * 5f / 6f), Offset(centerX, height * 5f / 6f - height * 2f / 3f), durationMillis = 1_500)
        }
        waitForIdle(); mainClock.advanceTimeBy(1_000); waitForIdle()
        assertEquals(10, picked)
        mainClock.autoAdvance = false
        hour.performSemanticsAction(SemanticsActions.SetProgress) { it((picked + 1).toFloat()) }
        repeat(14) { mainClock.advanceTimeByFrame() }
        hour.performSemanticsAction(SemanticsActions.SetProgress) { it((picked + 1).toFloat()) }
        mainClock.autoAdvance = true
        waitForIdle(); mainClock.advanceTimeBy(2_000); waitForIdle()
        assertEquals(12, picked)
    }

    @Test
    fun aSidewaysDragDoesNotStopTheColumnFollowingItsValue() = runComposeUiTest {
        var picked by mutableIntStateOf(8)
        setContent {
            TtTheme {
                WheelFrame { WheelColumn(24, picked, { picked = it }, "Hour", { "$it o'clock" }) { hour(it) } }
            }
        }
        val hour = onNodeWithContentDescription("Hour")
        hour.performTouchInput { swipe(Offset(left + 2f, centerY), Offset(right - 2f, centerY), durationMillis = 500) }
        waitForIdle(); mainClock.advanceTimeBy(1_000); waitForIdle()
        assertEquals(8, picked)
        picked = 15 // from outside: the column follows, so dragging two rows lands on 17
        waitForIdle(); mainClock.advanceTimeBy(1_000); waitForIdle()
        hour.performTouchInput {
            swipe(Offset(centerX, height * 5f / 6f), Offset(centerX, height * 5f / 6f - height * 2f / 3f), durationMillis = 1_500)
        }
        waitForIdle(); mainClock.advanceTimeBy(1_000); waitForIdle()
        assertEquals(17, picked)
    }
}
