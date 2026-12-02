# Releasing TransitTracker on Google Play

What the code now does for a Play release, and the steps that only the account owner can take in
the Play Console, Firebase and on the server. Read section 1 (capacity) before opening the app to
the public: the free TfNSW key is the limit, not the app.

## 0. What is in the repository

| Piece | Where |
|---|---|
| `play` build flavour: the live app (same id `app.transittracker`, same server) without the GitHub self-updater, `REQUEST_INSTALL_PACKAGES` or `UPDATE_PACKAGES_WITHOUT_USER_ACTION` (Play policy forbids an app from Play updating itself any other way) | `androidApp/build.gradle.kts`, `androidApp/src/play/AndroidManifest.xml` |
| Android App Bundle | `./gradlew :androidApp:bundlePlayRelease` → `androidApp/build/outputs/bundle/playRelease/androidApp-play-release.aab` |
| CI: push a tag `v1.0.0` and the `Google Play bundle` job builds the signed bundle (version name `1.0.0`, version code the run number) as the `play-bundle` artifact | `.github/workflows/ci.yml` (`android-play`) |
| **DELETE ACCOUNT** in Settings > About (Play's account-deletion rule): the user confirms their Google account, then the server deletes every device of that account with push tokens, watches and notification history (`DELETE /v1/account`), then the account's Firestore data and the Firebase account go | `SettingsStateHolder.deleteAccount`, `FirebaseAccounts.kt`, `Stores.deleteAccount` |
| Draft privacy policy | [privacy-policy.md](privacy-policy.md) |

The `live` flavour and its GitHub releases are unchanged, for phones that already use them. A
phone cannot move from the GitHub build to the Play build in place (the signing keys differ):
uninstall the GitHub build first; saved trips come back from the account after signing in.

## 1. Can the API take the extra load?

**Not on the free TfNSW key.** It allows 60,000 calls a day and 5 a second (Bronze plan,
[API basics](https://opendata.transport.nsw.gov.au/developers/api-basics)); tt-server stops at
`TT_DAILY_CALL_BUDGET=50000` and spaces calls at 4 a second.

How calls grow with users:

- **Live feeds are shared**, so they stop growing once every feed is in use. Since
  December 2026 departure screens refresh rail every 30 s and vehicle positions every 60 s;
  tracking a service and the map stay at 15 s, and light rail is fetched per line. What that
  costs a day depends on tracking, because one person tracking one train keeps that whole feed
  at 15 s:
  - departures only, every feed all day: about **32,000** (was about 69,000);
  - public scale, with someone tracking a train and a metro service all day: about
    **45,000–50,000**;
  - someone tracking on every feed all day: the old ceiling of about 69,000.

  So at public scale live feeds still use most of the free budget. What is new is that they
  can no longer take the reserve (next point).
- **Journey planning grows with every user**: 3–7 TfNSW calls to plan one trip (place searches
  for both ends, then the plan), shared only when the same text or trip is asked within
  5 minutes / 60 s. Screens stop 10,000 calls short of the budget (`TT_RESERVED_CALLS`,
  shrinking over the day), so planning and watch notifications keep a share on a busy day.
- **At 4 calls a second** the whole server makes at most about 14,000 TfNSW calls an hour. A call
  that would queue more than 10 s is refused (live data serves its cached copy, planning says
  "try again") instead of hanging.
- **The home server**: a single SQLite connection behind one lock (every request reads it), push
  notifications sent one at a time, and timetable packs of about 8.6 MB per phone (rail 2 MB +
  bus 6.6 MB) served from the home connection behind device auth, which Cloudflare cannot cache.

Rough limits (estimates, not measurements): with a few dozen users, live feeds use about
32,000 calls and leave room for about 2,500–6,000 trip plans a day. At public scale they take
everything but the 10,000-call reserve, which is about **1,500–3,000 trip plans a day** across
all users, and departure screens go stale late in the day. The free key is enough for testing
and a small group, not for a public launch. Check the real numbers on `/status` with testers.
Before opening sign-up:

1. **Ask TfNSW for a higher limit** (OpenDataHelp@transport.nsw.gov.au). The Bronze limits are
   a default; TfNSW raises them on request. Say it is a public app, the expected users, and
   that the server caches and shares every feed.
2. **Start with a cap**: keep the allow list, or a closed test (section 2), until the budget
   use on `/status` is known with real users.
3. Code changes still worth doing before a wide launch:
   - Station and stop search on the phone from the timetable it already has, so most place
     searches need no TfNSW call (an app release).
   - Merge identical planner calls that arrive together.
   - Serve timetable packs from a CDN or object store rather than the home connection.
   - Plan the move off the home server (backend plan section 15: a small Sydney VPS, then
     Postgres).

## 2. Play Console steps

1. **Developer account.** The account holder must be 18 or over. A *personal* account created
   after November 2023 must run a **closed test with at least 12 testers for 14 days in a row**
   before it can publish to production. An *organisation* account (needs a D-U-N-S number) does
   not. Plan the launch date around this.
2. **Create the app**: name TransitTracker, default language English (Australia), app, free.
3. **Play App Signing**: on the first upload, let Google hold the app-signing key and use the
   existing release key (`ANDROID_KEYSTORE_BASE64`) as the upload key.
4. **Firebase, or Google sign-in fails for every Play install.** Under Play Console > Test and
   release > App integrity, copy the **app-signing key's SHA-1 and SHA-256**. Add both in
   Firebase > Project settings > Your apps > app.transittracker. Download `google-services.json`
   again and update the file and the `GOOGLE_SERVICES_JSON` secret.
5. **Open the server to sign-ups** when ready (after section 1): `tt-admin allow '*'` lets any
   Google account in; `tt-admin disallow '*'` closes it again. For a closed test, allow the
   testers' emails instead.
6. **Upload**: push a tag (`git tag v1.0.0 && git push origin v1.0.0`), download the `play-bundle`
   artifact from the run, and upload it to a testing track (internal, then closed).
7. **App content** (Policy > App content):
   - *Privacy policy*: a public URL for [privacy-policy.md](privacy-policy.md), once reviewed.
   - *Account deletion*: in-app (Settings > About > DELETE ACCOUNT), plus a **web URL** that
     explains how to delete (the app, or email the contact address) for people who no longer
     have the app.
   - *App access*: if sign-in stays restricted, give reviewers a Google account that is on the
     allow list; with `allow '*'`, say "Sign in with any Google account".
   - *Ads*: no. *Target audience*: 13+ or 18+ (not children). *Content rating*: fill in the IARC
     questionnaire (no objectionable content). *News app*: no. *Government app*: **no**. The app
     is not made by or for TfNSW; say so in the description.
   - *Data safety*, from what the code does:

     | Data type | Collected | Shared | Why | Optional |
     |---|---|---|---|---|
     | Precise and approximate location | Yes, processed ephemerally (not stored or logged) | Yes, with Transport for NSW to plan trips and find nearby stops | App functionality | Yes |
     | Email address, user IDs | Yes (Firebase account; the server keeps the email with each device) | No | Account management | No |
     | Other user-generated content (saved trips, places, settings), search history (recent searches) | Yes (stored in the user's account in Firestore) | No | App functionality | No |
     | Device or other IDs (random device id, push token) | Yes | No | App functionality (notifications) | No |
     | Search text typed in the planner | Yes, processed ephemerally | Yes, with Transport for NSW | App functionality | Yes |

     Data encrypted in transit: yes. Users can request deletion: yes (in the app).
8. **Store listing**: short and full description (include "Contains Transport for NSW data"
   and "Not affiliated with Transport for NSW"), a 512×512 icon, a 1024×500 feature graphic,
   and at least two phone screenshots. The `demo` flavour shows the whole app with sample data
   and is good for screenshots.

## 3. Checked already

- `targetSdk` 36, `minSdk` 26: meets Play's target API requirement for new apps in 2026.
- Permissions in the Play build: internet, network state, notifications, coarse and fine
  location (foreground only, so no background-location declaration). No install-packages
  permissions.
- Firestore rules already let a user delete only their own documents.
- Devices unseen for 90 days are deleted automatically (`prune`, daily).

## 4. Not blocking, worth doing

- **R8 is off**, so the download is larger than it needs to be. Turning it on needs keep rules
  for kotlinx.serialization, Ktor and SQLDelight, and a test of the release build.
- The repository is public, but `docs/tripview-low-level-notes.md` says it must not be in any
  public copy, nor in the history. Decide before the launch makes the repository more visible.
- An in-app link to the privacy policy (Settings > About) once its URL exists.
