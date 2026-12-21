# TransitTracker privacy policy (DRAFT)

> **Draft for review before publishing.** Written from what the code does as of November 2026
> (Play build). Fill in the bracketed items, have it checked, and publish it at a public URL
> (Google Play needs one). Update it whenever the app starts handling data differently.

Last updated: [date]

TransitTracker is a Sydney public transport app made by [developer name] ("we"). It is not made
by or affiliated with Transport for NSW. This policy explains what the app and its server
handle, why, and how to delete it. Contact: [email address].

## What we handle and why

**Your Google account.** You sign in with Google through Firebase Authentication (Google). We
receive your account id, email address and name. Our server keeps your account id and email
address with each phone you sign in on, so it knows who may use it.

**Your saved data.** Saved trips, places, display settings and recent planner searches are kept
on your phone and in your account in Google Cloud Firestore, so they come back on a new phone.
Only you can read them.

**Your phone.** Our server keeps a random device id, the app version, the platform, your
language setting, whether notifications are on, when the phone was last seen and, if you allow
notifications, a Firebase Cloud Messaging push token.

**Alerts you set up.** For "tell me if my train is late" alerts, the server keeps the stations,
days, times and lines you chose, and a history of the notifications sent (kept up to 90 days).

**Location and searches.** When you plan a trip or look for nearby stops, your position (if
you allow location) and the text you type are sent through our server to Transport for NSW's
trip planner to get the answer. We do not store or log them. Following your journey uses
location on the phone only. Location is optional; the app works without it. OPEN IN MAPS opens
Google Maps or Apple Maps with the position of the stop you are walking to. Your own position is
not in the link; what the maps app does next is under its own privacy policy.

**Server logs.** Requests are logged without query text, positions or tokens. Your IP address
is used briefly to limit abuse and is not stored.

We do not sell data, show ads, or use data for tracking or advertising.

## Who else processes it

- **Google** (Firebase Authentication, Cloud Firestore, Firebase Cloud Messaging) for sign-in,
  your saved data and notifications.
- **Transport for NSW** receives trip-planning queries (positions and search text) to answer
  them.
- **Cloudflare** carries traffic between the app and our server.

## How long we keep it

Phones not seen for 90 days are deleted from the server with their alerts. Saved data in your
account stays until you delete your account.

## Deleting your account

In the app: **Settings > About > DELETE ACCOUNT**. After you confirm your Google account, this
deletes everything the server keeps for you on every phone you used, your saved data in
Firestore, and your sign-in account. Saved trips also stay on the phone until you uninstall the
app or clear its data.

Without the app: email [email address] from the account's address and we will delete it within
[30] days.

## Children

TransitTracker is not directed at children under 13.

## Changes

We will update this page when the app changes how it handles data.
