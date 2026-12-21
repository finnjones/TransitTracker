# Walk to your stop: design

18 Dec 2026. Status: waiting for approval. Mockups (private):
https://claude.ai/artifact/57qYKEN3sMXofvBSdzMQX6

## 1. Why

TransitTracker works well once you are at the stop, or when you know the way. When you do not know
the area, the app gives a stop's name, "WALK 7 MIN" and "456 M", and nothing about where that is.
The walk to the first stop is not drawn on any map in the app, and walks between two rides are
drawn as one straight dashed line.

**Success:** standing somewhere unfamiliar, you can open a journey, walk to the right pole on the
right side of the road, and know the whole way whether you will make the bus, without leaving the
app.

### Goals

- Say how to walk to the stop, in words that use street names.
- Draw the real walking path on the app's own map, with you on it.
- Help with the last 50 metres: which side of the road, and what the sign says.
- Keep the bus's live time and your margin in view throughout.
- Offer a way out to Google or Apple Maps at any point.

### Not in this work

- Live guidance to anything but a bus or coach stop. Walks to stations, light rail stops and
  wharves get the words, the drawn path and OPEN IN MAPS. Finding a platform needs a different last
  stage (an entrance, not a pole) and GPS is poor indoors, so it would be its own piece of work.
- Live guidance for walks between two rides, or from the last stop to the destination. They get the
  same words and the same drawn path, but no live guide.
- Directions inside stations, beyond the words TfNSW gives ("Take the escalator up").
- Spoken directions, camera (AR) directions, and guidance with the phone locked or the app hidden.
- Step-free routing. Steps that are stairs say so.
- Walking without a connection, except for a walk already loaded.

### What would make it a failure

- Sending you confidently to the wrong side of the road. When the app is not sure, it says so.
- Telling you to look at the phone in the middle of a crossing.
- Asking for background location.

## 2. Approaches considered

| Approach | For | Against |
|---|---|---|
| 1. A button that opens Google or Apple Maps | Days of work; very good directions | You leave the app and lose the live bus time; the last 50 m is still yours to solve |
| **2. A walking guide inside the app (chosen)** | Directions, live bus and stop sign in one place; uses paths TfNSW already sends us; looks like the rest of the app | More work; street names have to be added to our map |
| 3. Google's or Apple's directions drawn on our map | Best directions data | Ruled out: their terms do not allow it on a map that is not theirs |

Approach 1 is kept inside approach 2, as the OPEN IN MAPS button.

## 3. What the user sees

Street names in these examples are real; times are made up.

### 3.1 Journey page

The walk to the first stop gains:

- a one-line summary: "Along Roscoe St, left into O'Brien St, then cross Glenayr Ave";
- a small still map of the path;
- one button, when the walk has a path and is 50 m or longer:
  - **TAKE ME THERE** opens the guide: the first ride is a bus or coach and you leave within the hour;
  - **SEE THE WALK** opens All steps: any other first ride, or a journey later than that.

In stage 1, before the guide exists, the button is always SEE THE WALK.

Walks between rides, and the last walk, gain the summary line and open All steps when tapped. A walk
with no steps looks as it does today.

TAKE ME THERE and GO are separate: looking at the walk issues no ticket. But GO keeps the walk: the
ticket stores the journey's walks, so TAKE ME THERE is also on the ticket's card on Home until the
first ride leaves. If the ticket rolls on to a later run from the same stop, the walk still holds;
if the next run leaves from another stop, the button goes.

### 3.2 The guide

One page with three stages. It moves between them by itself.

**Setting off and on the way** (one layout):

- The map fills the upper half. It turns so the street you are on now points up, and turns again
  only when you start a new step, never continuously. A small N mark shows north.
- On the map: the path still to walk, the part walked (dimmed), you, the stop with a YOUR STOP
  flag, the bus's way in to the stop in its line colour, and names of the streets that matter (3.5).
