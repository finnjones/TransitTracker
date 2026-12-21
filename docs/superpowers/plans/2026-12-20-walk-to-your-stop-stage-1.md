# Walk to your stop, stage 1 ("The walk, explained") Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Every walk of a planned journey is explained in words with street names and drawn on the app's map, with a way out to Google or Apple Maps.

**Architecture:** tt-server keeps the walking steps TfNSW already sends and adds them to `ItineraryLeg`. The bundled map gains street names. On the phone a pure model turns a walk leg plus the map into a `WalkPlan` (lines of words, crossings, a path), which the Journey page and a new All steps page draw. Nothing uses location in this stage.

**Tech Stack:** Kotlin Multiplatform, Compose Multiplatform, kotlinx.serialization, Ktor server, Python 3 (`tools/basemap`, `tools/fonts`).

**Spec:** `docs/superpowers/specs/2026-12-18-walk-to-your-stop-design.md`. This plan covers the "Stage 1" row of its section 5. Stages 2 (live guide) and 3 (any stop) get their own plans.

## Global Constraints

- The phone never talks to TfNSW. Steps reach it only through `POST /v1/plan`.
- `Planning.kt` field numbers are a contract: never reuse or renumber. `ItineraryLeg` uses 1–6 and 10–20; the new field is **7**.
- Old app with new server, and new app with old server, both behave as today.
- No location is read in this stage. No new permission.
- Pixel look: whole dots, no smoothing, no rounded corners, buttons at least 48 dp. Use `PixelText`, `Label`, `PixelButton`, `TtTheme` as the neighbouring screens do.
- "© OPENSTREETMAP" stays on every map that draws the base map.
- Street names are drawn only on the All steps map. No other map in the app gains them.
- Bundled map: 2.2 MB today; names may add at most 1.5 MB (file ≤ 3.7 MB).
- Recordings come from public places only, never anyone's home. No request, header or key in them.
- Links out carry only the stop's position, never the phone's.
- Work in this worktree. Commit after every task, by path. Do not push.

## Review Focus

