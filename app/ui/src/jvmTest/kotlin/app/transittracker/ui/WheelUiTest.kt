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
}