- Under it: a big arrow and the current step, with the distance left in that step; THEN and the
  next step; the countdown to the bus; the margin; ALL STEPS and OPEN IN MAPS.
- The first step never relies on you knowing which way you face. It names the street and what you
  walk away from or towards: "Walk along Roscoe St, away from Campbell Pde".

**Find the sign** (the last 50 m):

- A closer map, the crossing in words if there is one, and a panel THE SIGN SHOULD SAY with the stop
  name, the stop number, and the bus and where it is going.
- SEE THE STOP opens Street View at the stop in the browser.
- I'M AT THE STOP closes the guide and goes back to the page it was opened from.

**You should be there** (within 20 m of the stop, with a fix good to 20 m or better): the heading
becomes "You should be at the stop". Nothing closes by itself.

### 3.3 All steps

The whole walk as a list, each step with an icon, a sentence and metres, the current one outlined,
and a still map with north up. OPEN IN MAPS and BACK TO MAP. This page works without location.

### 3.4 The margin

Margin = the bus's expected departure, minus now, minus the time left to walk. It uses the app's
existing rule for changes (frontend plan 5.6):

| Margin | Words | Colour |
|---|---|---|
| 3 minutes or more | 4 MIN TO SPARE | Green |
| 0 to under 3 minutes | 2 MIN TO SPARE | Amber |
| Under 0, bus not yet gone | 1 MIN SHORT · NEXT 379 08:30 | Red |

The mockups show "2 MIN TO SPARE" in green. That is a mistake in the mockups: it will be amber.
The next service is named only when the phone's timetable knows it. The app says "MISSED BY 1 MIN"
for a lost change; here you can still run for it, so the words differ on purpose.

Time left to walk = the walk's whole time × (seconds in the steps left ÷ seconds in all steps), part
of a step counting by distance. At the start this equals the time the Journey page counts back
from, so LEAVE IN and the margin always agree. It includes waits for lifts. Any padding in TfNSW's
time (one 134 m walk is given 300 s, its steps 144 s) runs off evenly along the way. With no step
times, distance is used instead.

### 3.5 Street names on the map

Only names that help are drawn: the streets in the steps, the streets the path crosses, and the
street the stop is on. At most five, each once, moved or dropped rather than overlapping. No street
names appear on the app's other maps in this work.

### 3.6 When things go wrong

| Situation | What happens |
|---|---|
| Location not allowed | The guide opens with the whole path, no dot, and a button to allow it. Steps are moved by hand with the arrow |
| Only approximate location, or fixes worse than 50 m | As above, with "Your position is too rough to follow you" |
| More than 100 m from every part of the path when the guide opens (the journey starts somewhere else) | "You are not at the start of this walk", the whole path, and OPEN IN MAPS. Guiding begins when you come within 40 m of the path, at any point on it |
| No fix yet, or the last is over 20 s old | The dot goes hollow; the step stays as it was |
| More than 40 m off the path for 3 good fixes in a row, after having been on it | "You have left the path". Until stage 3: the path stays, with OPEN IN MAPS. From stage 3: a new path is fetched, at most once every 30 s |
| Bus cancelled | A red strip: "379 CANCELLED", with the next one if known. The walk carries on |
| Bus has left | "THE 379 HAS LEFT", with the next one if known |
| Offline | The walk carries on; the bus time is marked as the app marks stale data today |
| Walk has a path but no steps | Map, dot and distance; the step reads "Follow the path" |

### 3.7 Accessibility

- A new step is announced to the screen reader, once. The map is one item with a sentence.
- One short vibration 25 m before a turn or crossing, following the existing haptics setting.
  Nothing vibrates or changes size while you are on a crossing.
- Colour never carries meaning alone; buttons are at least 48 dp; layouts hold at font scale 2.0
  (the map gives up height first).
- Reduce motion: the map cuts to its new direction rather than turning.
- The screen stays on while the guide is open and you have moved in the last 2 minutes.
- Capital C in the pixel font reads as an O ("Oross Glenayr Ave"). It is redrawn with the script
  that already redraws B and Z (`tools/fonts/patch_pixelify.py`). This changes the whole app.

