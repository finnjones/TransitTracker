# Time Wheel Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace the plus/minus time steppers on Plan a journey and the commute alert editor with scroll wheels.

**Architecture:** One reusable `WheelColumn` (LazyColumn + snap fling) and `WheelFrame` in `components/`. Pure, tested functions turn wheel positions into valid times; the screens wire columns to state-holder setters that clamp.

**Tech Stack:** Kotlin 2.4, Compose Multiplatform 1.12.2 (foundation only, no Material), kotlinx-datetime 0.8, kotlin.test, compose ui-test (JVM).

**Spec:** `docs/superpowers/specs/2026-12-16-time-wheel-design.md`

## Global Constraints

- `commonMain`: no `java.*`, no Material, colours and type from `TtTheme`; keep compiling for Android and iOS.
- Rows 48 dp (touch target); three visible rows.
- Plan: minutes in fives, never before the current five minutes, at most a week ahead.
- Alerts: quarter hours, end at most 23:45 (`WINDOW_END_MAX_SECS`), start at least 15 min before end.
- Hour labels: "08" for H24, "8 AM" / "12 PM" for H12.
- Test command: `./gradlew --console=plain -Ptt.android=false :app:ui:jvmTest` (from repo root).

## Review Focus

1. Scrolling into the past on today: the wheel settles back on the earliest valid time (UI re-syncs when the clamped value differs). Pinned by the `fromWheel` clamp test and the wheel re-sync on `selected` change.
2. Day 7 near midnight: a time later than now + one week clamps to the latest. Pinned in Task 1.
3. Alert From moved past Until: Until is pushed along, keeping the window length, capped at 23:45. Pinned in Task 1.
4. 12-hour clock: 0 -> "12 AM", 12 -> "12 PM". Pinned in Task 1.
5. Screen readers: each column is adjustable with slider semantics; setting progress selects the index. Pinned in Task 2.

---

### Task 1: Pure wheel maths

**Files:**
- Modify: `app/ui/src/commonMain/kotlin/app/transittracker/ui/format/Time.kt`, `.../feature/plan/PlanTime.kt`, `.../feature/notify/NotifyModel.kt`
- Test: `app/ui/src/commonTest/kotlin/app/transittracker/ui/FormatTest.kt`, `.../feature/plan/PlanRulesTest.kt`, `.../NotifyRulesTest.kt`

**Interfaces (produces):**
- `fun hourLabel(hour: Int, format: ClockFormat): String`
- `data class WheelTime(val day: Int, val hour: Int, val minute: Int)` (day = days after today, minute multiple of 5); `const val WHEEL_DAYS = 8`
- `fun wheelTime(pickedMs: Long, nowMs: Long, zone: TimeZone): WheelTime`
- `fun fromWheel(w: WheelTime, nowMs: Long, zone: TimeZone): Long` (clamped like `stepTime`)
- `fun wheelDays(nowMs: Long, zone: TimeZone): List<String>` (WHEEL_DAYS labels via `dayWords`)
- `fun windowWithStart(startSecs: Int, endSecs: Int, newStart: Int): Pair<Int, Int>` / `fun windowWithEnd(startSecs: Int, endSecs: Int, newEnd: Int): Pair<Int, Int>`

- [ ] Tests: `hourLabel(8, H24) == "08"`, `hourLabel(0, H12) == "12 AM"`, `hourLabel(12, H12) == "12 PM"`, `hourLabel(20, H12) == "8 PM"`. With now = 07:38 Sydney: `wheelTime(07:40) == WheelTime(0, 7, 40)`; `fromWheel(WheelTime(1, 9, 15)) == tomorrow 09:15`; `fromWheel(WheelTime(0, 6, 0)) == 07:35` (earliest); `fromWheel(WheelTime(7, 23, 55)) == floorToStep(now + week)`; `wheelDays(now)[0..1] == ["TODAY","TOMORROW"]`, size 8. Window: `windowWithStart(7h, 7h45, 17h) == 17h to 17h45`; `windowWithStart(7h, 8h, 23h45) == 23h30 to 23h45`; `windowWithEnd(7h, 8h, 6h) == 5h to 6h`; `windowWithEnd(7h, 8h, 0) == 0 to 15min`; values off the quarter hour floor onto it.
- [ ] Run, expect FAIL (unresolved references). Implement. Run, expect PASS. Commit.