1. A TfNSW step whose `properties` value is a list (`"INDOOR_TYPE": ["PLATFORM_WAY", "STAIRS"]`, seen twice in the recordings): it must still read as stairs, not crash or become a plain path. (Task 3)
2. A step whose `fromCoordsIndex` is past the end of the path, or missing: the leg keeps its steps with the index clamped into the path. (Task 3)
3. A walk with a path but no steps (9 of 39 recorded changes, any walk from an old server): the Journey page looks as today plus the small map; All steps shows one line, "Follow the path". (Tasks 6, 8)
4. A walk in an area with no named streets near it (a park, a station concourse, outside the map's box): no names, no crossings, no crash; unnamed steps read "Turn left". (Tasks 5, 6)
5. A street name longer than the map is wide, or six or more candidate names: at most five labels, none overlapping, none off the map; the rest are dropped. (Task 7)

## File Structure

| File | Responsibility |
|---|---|
| `shared/model/.../model/Planning.kt` (modify) | `WalkStep` and its enums; `ItineraryLeg.steps` |
| `server/planner/.../planner/WalkSteps.kt` (create) | TfNSW `pathDescriptions` → `List<WalkStep>` |
| `server/planner/.../planner/TfnswJson.kt`, `TripMapper.kt` (modify) | Read the steps; attach them to walk legs, change walks and merged walks |
| `tools/basemap/build_basemap.py`, `.../files/basemap/sydney.txt` (modify) | Street names in the bundled map (format 2) |
| `app/ui/.../feature/map/Basemap.kt` (modify) | Read formats 1 and 2; a name per feature |
| `app/ui/.../feature/walk/WalkStreets.kt` (create) | Geometry against the map: street along a stretch, crossings, street behind the start |
| `app/ui/.../feature/walk/WalkPlan.kt` (create) | `WalkPlan`, `WalkLine`, the words |
| `app/ui/.../feature/walk/WalkScene.kt` (create) | A `MapScene` for a walk; which street labels to draw |
| `app/ui/.../feature/walk/WalkStepsScreen.kt`, `WalkSamples.kt`, `WalkShots.kt` (create) | The All steps page, its sample walk and screenshots |
| `app/ui/.../feature/map/MapScene.kt`, `PixelMap.kt` (modify) | A still map; street labels |
| `app/ui/.../feature/plan/PlanModel.kt`, `JourneyScreen.kt` (modify) | Walk rows: summary, small map, SEE THE WALK |
| `app/ui/.../nav/Route.kt`, `app/RouteContent.kt`, `platform/PlatformServices.kt`, iOS services (modify) | The new route; which maps app |
| `tools/fonts/patch_pixelify.py`, three `pixelify_sans_*.ttf`, licence text (modify) | Redrawn capital C |

Paths under `app/ui/...` are `app/ui/src/commonMain/kotlin/app/transittracker/ui/`; tests mirror them under `commonTest` (or `jvmTest` where said).

---

### Task 1: Record walks to bus stops (owner step)

Needs the server's TfNSW key, so the server's owner runs it or says go. Four calls from the day's budget. Tasks 2–10 do not wait for it, except the last test of Task 3.

**Files:**
- Create: `testdata/planner/live/walk-bondi-pavilion.json`, `walk-coogee-beach.json`, `walk-centennial-park.json`, `walk-balmoral-beach.json`
- Modify: `testdata/planner/README.md` (the `live/` table)

- [ ] **Step 1: Capture.** With `bin=server/app/build/install/tt-server/bin` and `<day>` the next weekday:

```bash
$bin/tt-admin planner-capture plan -33.8907,151.2775 -33.8914,151.2476 --at <day>T08:30 testdata/planner/live/walk-bondi-pavilion.json
$bin/tt-admin planner-capture plan -33.9206,151.2573 -33.8830,151.2065 --at <day>T08:30 testdata/planner/live/walk-coogee-beach.json
$bin/tt-admin planner-capture plan -33.8913,151.2270 -33.8612,151.2108 --at <day>T08:30 testdata/planner/live/walk-centennial-park.json
$bin/tt-admin planner-capture plan -33.8258,151.2517 -33.8657,151.2062 --at <day>T08:30 testdata/planner/live/walk-balmoral-beach.json
```

- [ ] **Step 2: Check each file.** At least three must hold a journey whose first leg is a walk (product class 99 or 100) of 50 m or more followed by a bus (class 5). If fewer do, capture from another public place (a library, a park, a beach) and say which in the README.
- [ ] **Step 3: Add a row per file** to the `live/` table in `testdata/planner/README.md`: file, request, and "first walk from a coordinate to a bus stop, with `pathDescriptions`".
- [ ] **Step 4: Commit** the four files and the README: `Record four walks from public places to bus stops`.

---

### Task 2: `WalkStep` in the contract

**Files:**
- Modify: `shared/model/src/commonMain/kotlin/app/transittracker/model/Planning.kt`
- Test: `shared/model/src/commonTest/kotlin/app/transittracker/model/PlanningWalkTest.kt`

**Interfaces:**
- Produces (in `app.transittracker.model`, all `@Serializable`):

```kotlin
enum class WalkTurn { STRAIGHT, SLIGHT_LEFT, LEFT, SHARP_LEFT, SLIGHT_RIGHT, RIGHT, SHARP_RIGHT, U_TURN }
enum class WalkStepKind { PATH, STAIRS, ESCALATOR, LIFT, RAMP, LIGHTS }
enum class WalkLevel { SAME, UP, DOWN }

data class WalkStep(
    @ProtoNumber(1) val turn: WalkTurn = WalkTurn.STRAIGHT,
    @ProtoNumber(2) val kind: WalkStepKind = WalkStepKind.PATH,
    @ProtoNumber(3) val level: WalkLevel = WalkLevel.SAME,
    /** A real street or place name as the planner wrote it ("Roscoe Street"); null when it gave none. */
    @ProtoNumber(4) val street: String? = null,
    @ProtoNumber(5) val meters: Int = 0,
    @ProtoNumber(6) val seconds: Int = 0,
    /** Index into the decoded [ItineraryLeg.path] where the step starts. */
    @ProtoNumber(7) val pathIndex: Int = 0,
)
// in ItineraryLeg, after `path`:
/** WALK only: the walk in steps, in order; empty when the planner gave none. */
@ProtoNumber(7) val steps: List<WalkStep> = emptyList(),
```

- [ ] **Step 1: Write the failing tests** in `PlanningWalkTest`, with `private val json = Json { ignoreUnknownKeys = true }`:
  - `stepsSurviveJson`: a WALK leg with two steps (`WalkStep(WalkTurn.LEFT, street = "Roscoe Street", meters = 202, seconds = 182, pathIndex = 16)` and a default one) encodes and decodes to an equal leg.
  - `aLegFromAnOlderServerHasNoSteps`: encode a leg, remove the `"steps"` key from the JSON object, decode: `steps` is empty and every other field is equal.
  - `anOlderAppIgnoresSteps`: decoding the full JSON into a local `@Serializable data class OldLeg(val kind: LegKind, val durationS: Int)` succeeds.
- [ ] **Step 2: Run** `./gradlew :shared:model:jvmTest --tests '*PlanningWalkTest*'`. Expected: does not compile (`WalkStep` unresolved).
- [ ] **Step 3: Add the types and the field** exactly as in Interfaces.
- [ ] **Step 4: Run** the same command. Expected: 3 tests pass. Then `./gradlew :shared:model:jvmTest :shared:core:jvmTest`: all pass.
- [ ] **Step 5: Commit** `Add walking steps to the journey contract`.

---

### Task 3: The server keeps TfNSW's walking steps

**Files:**
- Create: `server/planner/src/main/kotlin/app/transittracker/server/planner/WalkSteps.kt`
- Modify: `.../planner/TfnswJson.kt`, `.../planner/TripMapper.kt`, `docs/transittracker-backend-plan.md` (section 5.0, the **Mapping** bullet: one sentence that walks carry steps)
- Test: `server/planner/src/test/kotlin/app/transittracker/server/planner/WalkStepsTest.kt`, and additions to `LiveCaptureTest.kt`

**Interfaces:**
- Consumes: Task 2's types.
- Produces:

```kotlin
// TfnswJson.kt
@Serializable
internal data class PathDescriptionDto(
    val turnDirection: String? = null, val manoeuvre: String? = null, val name: String? = null,
    val distance: Long? = null, val duration: Long? = null,
    val fromCoordsIndex: Int? = null, val toCoordsIndex: Int? = null,
    val properties: JsonObject? = null,
)
// LegDto gains: val pathDescriptions: List<PathDescriptionDto>? = null
/** Every string under [key]: one for a string value, each element for an array. */
internal fun JsonObject?.strings(key: String): List<String>

// WalkSteps.kt
internal object WalkSteps {
    /** [coordCount]: points in the path the indices refer to. */
    fun from(descriptions: List<PathDescriptionDto>?, coordCount: Int): List<WalkStep>
    fun shifted(steps: List<WalkStep>, by: Int): List<WalkStep>
}
```

Rules for `from`, in this order:

1. Drop an entry whose `manoeuvre` is `LEAVE`, `ENTER`, `ORIGIN` or `ENTER_CABLE_CAR` (the planner's bookkeeping: "Leave Low platform bus 379").
2. Kind: `INDOOR_TYPE` contains `LIFT` → LIFT, `ESCALATOR` → ESCALATOR, `STAIRS` → STAIRS, `RAMP` → RAMP; else `OUTDOOR_TYPE` contains `TRAFFICLIGHT` → LIGHTS; else PATH.
3. Drop an entry with `distance` 0 or missing, unless its kind is LIFT, STAIRS or ESCALATOR.
4. Level: `FLOOR_LEVEL_CHANGE_DIRECTION` `UP` / `DOWN`, else SAME.
5. Turn: `turnDirection` by name; `UNKNOWN` or anything else → STRAIGHT.
6. Street: `name` trimmed, kept only when it starts with an upper-case letter; otherwise null. (This removes "footpath", "service road", "traffic light", "pedestrian zone", "stairs downward to level -1".)
7. `meters` and `seconds` from `distance` and `duration`, never below 0. `pathIndex` = `fromCoordsIndex ?: 0`, held within `0..coordCount - 1` (0 when `coordCount` is 0).
8. Join an entry into the one before it when both are PATH, both SAME level, the later turn is STRAIGHT, and their streets are equal (two nulls are equal): add the metres and seconds, keep the earlier turn and `pathIndex`.

Wiring in `TripMapper` (`Draft` gains `val steps: List<WalkStep> = emptyList()`, copied into `leg.steps`):

- `walkLeg`: `WalkSteps.from(leg.pathDescriptions, coords.size)`.
- The walk after a ride (`embeddedWalk(... endsAtTo = false, coords = interchange coords)`): the ride leg's `pathDescriptions` against the interchange coords, but only when the interchange has two or more coords and no `toCoordsIndex` reaches past them; otherwise no steps.
- The walk before a ride (`endsAtTo = true`): no steps.
- `mergeWalks`: `prev.steps + WalkSteps.shifted(d.steps, prev.coords.size)`.
- Ride legs never get steps.

- [ ] **Step 1: Write the failing unit tests** in `WalkStepsTest`, each decoding a small JSON array with `TfnswJson.decodeFromString(ListSerializer(PathDescriptionDto.serializer()), …)`:
  - `bookkeepingAndEmptyEntriesAreDropped`: a `LEAVE` entry with distance 15, an `ENTER` with distance 0, and a `KEEP` with distance 0 and no properties → empty list.
  - `aLiftOfNoLengthIsKept`: `{"turnDirection":"UNKNOWN","manoeuvre":"UNKNOWN","name":"elevator downward to level -3","distance":0,"duration":100,"fromCoordsIndex":3,"properties":{"INDOOR_TYPE":"LIFT","FLOOR_LEVEL_CHANGE_DIRECTION":"DOWN"}}` → `listOf(WalkStep(kind = LIFT, level = DOWN, seconds = 100, pathIndex = 3))`.
  - `aListOfIndoorTypesStillReadsAsStairs` (Review Focus 1): `"properties":{"INDOOR_TYPE":["PLATFORM_WAY","STAIRS"]}`, distance 12 → kind STAIRS.
  - `trafficLightsAreACrossingWithLights`: `"OUTDOOR_TYPE":"TRAFFICLIGHT"`, name `"traffic light"`, distance 6 → kind LIGHTS, street null.
  - `genericNamesAreNotStreets`: names `"footpath"`, `"service road"`, `""` → street null; `"O'Brien Street"` kept.
  - `straightOnAlongTheSameStreetIsOneStep`: RIGHT Roscoe Street 135 m / 122 s at 16, STRAIGHT Roscoe Street 28 / 25 at 19, STRAIGHT Roscoe Street 39 / 35 at 22 → one step `WalkStep(RIGHT, street = "Roscoe Street", meters = 202, seconds = 182, pathIndex = 16)`.
  - `aTurnOrAnotherStreetStartsANewStep`: STRAIGHT Roscoe Street then LEFT Roscoe Street → two; STRAIGHT Roscoe Street then STRAIGHT Hall Street → two.
  - `anIndexPastThePathIsHeldInside` (Review Focus 2): `fromCoordsIndex` 40 with `coordCount` 29 → `pathIndex` 28; missing → 0; `coordCount` 0 → 0.
  - `shiftedMovesEveryIndex`: `shifted(listOf(WalkStep(pathIndex = 2)), 10)` → `pathIndex` 12.
- [ ] **Step 2: Run** `./gradlew :server:planner:test --tests '*WalkStepsTest*'`. Expected: does not compile.
- [ ] **Step 3: Add the DTO, `strings`, and `WalkSteps`** per Interfaces and the rules.
- [ ] **Step 4: Run** the same command. Expected: 9 tests pass.
- [ ] **Step 5: Write the failing recorded-answer tests** in `LiveCaptureTest`:
  - `` `the walk from the 379's stop to Bondi Beach has four steps` ``: in `map("trip-central-bondi-beach.json", CENTRAL, BONDI_BEACH)`, the itinerary whose last leg is a WALK with `distanceM == 456`. Its `steps` equal:

    ```kotlin
    listOf(
        WalkStep(STRAIGHT, meters = 17, seconds = 15, pathIndex = 0),
        WalkStep(LEFT, meters = 222, seconds = 199, pathIndex = 1),
        WalkStep(LEFT, street = "O'Brien Street", meters = 11, seconds = 10, pathIndex = 15),
        WalkStep(RIGHT, street = "Roscoe Street", meters = 202, seconds = 182, pathIndex = 16),
    )
    ```
    and every `pathIndex` is below `decodePolyline`'s point count for the leg's `path` (29).
  - `` `a change keeps its lift` ``: in `trip-parramatta-manly-wharf.json` (ends as the existing test "coordinate start, two train changes and a ferry" uses), some itinerary has a WALK leg directly after a T1 ride whose steps are `[WalkStep(meters = 25, seconds = 22, pathIndex = 0), WalkStep(kind = LIFT, level = DOWN, seconds = 100, pathIndex = 3), WalkStep(meters = 26, seconds = 23, pathIndex = 4)]`.
  - `` `rides never carry steps and a change without a path has none` ``: across every `trip-*.json` in `live/` that maps without error, every RIDE leg has empty `steps`, and every WALK leg whose `path` is null has empty `steps`.
  - `` `every recorded walk to a bus stop has steps` `` (needs Task 1): at least three `walk-*.json` files exist; in each that has an itinerary starting WALK (≥ 50 m) then a BUS ride, that walk has a path, at least one step, every `pathIndex` inside the path, and step seconds summing to no more than `durationS + 60`.
- [ ] **Step 6: Run** `./gradlew :server:planner:test --tests '*LiveCaptureTest*'`. Expected: the new tests fail on empty `steps` (the last fails on missing files until Task 1 is done).
- [ ] **Step 7: Wire `TripMapper`** as described, and add the sentence to the backend plan.
- [ ] **Step 8: Run** `./gradlew :server:planner:test :server:app:test`. Expected: all pass. If Task 1 is not done, `every recorded walk to a bus stop has steps` is the one failure: leave it failing, do not weaken it, and say so in the hand-over.
- [ ] **Step 9: Commit** `Keep TfNSW's walking steps on walk legs`.

---

### Task 4: Street names in the bundled map

**Files:**
- Modify: `tools/basemap/build_basemap.py`, `app/ui/src/commonMain/composeResources/files/basemap/sydney.txt`, `app/ui/.../feature/map/Basemap.kt`
- Test: `app/ui/src/commonTest/.../feature/map/BasemapTest.kt`, `app/ui/src/jvmTest/kotlin/app/transittracker/ui/BundledBasemapTest.kt`

**Interfaces:**
- Produces: file format 2. Header `TTBASEMAP 2 <south> <west> <north> <east>`. Then every distinct street name on a line of its own, `N<name>`, numbered from 0 in file order. Then features as today; a road line (`M`, `S`, `L`) with a name ends with a tab and the name's number in base 36: `L<polyline>\t1z`. (A tab cannot occur in an encoded polyline.)
- Produces: `Basemap.names: Array<String?>` (one per feature, the same `String` instance for the same name) and `fun Basemap.nameOf(i: Int): String?`. Format 1 files parse as before with every name null.

- [ ] **Step 1: Write the failing reader tests** in `BasemapTest`:
  - `format2GivesRoadsTheirNames`: text with header `TTBASEMAP 2 …`, `NRoscoe Street`, `NCampbell Parade`, `"L" + encodePolyline(road) + "\t0"`, `"M" + encodePolyline(road) + "\t1"`, `"L" + encodePolyline(road)` → kinds `[LOCAL, MAIN, LOCAL]`, `nameOf` gives `"Roscoe Street"`, `"Campbell Parade"`, `null`; `starts` is `[0, 2, 4, 6]` (the name is not read as points).
  - `anUnknownNameNumberIsNoName`: `"L" + polyline + "\tzz"` with one `N` line → `nameOf(0)` is null and the road is still there.
  - `format1StillParses`: the existing `parsesEachKindIntoFlatArraysWithBoxes` text → all names null.
- [ ] **Step 2: Run** `./gradlew :app:ui:jvmTest --tests '*BasemapTest*'`. Expected: does not compile (`nameOf`).
- [ ] **Step 3: Extend `Basemap.parse`** and the class per Interfaces. Any header version other than 1 or 2 → null.
- [ ] **Step 4: Run** the same command. Expected: all `BasemapTest` tests pass.
- [ ] **Step 5: Change the script.** `read_roads` yields `(rank, xy, name)` with `name = wy.tags.get("name")` (stripped; empty → None). `main` writes header version 2, then one `N` line per distinct name in sorted order, then features; `emit` takes an optional name. Update the docstring's Output section. A name containing a tab or a line break is dropped.
- [ ] **Step 6: Rebuild the map.** Download the two inputs the script's docstring names, `pip install pyshp shapely osmium`, and run the Usage command with `--out app/ui/src/commonMain/composeResources/files/basemap/sydney.txt`. Expected: the script prints the feature counts and a size. **If the size is over 3.7 MB, stop and report the number**; the spec's cut (names only near stops) is then a decision to bring back, not one to make here.
- [ ] **Step 7: Write the bundled-map test** in `BundledBasemapTest`, `theBundledMapNamesItsStreets`: after `BasemapStore.load()`, more than 20,000 features have a name; some LOCAL feature is named `"Roscoe Street"` and has a point within 300 m of `LatLng(-33.8895, 151.2735)`; the resource text is at most 3,700,000 bytes.
- [ ] **Step 8: Run** `./gradlew :app:ui:jvmTest --tests '*Basemap*'`. Expected: pass. Then render one existing shot from `MapShots.shots` with `./gradlew :app:ui:screenshots -Pshots=<its name>` and look at it: the map is drawn as before.
- [ ] **Step 9: Commit** the script, the data file, the reader and the tests: `Put street names in the bundled map`.

---

### Task 5: Streets along, across and behind a path

**Files:**
- Create: `app/ui/.../feature/walk/WalkStreets.kt`
- Test: `app/ui/src/commonTest/.../feature/walk/WalkStreetsTest.kt`

**Interfaces:**
- Consumes: `Basemap` with names (Task 4), `MapPath`, `MapPoint` (`feature/map/MapMath.kt`).
- Produces:

```kotlin
data class Crossing(val distance: Double, val street: String, val point: MapPoint)

/** The named streets near [path], read once from [map]. Distances are metres along [path]. */
class WalkStreets(map: Basemap, val path: MapPath) {
    /** The street the path runs along between [from] and [to], or null. */
    fun along(from: Double, to: Double): String?
    /** Streets the path crosses, in order. [also]: a street that counts whatever its rank (the stop's). */
    fun crossings(also: String? = null): List<Crossing>
    /** A street just behind the start that the path walks away from, other than [not]. */
    fun behindStart(not: String?): String?
}
```

Rules (thresholds may be tuned later on real walks; these are the starting values the tests pin):

- Candidates: named `MAIN`, `SECONDARY` and `LOCAL` features whose box meets the path's box grown by 50 m.
- `along`: sample the stretch every 10 m (at least its two ends). A sample votes for the nearest candidate segment within 15 m whose direction is within 25° of the path's there, either way round. The street with more than half the votes wins; else null. Names are compared ignoring case.
- `crossings`: the path goes from 3 m or more on one side of a candidate segment to 3 m or more on the other, meeting it at 30° to 150°. Only `MAIN` and `SECONDARY` streets count, plus `also` (compared through `shortStreet`, Task 6, ignoring case). Two crossings of the same street within 40 m along the path are one (the first): a dual carriageway is two lines.
- `behindStart`: the nearest candidate other than `not` with a point within 40 m of the path's start, where the path's point at 30 m is further from it than the start is. Else null.

- [ ] **Step 1: Write the failing tests.** Build the map from text as `BasemapTest` does (format 2). A helper lays streets on a grid around `LatLng(-33.89, 151.27)`: `Roscoe Street` (LOCAL) east–west; `Campbell Parade` (MAIN) north–south crossing it at its east end; `Glenayr Avenue` (LOCAL) north–south 300 m west; a path 8 m north of Roscoe Street running west from 20 m west of Campbell Parade to 20 m west of Glenayr Avenue.
  - `aFootpathBesideAStreetTakesItsName`: `along(0.0, 200.0)` → `"Roscoe Street"`.
  - `aPathThroughAParkHasNoName`: a path 60 m north of Roscoe Street → null. A path at 45° across the grid → null.
  - `crossingALocalStreetCountsOnlyWhenItIsTheStops`: `crossings()` is empty; `crossings("Glenayr Ave")` has one, `street == "Glenayr Avenue"`, `distance` within 10 m of 272.
  - `crossingAMainRoadAlwaysCounts`: a path that starts 20 m east of Campbell Parade → one crossing of `"Campbell Parade"`.
  - `walkingAlongAStreetIsNotCrossingIt`: a path that weaves 2 m either side of Roscoe Street's line → no crossing of Roscoe Street even with `also = "Roscoe St"`.
  - `aDualCarriagewayIsOneCrossing`: two `MAIN` lines named `Anzac Parade` 12 m apart, crossed at right angles → one crossing.
  - `theStreetBehindYou`: `behindStart(not = "Roscoe Street")` → `"Campbell Parade"`; for the path reversed → null.
  - `noStreetsNoAnswers` (Review Focus 4): a map with only water, and a path outside the map's bounds → `along` null, `crossings` empty, `behindStart` null.
- [ ] **Step 2: Run** `./gradlew :app:ui:jvmTest --tests '*WalkStreetsTest*'`. Expected: does not compile.
- [ ] **Step 3: Implement `WalkStreets`** per the rules.
- [ ] **Step 4: Run** the same command. Expected: 8 tests pass.
- [ ] **Step 5: Add to `BundledBasemapTest`** `theRecordedWalkRunsAlongRoscoeStreet`: decode the 29 coordinates of the 456 m walk leg in `testdata/planner/live/trip-central-bondi-beach.json` (copy them into the test as an encoded polyline constant); with the bundled map, `along(cumulative[16], length)` → `"Roscoe Street"` (TfNSW names that stretch itself). Run `./gradlew :app:ui:jvmTest --tests '*BundledBasemapTest*'`: pass.
- [ ] **Step 6: Commit** `Find the streets a walk follows and crosses`.

---

### Task 6: The walk as lines of words

**Files:**
- Create: `app/ui/.../feature/walk/WalkPlan.kt`
- Test: `app/ui/src/commonTest/.../feature/walk/WalkPlanTest.kt`

**Interfaces:**
- Consumes: `ItineraryLeg.steps` (Task 2), `WalkStreets` (Task 5), `decodePolyline` (`shared/core`), `MapProjection.Sydney`.
- Produces:

```kotlin
enum class WalkLineKind { PATH, STAIRS, ESCALATOR, LIFT, RAMP, LIGHTS, CROSS }

data class WalkLine(
    val kind: WalkLineKind, val turn: WalkTurn, val level: WalkLevel,
    /** Short form: "Roscoe St". */
    val street: String?,
    val meters: Int,
    /** Metres along the path where the line starts. */
    val startM: Double,
)

data class WalkPlan(
    val path: MapPath, val lines: List<WalkLine>, val meters: Int, val seconds: Int,
    val toName: String, val to: LatLng,
    /** "Campbell Pde": what the first line walks away from, when known. */
    val awayFrom: String?,
    val crossings: List<Crossing>,
)

/** Null when [leg] is not a walk or has no path of two points or more. [map] null: no names are added, no crossings. */
fun walkPlan(leg: ItineraryLeg, map: Basemap?): WalkPlan?
fun shortStreet(name: String): String
/** "Glenayr Ave at Hall St" -> "Glenayr Ave"; null when the name is not of that form. */
fun stopStreet(stopName: String): String?
/** The line's sentence; [first] for the walk's first line. */
fun lineSentence(line: WalkLine, first: Boolean): String
/** The grey line under it: "Away from Campbell Pde" on the first line, else null. */
fun lineDetail(plan: WalkPlan, index: Int): String?
/** "Along Roscoe St, left into O'Brien St, then cross Glenayr Ave"; null when no line has a street. */
fun walkSummary(plan: WalkPlan): String?
```

Rules:

- `walkPlan`: `meters` = `leg.distanceM`, else the path's length; `seconds` = `leg.durationS`. One line per step, `startM` = the path's cumulative distance at `pathIndex`. A PATH step with no street takes `WalkStreets.along(startM, next line's startM)`. Streets go through `shortStreet`. After naming, a PATH line with turn STRAIGHT and the same street as the PATH line before it joins it. Crossings: `crossings(also = stopStreet(leg.to.name))`; each becomes a CROSS line (`street` = the crossed street, `meters` 0, `startM` = its distance) placed before the first line that starts after it. A leg with a path and no steps gives one PATH line, no street, the whole length (Review Focus 3).
- `shortStreet`: the last word only, and only when the name has two or more words and does not start with "The": Street→St, Road→Rd, Avenue→Ave, Parade→Pde, Lane→Ln, Place→Pl, Highway→Hwy, Drive→Dr, Crescent→Cres, Boulevard→Blvd, Terrace→Tce, Court→Ct, Square→Sq, Esplanade→Esp.
- `stopStreet`: the part before the first of ` at `, ` opp `, ` before `, ` after `, ` near `.
- `lineSentence` (exact copy):

| Line | With a street | Without |
|---|---|---|
| first PATH | Walk along Roscoe St | Follow the path |
| PATH, STRAIGHT | Continue onto Hall St | Keep going |
| PATH, LEFT / RIGHT | Left into O'Brien St | Turn left |
| PATH, SLIGHT_LEFT / _RIGHT | Bear left into O'Brien St | Bear left |
| PATH, SHARP_LEFT / _RIGHT | Sharp left into O'Brien St | Sharp left |
| PATH, U_TURN | Turn back along Roscoe St | Turn back |
| STAIRS / ESCALATOR / LIFT / RAMP | Take the stairs up · Take the escalator down · Take the lift down · Take the ramp up (no "up"/"down" when the level is SAME) | same |
| LIGHTS | Cross at the lights | same |
| CROSS | Cross Glenayr Ave | — |

- `walkSummary`: the sentences of the first three lines that have a street or are CROSS, in order; the first loses "Walk along " for "Along "; the others start lower-case; joined with ", " and the last with ", then ".

- [ ] **Step 1: Write the failing tests** in `WalkPlanTest`. A helper builds a WALK leg from points and steps (`encodePolyline`), to `LegPoint("Glenayr Ave at Hall St", …)`, and the Task 5 grid map.
  - `shortForms`: `"Roscoe Street"`→`"Roscoe St"`, `"Campbell Parade"`→`"Campbell Pde"`, `"The Avenue"`→`"The Avenue"`, `"Broadway"`→`"Broadway"`, `"Bourke Street Mall"`→`"Bourke Street Mall"`.
  - `theStopsStreet`: `"Glenayr Ave at Hall St"`→`"Glenayr Ave"`; `"Campbell Pde opp Hall St"`→`"Campbell Pde"`; `"Bondi Junction Station, Stand D"`→null.
  - `everySentence`: one assertion per cell of the table above.
  - `unnamedStepsTakeTheMapsStreet`: steps `[STRAIGHT null 280 m at 0]` on the Task 5 path → one line, street `"Roscoe St"`, and `awayFrom == "Campbell Pde"`, `lineDetail(plan, 0) == "Away from Campbell Pde"`, `lineDetail(plan, 1) == null`.
  - `theCrossingOfTheStopsStreetIsALine`: same leg → lines are `[PATH Roscoe St, CROSS Glenayr Ave]`; with the leg's end named `"Hall St at Glenayr Ave"` there is no CROSS line.
  - `namedTwiceIsOneLine`: steps `[STRAIGHT "Roscoe Street" 100 m at 0, STRAIGHT null 180 m at k]` → one PATH line of 280 m.
  - `theSummary`: lines Walk along Roscoe St / Left into O'Brien St / Cross Glenayr Ave / Turn right → `"Along Roscoe St, left into O'Brien St, then cross Glenayr Ave"`; one named line → `"Along Roscoe St"`; no named line → null.
  - `aPathWithoutSteps`: no steps → one line, `lineSentence(line, true) == "Follow the path"`, `meters` = the leg's.
  - `withoutAMap`: `walkPlan(leg, null)` keeps the server's streets, adds none, has no crossings and `awayFrom == null`.
  - `notAWalkOrNoPath`: a RIDE leg → null; a WALK with `path == null` or a one-point path → null.
- [ ] **Step 2: Run** `./gradlew :app:ui:jvmTest --tests '*WalkPlanTest*'`. Expected: does not compile.
- [ ] **Step 3: Implement** `WalkPlan.kt` per Interfaces and the rules.
- [ ] **Step 4: Run** the same command. Expected: all pass.
- [ ] **Step 5: Commit** `Turn a walk into lines of words`.

---

### Task 7: A still map of a walk, with street labels

**Files:**
- Create: `app/ui/.../feature/walk/WalkScene.kt`
- Modify: `app/ui/.../feature/map/MapScene.kt`, `app/ui/.../feature/map/PixelMap.kt`
- Test: `app/ui/src/commonTest/.../feature/walk/WalkSceneTest.kt`

**Interfaces:**
- Consumes: `WalkPlan`, `Crossing` (Tasks 5, 6); `MapScene`, `SceneLine(walk = true)`, `SceneStation(flag = …)`, `LabelPlacement.kt`.
- Produces:

```kotlin
// MapScene.kt
data class SceneStreetLabel(val name: String, val point: MapPoint)
// MapScene gains: val streetLabels: List<SceneStreetLabel> = emptyList()

// PixelMap.kt: new parameter, after showBasemap
still: Boolean = false   // no pan, zoom or taps, no zoom buttons; always fits scene.focus; the credit stays

// WalkScene.kt
/** The walk as a scene: the path as a walk line, the far end as a station with [flag], the start as the Locate ring's point. */
fun walkScene(plan: WalkPlan, flag: String?, labels: Boolean): MapScene
/** At most five, each street once: the lines' streets at the middle of their stretch, then the crossed streets 30 m along from the crossing. */
fun walkStreetLabels(plan: WalkPlan): List<SceneStreetLabel>
/**
 * Where each label goes, in order; a label left out is dropped. [sizes]: each label's width and height in px.
 * [taken]: boxes already used (station labels, badges). Uses `Box` and `slideInside` from LabelPlacement.kt.
 */
fun placeStreetLabels(labels: List<SceneStreetLabel>, sizes: List<Pair<Float, Float>>, at: (MapPoint) -> Pair<Float, Float>, taken: List<Box>, bounds: Box): List<Pair<SceneStreetLabel, Box>>
```

Drawing street labels in `PixelMap`: after the lines and before station labels, each as upper-case `Label`-style text (Silkscreen 10) on a plate of the screen colour, centred on its point. `placeStreetLabels` decides the boxes: a label that would overlap a station label, a badge, an earlier street label or the map's edge is moved inside the edge if that alone fixes it, else dropped (Review Focus 5). `walkScene` sets `focus` to the path's box grown by 40 m, and `lineWidthDots` as `JourneyMapModel` does for walks.

- [ ] **Step 1: Write the failing tests** in `WalkSceneTest`:
  - `theSceneIsThePathTheStopAndTheStart`: one `SceneLine` with `walk == true` whose single segment's path equals `plan.path`; one station at the path's end with `flag == "YOUR STOP"` and `name == plan.toName`; `you` is the path's start; `focus` contains every path point with 40 m to spare.
  - `noFlagNoLabels`: `walkScene(plan, flag = null, labels = false)` → station `flag` null, `streetLabels` empty.
  - `atMostFiveLabelsEachStreetOnce`: a plan whose lines name seven streets, one of them twice → five labels, no repeated name, in line order.
  - `crossedStreetsAreLabelled`: lines `[PATH Roscoe St, CROSS Glenayr Ave]` → labels `Roscoe St` and `Glenayr Ave`, the second within 35 m of the crossing point.
  - `aLabelWiderThanTheMapIsDropped` (Review Focus 5): bounds 300 px wide, one label 340 px wide → `placeStreetLabels` returns nothing.
  - `aLabelOverTheEdgeSlidesIn`: a 100 px label centred 20 px from the right edge → placed, its box wholly inside the bounds.
  - `overlappingLabelsKeepTheFirst`: two labels at the same point → only the first; a label over a `taken` box → dropped.
- [ ] **Step 2: Run** `./gradlew :app:ui:jvmTest --tests '*WalkSceneTest*'`. Expected: does not compile.
- [ ] **Step 3: Implement** `WalkScene.kt`, `SceneStreetLabel`, the `still` parameter and the label drawing.
- [ ] **Step 4: Run** `./gradlew :app:ui:jvmTest --tests '*WalkSceneTest*' --tests '*MapRulesTest*' --tests '*JourneyMapTest*'`. Expected: pass (the existing map tests are unchanged).
- [ ] **Step 5: Commit** `Draw a walk as a still map with street labels`.

---

### Task 8: The All steps page and the Journey page's walk rows

**Files:**
- Create: `app/ui/.../feature/walk/WalkStepsScreen.kt`, `WalkSamples.kt`, `WalkShots.kt`
- Modify: `app/ui/.../nav/Route.kt`, `app/ui/.../app/RouteContent.kt`, `app/ui/.../feature/plan/PlanModel.kt`, `JourneyScreen.kt`, `app/ui/.../gallery/Screenshots.kt`, `docs/transittracker-frontend-plan.md` (5.6 step 3: the walk rows and All steps; 4.2 screen inventory: one row)
- Test: additions to `PlanRulesTest.kt`; `app/ui/src/commonTest/.../feature/walk/WalkRowTest.kt`

**Interfaces:**
- Consumes: `walkPlan`, `walkSummary`, `lineSentence`, `lineDetail` (Task 6); `walkScene` (Task 7); `BasemapStore.state`.
- Produces:

```kotlin
// Route.kt
/** One walk of a journey, step by step. [line]: the ride it leads to ("379"), when there is one. */
@Serializable
data class WalkSteps(val leg: ItineraryLeg, val line: String? = null) : Route { override val title get() = "The walk" }

// PlanModel.kt
// Step.Walk gains  val leg: ItineraryLeg? = null   (the walk leg, when it is exactly one leg)
// Connection gains val walkLeg: ItineraryLeg? = null

// JourneyScreen.kt (internal, pure)
/** What a walk row adds: nothing when [plan] is null. The button only on the walk before the first ride, of 50 m or more. */
data class WalkRowExtras(val summary: String?, val map: Boolean, val button: String?, val opens: Boolean)
fun walkRowExtras(plan: WalkPlan?, beforeFirstRide: Boolean): WalkRowExtras

// WalkSamples.kt
object WalkSamples {
    /** The recorded 456 m Bondi walk turned round: Bondi Beach to "Glenayr Ave at Hall St", stop 202694, with its four steps reversed. */
    val toStop: ItineraryLeg
    /** [toStop], then the 379 to North Bondi leaving 9 minutes after [t0]. */
    fun journey(t0: Long): Itinerary
}
```

`walkRowExtras`: `plan == null` → `(null, false, null, false)`. Otherwise `summary = walkSummary(plan)`, `map = true`, `opens = true`, and `button = "SEE THE WALK"` only when `beforeFirstRide && plan.meters >= 50`.

`WalkSamples.toStop`: take the 29 coordinates of the 456 m walk in `trip-central-bondi-beach.json`, reverse them, and give the steps `[WalkStep(street = "Roscoe Street", meters = 202, seconds = 182, pathIndex = 0), WalkStep(LEFT, street = "O'Brien Street", meters = 11, seconds = 10, pathIndex = 12), WalkStep(RIGHT, meters = 222, seconds = 199, pathIndex = 13), WalkStep(RIGHT, meters = 17, seconds = 15, pathIndex = 27)]`, `durationS = 420`, `distanceM = 456`.

Journey page (spec 3.1): under "WALK 7 MIN · 456 M" a row shows, when its extras say so, the summary (`reading15`, reading colour), a still map 120 dp high (`walkScene(plan, flag = null, labels = false)`, `still = true`), and the button (PRIMARY, full width of the row, walker sprite before the words). A change row with a walk leg shows the summary under its words (no map, no button). Tapping the map, the button, or such a change row pushes `Route.WalkSteps(leg, line)`, `line` being the next ride's name. The row's screen-reader sentence gains the summary. The base map comes from `BasemapStore.state`; until it loads the plan is built with `map = null` and rebuilt when it arrives.

All steps page (spec 3.3), top to bottom: header with back, small line "ALL STEPS · 456 M · 7 MIN", title = `plan.toName`, the line badge when `line` is set; a still map 240 dp high (`flag = "YOUR STOP"` when `line != null`, `labels = true`); the lines as bordered rows (icon tile, `lineSentence` in `name17`, `lineDetail` in `row15` secondary, metres right-aligned, no metres on CROSS and LIGHTS), the first outlined in the text colour, scrolling; a footer with the OPEN IN MAPS button (Task 9 gives it its action; until then it is not shown). Each row is one screen-reader item: sentence, detail, "202 metres". Icons: an arrow per turn family, stairs, lift, and the three-bar crossing, added to `PixelIcons.kt` as dot-rect paths in the existing style.

`Shot` gains `val fontScale: Float = 1f`, applied where the shot's theme wrapper sets the density.

- [ ] **Step 1: Write the failing tests.**
  - `PlanRulesTest`: `walksCarryTheirLeg`: for `WalkSamples.journey(t0)`, `journeyTimeline(...).steps[1]` is a `Step.Walk` whose `leg` is `WalkSamples.toStop`; for `FakeJourneyPlanner.itineraries(t0).first()`, every `Connection.walkLeg` is the WALK leg between its two rides.
  - `WalkRowTest`: `noPlanNoExtras`; `theFirstWalkGetsTheButton` (456 m, before the first ride → `button == "SEE THE WALK"`, summary non-null, `map`, `opens`); `aShortFirstWalkHasNoButton` (40 m → `button == null`, `opens` still true); `aChangeWalkOnlyOpens` (`beforeFirstRide = false` → no button, `opens`); `aWalkWithoutStepsStillHasItsMap` (path, no steps, `map = null` basemap → `summary == null`, `map == true`).
  - `WalkRowTest.theRouteSurvivesSaving`: `Json.decodeFromString(Route.serializer(), Json.encodeToString(Route.serializer(), r))` equals `r` for `r = Route.WalkSteps(WalkSamples.toStop, "379")` (routes are saved with the back stack).
- [ ] **Step 2: Run** `./gradlew :app:ui:jvmTest --tests '*PlanRulesTest*' --tests '*WalkRowTest*'`. Expected: does not compile.
- [ ] **Step 3: Implement** the model changes, `WalkSamples`, the route and `RouteContent` entry, `walkRowExtras`, the Journey page rows and `WalkStepsScreen`.
- [ ] **Step 4: Run** the same command. Expected: pass.
- [ ] **Step 5: Add shots** in `WalkShots.shots` (registered beside `PlanShots.shots` in `Screenshots.kt`): `walk-steps`, `walk-steps-day` (`DayColors`), `walk-steps-large` (`fontScale = 2f`), `walk-steps-no-steps` (the sample with `steps = emptyList()`), `walk-steps-change` (the sample with `line = null`), `plan-journey-walk` and `plan-journey-walk-large` (`Route.JourneyDetail` of `WalkSamples.journey`, the second at `fontScale = 1.3f`).
- [ ] **Step 6: Run** `./gradlew :app:ui:screenshots -Pshots=walk-steps,walk-steps-day,walk-steps-large,walk-steps-no-steps,walk-steps-change,plan-journey-walk,plan-journey-walk-large,plan-journey,plan-journey-work` and open each PNG in `app/ui/build/screenshots/`. Check: nothing clipped or overlapping; at most five street labels on the map and none on the small map; the credit on both maps; `walk-steps-no-steps` reads "Follow the path"; `plan-journey` and `plan-journey-work` (no paths in their sample data) are unchanged from before this task.
- [ ] **Step 7: Run** `./gradlew :app:ui:jvmTest`. Expected: all pass. Update the two sections of the front-end plan.
- [ ] **Step 8: Commit** `Show the walk on the Journey page and on an All steps page`.

---

### Task 9: OPEN IN MAPS

**Files:**
- Create: `app/ui/.../feature/walk/WalkLinks.kt`
- Modify: `app/ui/.../platform/PlatformServices.kt`, `app/ui/src/iosMain/.../platform/IosPlatformServices.kt`, `WalkStepsScreen.kt`, `docs/privacy-policy.md`
- Test: `app/ui/src/commonTest/.../feature/walk/WalkLinksTest.kt`

**Interfaces:**
- Produces:

```kotlin
// PlatformServices: which maps app OPEN IN MAPS opens. True on iOS.
val usesAppleMaps: Boolean get() = false
// FakePlatformServices: constructor parameter `override val usesAppleMaps: Boolean = false`

// WalkLinks.kt
fun walkingDirectionsUrl(to: LatLng, apple: Boolean): String
```

- [ ] **Step 1: Write the failing tests** in `WalkLinksTest`:
  - `google`: `walkingDirectionsUrl(LatLng(-33.888744, 151.270553), apple = false)` == `"https://www.google.com/maps/dir/?api=1&destination=-33.888744,151.270553&travelmode=walking"`.
  - `apple`: the same position, `apple = true` == `"https://maps.apple.com/directions?destination=-33.888744,151.270553&mode=walking"`.
  - `sixDecimalsNoExponent`: `LatLng(-33.9, 151.0000001)` → `destination=-33.900000,151.000000`.
  - `theButtonOpensTheStopNotThePhone`: with `FakePlatformServices(location = LatLng(-33.0, 151.0))`, running the page's `openInMaps(plan, platform)` adds exactly one URL to `openedUrls`, equal to `walkingDirectionsUrl(plan.to, false)`, and the URL does not contain `"-33.0"`.
- [ ] **Step 2: Run** `./gradlew :app:ui:jvmTest --tests '*WalkLinksTest*'`. Expected: does not compile.
- [ ] **Step 3: Implement** `walkingDirectionsUrl`, `usesAppleMaps` (override `true` in `IosPlatformServices`), `fun openInMaps(plan: WalkPlan, platform: PlatformServices)` in `WalkStepsScreen.kt`, and show the OPEN IN MAPS button (SECONDARY, full width) in the page's footer.
- [ ] **Step 4: Run** the same command, then `./gradlew :app:ui:jvmTest` and, on a Mac, `./gradlew :app:ui:linkDebugFrameworkIosSimulatorArm64`. Expected: pass; the framework links.
- [ ] **Step 5: Privacy policy.** In `docs/privacy-policy.md`, under **Location and searches**, add: "OPEN IN MAPS opens Google Maps or Apple Maps with the position of the stop you are walking to. Your own position is not in the link; what the maps app does next is under its own privacy policy." Re-render the `walk-steps` shot and check the button.
- [ ] **Step 6: Commit** `Open a walk in Google or Apple Maps`.

---

### Task 10: Redraw the capital C

Independent of every other task; changes text across the whole app.

**Files:**
- Modify: `tools/fonts/patch_pixelify.py`, `app/ui/src/commonMain/composeResources/font/pixelify_sans_400.ttf`, `_600.ttf`, `_700.ttf`, `app/ui/src/commonMain/composeResources/files/licenses/OFL-PixelifySans.txt` (its first paragraph: "capital B, capital C, capital Z")

- [ ] **Step 1: Render the fault.** Add a shot `type-capital-c` to `WalkShots` showing, in `name17`, `row15` and `title22`: `Cross Glenayr Ave`, `Oross Glenayr Ave`, `Central · Chatswood · Coogee`, `OCO COC GCG`. Run `./gradlew :app:ui:screenshots -Pshots=type-capital-c` and keep a copy of the PNG outside the build folder (the session's scratch folder).
- [ ] **Step 2: Add `redraw_c(font)`** to the script, in the style of `redraw_z`: read the glyph's own grid from its outline (`xs`, `ys`), raise `SystemExit` on an outline it does not recognise, return False when already done. The new shape: a full-height stem on the left, a top bar and a bottom bar running the full width, each ending in a square one-cell terminal that turns in (down from the top bar, up from the bottom bar), and an open right side at least three cells tall between the terminals. No rounded corners on the right. Same advance width and left bearing as before. Call it from `main` beside the others, extend `NOTE` ("B, C, Z and round brackets redrawn"), and add a numbered paragraph to the docstring: capital C closes up and reads as an O, "Cross" looks like "Oross".
- [ ] **Step 3: Run** `python3 tools/fonts/patch_pixelify.py` (needs `fontTools`) twice. Expected: the first run reports the three files changed; the second changes nothing.
- [ ] **Step 4: Render again** and compare with the kept copy. Pass: in all three sizes "Cross" and "Oross" are plainly different words, `C` differs from `O` and from `G`, and the other letters are unchanged. Then run `./gradlew :app:ui:screenshots` in full and look through the Home, Journey and Settings shots for any line that now wraps or clips differently.
- [ ] **Step 5: Run** `./gradlew :app:ui:jvmTest`. Expected: pass. Update the licence file's first paragraph.
- [ ] **Step 6: Commit** the script, the three fonts, the licence text and the shot: `Redraw the capital C so it no longer reads as an O`.

---

### Finishing stage 1

- [ ] `./gradlew build` passes (with Task 1 done).
- [ ] On an Android phone against the real server: plan a journey from a public place that starts with a walk to a bus; the Journey page shows the summary, small map and SEE THE WALK; All steps reads sensibly against the street; OPEN IN MAPS opens walking directions to the stop.
- [ ] Hand back: what was built, the bundled map's new size, and anything in the recordings that the rules above handled badly (an unnamed stretch that should have a name, a crossing missed or invented). Those notes feed the stage 2 plan.
