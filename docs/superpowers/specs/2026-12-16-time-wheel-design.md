# Time wheel: replace the plus/minus time steppers

## Why

Setting a time with plus/minus buttons is clunky for anything but small changes: on Plan a
journey the time moves five minutes per tap (07:40 to 09:15 is 19 taps), and the commute
alert's From / Until move fifteen minutes per tap. The owner wants large changes to be easy.

Research (wheel vs dial study, Nordic HCI; Apple HIG pickers; NN/g date input; stepper
study) points to a scroll wheel with separate columns: fastest for occasional use, the native
idiom on iOS (the app is being ported), and one flick covers a big jump. Steppers only test
well for ranges of about six values or fewer.

## Goals

- Plan a journey (LEAVE AT / ARRIVE BY): one wheel with three columns, DAY | HOUR : MINUTE,
  in place of the TIME and DAY stepper rows.
- Commute alert editor: From and Until become two HOUR : MINUTE wheels side by side, in place
  of their stepper rows.
- Drag, flick, or tap the row above / below to move one step. No pop-up, no OK button: the
  value updates when the wheel settles.
- Same rules as today. Plan: minutes in fives, never before the current five minutes, at most a
  week ahead. Alerts: quarter hours, start at least 15 min before the end, end at most 23:45.
  A wheel moved to an invalid time settles back on the nearest valid one.
- Hour column follows the clock setting: "08" (24 h) or "8 AM" (12 h).
- Pixel look from the theme; screen readers can adjust each column (slider semantics).

## Non-goals

- Typed time entry (would add a keyboard and pop-up to screens that have neither).
- "Start early" and "Late by" stay steppers: small ranges, where steppers suit.
- No change to what is sent to the planner or the server.

## Approaches

1. **Column wheel built on LazyColumn + snap fling (chosen).** Compose foundation already
   gives fling physics, snapping and nested scrolling; small code, works on JVM, Android, iOS.
2. Hand-rolled draggable column with an Animatable offset: full control, but re-implements
   fling and snapping for no gain.
3. Clock dial: slower than a wheel for first use, small touch areas, unfamiliar on iOS.

The owner approved the wheel design ("implement this change").

## Shape

- `components/Wheel.kt`: `WheelColumn` (one column: count, selected index, onSelected,
  label, spoken value, item text and style) and `WheelFrame` (draws the band across the centre
  row). Three visible rows, 48 dp each; neighbours drawn in secondary text.
- Pure maths, tested: plan wheel (`PlanTime.kt`: day/hour/minute from a time, a time from
  day/hour/minute clamped into range, the day labels); alert wheel (`NotifyModel.kt`: secs
  from hour/minute clamped for start and end).
- State holders take a whole new value (`setPickedTime`, `setStart`, `setEnd`) beside the
  existing step functions.

Builder's call: moving From past Until (or Until before From) pushes the other end along,
keeping the window's length, rather than refusing the move.

Left to the builder: exact styles and widths, so long as the day column fits "WED 16 DEC" on a
360 dp phone.