### Task 2: WheelColumn and WheelFrame

**Files:** Create `app/ui/src/commonMain/kotlin/app/transittracker/ui/components/Wheel.kt`; test `app/ui/src/jvmTest/kotlin/app/transittracker/ui/WheelUiTest.kt`; modify `gallery/ComponentGallery.kt`, `app/README.md`.

**Interfaces (produces):**
- `@Composable fun WheelColumn(count: Int, selected: Int, onSelected: (Int) -> Unit, label: String, spoken: (Int) -> String, modifier: Modifier = Modifier, style: TextStyle = TtTheme.type.title20, text: (Int) -> String)`
- `@Composable fun WheelFrame(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit)` (height 3 rows, band behind the centre row)
- `val WheelRowHeight = 48.dp`

Approach: `LazyColumn` with `contentPadding(vertical = WheelRowHeight)`, `rememberSnapFlingBehavior(state, SnapPosition.Center)`; centred index from `layoutInfo.visibleItemsInfo` nearest the viewport centre; report `onSelected` when scrolling stops and the centred index changed; `LaunchedEffect(selected)` animates to `selected` when idle and different; tapping a row animates to it. Semantics: `clearAndSetSemantics { contentDescription = label; stateDescription = spoken(selected); progressBarRangeInfo(selected, 0..count-1, steps); setProgress { onSelected(it.roundToInt()) } }`.

- [ ] Tests: setting progress to 10 on "Hour" calls `onSelected(10)`; tapping the row below the centre calls `onSelected(selected + 1)`; the node's state description is the spoken value.
- [ ] Run FAIL, implement, run PASS, add a gallery sample and the README line, commit.

### Task 3: Plan a journey wheel

**Files:** Modify `feature/plan/PlanJourneyScreen.kt` (WhenSection), `PlanJourneyStateHolder.kt`, `PlanTime.kt`; test `commonTest/.../plan/PlanStateHoldersTest.kt`, `PlanRulesTest.kt`.

- Holder: `fun setPickedTime(ms: Long)` = clamp via `stepTime(ms, 0, now)`.
- Screen: `WheelFrame { day column (weight 1.5, wheelDays), hour (24, hourLabel), ":" , minute (12, i*5 padded) }`; each column's `onSelected` builds a `WheelTime` from current `wheelTime(...)` and calls `holder.setPickedTime(fromWheel(...))`.
- Remove `canStepBack` / `canStepForward` (no longer used) and their assertions.
- [ ] Test: `setPickedTime(now - 1h)` yields the earliest time; `setPickedTime(tomorrow 09:15)` reaches `find()` as `timeMs`. Run FAIL, implement, PASS, commit.

### Task 4: Commute alert From / Until wheels

**Files:** Modify `feature/notify/WatchEditorScreen.kt`, `WatchEditorStateHolder.kt`, `NotifyModel.kt`; test `commonTest/.../WatchEditorStateHolderTest.kt`, `NotifyRulesTest.kt`.

- Holder: `fun setStart(secs: Int)` / `fun setEnd(secs: Int)` via `windowWithStart` / `windowWithEnd`. Actions: `setStart: (Int) -> Unit`, `setEnd: (Int) -> Unit` replace `stepStart` / `stepEnd`; drop `steppedStart`, `steppedEnd` and the `canStart*` / `canEnd*` flags if nothing else uses them.
- Screen: a Row of two labelled `WheelFrame`s (FROM, UNTIL), each hour (24) ":" minute (4 x 15).
- [ ] Test: `setStart(17h)` on a 07:00–07:45 window gives 17:00–17:45. Run FAIL, implement, PASS, commit.

### Task 5: Verify and ship

- [ ] Full `:app:ui:jvmTest` passes; render the plan and notify screenshots and look at them; push `claude/sweet-maxwell-gxl39l`.
