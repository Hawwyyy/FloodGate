# Notify function (not deployed)

Sends every new alert and event in the Realtime Database to the FCM topic `floodgate-activity` as a
high-priority **data** message. The Android app subscribes to that topic while a signed-in account with a
dashboard role is using it, and builds the notification itself, so channels, per-type switches,
grouping and "never twice" all apply.

| Trigger | Sends when |
| --- | --- |
| `alerts/{incidentId}` written | the alert appears, its severity changes, or it closes |
| `events/{key}` created | always (once per event) |

The payload holds the raw contract fields. The app maps them with the same code as the synced copy
(`ActivityEvents.fromPush`), so a pushed alert and its later sync are the same feed row.

Without this function the app still works: the console mirrors alerts while it is open, and a
WorkManager job checks every 15 minutes while it is closed. Android may run that job later than that
while the phone sleeps. Push is what makes closed-app alerts arrive within seconds.

## Deploy

This lives outside `functions/` (the abandoned OTP experiment) and `firebase.json` doesn't reference it,
so deploying the database rules or anything else will not deploy it by accident.

1. Upgrade the project to the Blaze plan. Cloud Functions require it.
2. `cd cloud/notifications && npm install && npm test`
3. Add the codebase to `firebase.json`, keeping the `database` entry as it is:
   `"functions": [{ "source": "cloud/notifications", "codebase": "notify" }]`
   Then deploy only this codebase: `firebase deploy --only functions:notify --project floodgate-c7bb3`.
   Do **not** run `firebase deploy --only database`: `database.rules.json` is out of date (see CLAUDE.md).
4. If the database isn't in `us-central1`, set the region on both triggers.

No database rules change is needed: the function runs as admin, and topic delivery needs no stored tokens.

## Privacy note

A topic reaches every phone subscribed to it. The app subscribes only after sign-in with a role and
unsubscribes on sign-out, but a removed user's phone keeps receiving until it next opens the app. If
that matters, switch to per-user tokens stored under a rules-protected path.