## 4. How it works

### 4.1 Steps from the server

TfNSW already sends walking steps (`pathDescriptions`); the server throws them away. In the recorded
live answers every walk checked had them. The server will trim them and add a list to
`ItineraryLeg` under a new field number (7):

`WalkStep`: turn (straight, slight/normal/sharp left or right, U-turn), kind (path, stairs,
escalator, lift, ramp, crossing with lights), up or down, street name or null, metres,
seconds, and the index on the path where it starts.

Rules, in the server:

- Drop the planner's bookkeeping entries ("Leave Low platform bus 379", "Enter ...") and other zero-length
  steps, but never a lift, stairs or an escalator: a recorded lift is 0 m and 100 s.
- Keep only real street names. "footpath", "service road", "traffic light" and the like become null.
- Join steps that carry straight on along the same street.
- For a change, TfNSW puts the steps on the ride before it, and the path in `interchange`. Read them
  from there: 30 of the 39 changes recorded have steps. The other nine have a two-point path at
  most, and stay a straight line with no steps.
- When two walks are merged, join their steps and move the second's path positions along.
- Short forms ("Street" to "St") are made on the phone, not the server.

Old app with new server, and new app with old server, both behave as today.

### 4.2 Street names on the phone

TfNSW leaves much of a walk unnamed: in two recorded walks, names covered 47% and 71% of the
distance. The bundled map gets names so the phone can fill the gaps:

- `tools/basemap/build_basemap.py` writes OSM street names; the file header goes to version 2, and
  the reader accepts 1 and 2.
- The file is 2.2 MB today. Budget for names: 1.5 MB more. If it goes over, drop names from streets
  further than 1 km from any stop.
- An unnamed step takes the name of a street it runs along (within 15 m and 25 degrees for most of
  its length). Otherwise it stays unnamed: "Turn left", "Follow the path".

### 4.3 Crossings and the side of the road

TfNSW does not list ordinary crossings. The phone works them out: the path crosses the centre line
of a named street and continues on the other side. A crossing step is added only for the main and
secondary roads crossed, and for the street the stop is on.

"Your stop is on the far side" is said only when two independent checks agree:

1. The path crosses the stop's street before reaching the stop.
2. The bus's direction there puts the stop on that side (buses stop on their left).

If they disagree, or either is unknown: "Check the sign: stops on both sides can share a name."

GPS is never used to decide the side of the road.

### 4.4 Following you

- A new `PlatformServices` call gives a stream of fixes about every 2 seconds while the guide is on
  screen (Android `LocationManager`, iOS `CLLocationManager`, "while using the app" only). It stops
  when the app is hidden.
- The fix is matched to the path with the snapping the app already has for vehicles, and does not
  jump backwards for a poor fix.
- A step is done when you are within 10 m of its end. A crossing is different: it is done only once
  you are 5 m past its far side. Until then the step and the map's direction stay as they are, and
  nothing is announced or vibrates, so nothing asks for your attention on the road.
- The phone's compass is not used: its error is large in city streets, and the map turns by step.
- Following (`JourneyFollower`) is untouched and keeps its own polling.

All of this is a pure state machine, (walk, fixes, bus, time) to what the page shows, so it can be
tested by replaying recorded walks with no phone. The bus is optional from the start, because
stage 3 also walks you to a stop with no bus chosen.

### 4.5 The map

The map camera gains a direction (today it is always north up) used only by the guide and its small
maps. The pixel look stays: whole dots, no smoothing. The OpenStreetMap credit stays on every map.

The existing journey map, opened from Home, knows only a trip's rides. For a ticket it draws the
walks the ticket stores (stage 2). For a saved route it keeps today's straight dashes.

### 4.6 A walk for any stop (stage 3)

Saved routes remember stops, not walks, so they need a walk from where you are now. So does a ticket
when you have moved since it was issued:

- `POST /v1/walk`, from a position to a stop, answering one walk leg with steps. Same key, quota,
  limits and no-logging rules as `/v1/plan`; cached for 60 s.
- TAKE ME THERE then also appears on a saved route's card on Home (next to leave-by, before the
  first ride) and on a bus stop tapped on the map, when the stop is between 50 m and 3 km away.
- A stop tapped on the map has no bus chosen: no countdown, margin or bus line. The sign panel shows
  the name, the number and the lines that stop there, and the side of the road is always "check the
  sign".
- With this, a walk is also refreshed when you leave the path.

**Not yet known:** how to ask TfNSW for only a walk in Sydney. Stage 3 starts by testing, with the
real key, in this order: (a) `itOptionsActive=1&computeMonomodalTripPedestrian=true`; (b) excluding
every mode; (c) an ordinary request, taking the walk-only journey if one comes back (one recorded
request, in Melbourne, did this). If none works, the fallback is an open-source walking router
(Valhalla) on the home server, which is a separate decision to bring back first.

### 4.7 Links out

- Android: `https://www.google.com/maps/dir/?api=1&destination=LAT,LON&travelmode=walking`
- iOS: `https://maps.apple.com/directions?destination=LAT,LON&mode=walking`
- Street View: `https://www.google.com/maps/@?api=1&map_action=pano&viewpoint=LAT,LON`

Only the stop's position is in the link, never yours.

### 4.8 Privacy

Stages 1 and 2 send nothing new: your position while walking stays on the phone. Stage 3 sends your
position to TfNSW through our server when you press TAKE ME THERE on a saved route, and when you
leave the path. The privacy policy gets a sentence for that, and one for the links out.

## 5. Order of work

Each stage is useful by itself and ships by itself.

| Stage | What you get |
|---|---|
| 1. The walk, explained | Steps from the server, street names, crossings, the summary and small map on the Journey page, All steps, OPEN IN MAPS, the redrawn C |
| 2. The live guide | TAKE ME THERE on the Journey page and on tickets, following you, the turning map, the margin, Find the sign, SEE THE STOP, a ticket's real walks on its journey map |
| 3. Any stop, any time | Walks for saved routes, tickets and stops on the map; a new path when you stray |

Street names were going to be last. They move to stage 1 because the directions depend on them.

## 6. Testing

- Server: the recorded answers in `testdata/planner/live/` give expected steps. Only one of them
  starts with a walk before a ride (134 m, to Parramatta Station), so stage 1 begins by recording
  three or four walks from public places (a library, a park, a beach) to bus stops, never from
  anyone's home. `tt-admin planner-capture plan` does this. It needs the server's TfNSW key, so it
  runs on the server, by its owner or with their go-ahead; each walk is one call from the day's
  budget.
- Phone: naming, crossings and the side of the road are tested on those recordings; the guide by
  replaying fixes along them: on time, late, off the path, poor fixes, no fixes.
- Screens: the app's screenshot set, light and dark, font scales 1.0, 1.3 and 2.0.
- On foot, before stage 2 is called done: five real walks to stops, at least two with the stop on
  the far side. Pass: right pole, right side, no wrong instruction, each time.
- iPhone: the app there still runs on demo data, so the guide is built for both but walked on
  Android. On iPhone it is checked in the simulator with a simulated walk.

## 7. Risks

| Risk | What we do |
|---|---|
| TfNSW's path ends on the wrong side or a short way off | The sign panel and "check the sign"; the five walks on foot |
| GPS among tall buildings | Wide tolerances, no side-of-road claims from GPS, the arrow moves steps by hand |
| Street names make the app too big | The budget and the cut in 4.2 |
| No walk-only answer from TfNSW | Only stage 3 depends on it |
| Battery | Fixes only while the guide is on screen |

## 8. Left to the builder

Names and layout of classes and files, the exact thresholds above once there are real walks to
tune them on, label placement, icon drawings, and the size of the small map.
