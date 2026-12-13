> **Superseded.** The backend now uses the contract described in `CLAUDE.md` (`fleet/` section) and implemented in
> `fleet/model/FleetModels.kt`. This proposal is kept for history only.

# Proposal: multi-floodgate data contract

**Status: proposal, not deployed.** Nothing here has been written to Firebase, the rules, or the firmware.
The app's multi-floodgate screens (`fleet/`) run on `DemoFleetRepository` until this is approved.
The live dashboard keeps reading `/devices/floodgate01` unchanged.

Decisions already made:

- The existing unit is renamed `floodgate01` → `floodgate_01` (coordinated migration below).
- Every signed-in Email/Password user may send OPEN / CLOSE / AUTO. Roles can come later.

## Tree

```text
devices/{deviceId}                      deviceId: ^floodgate_[0-9]{2,}$
  meta/location          string ≤ 60    owner/admin console
  status/                               written by the device (ESP32), one atomic update
    heartbeatAt          server timestamp, every ≤ 5 s
    probe/wet            bool | null
    probe/fault          bool
    probe/level          0–100, device-calibrated
    probe/confirmRemaining  0–5 (s), only while confirming
    gatePosition         OPEN | CLOSING | CLOSED | OPENING | UNKNOWN
    mode                 AUTO | MANUAL
  vision/                               written by the CV service
    severity             NONE | LOW | MODERATE | HIGH | CRITICAL
    cvLevel              0–100 int
    confidence           0–1
    observedAt           server timestamp
  decision/                             written by the decision service
    phase                CLEAR | DETECTED | CONFIRMED | CLOSING | CLOSED | RECOVERING | RESET |
                         MANUAL_OVERRIDE | ALERT_ONLY | ARMED | SENSOR_FAULT | DISAGREE | SIGHTING
    severity             as vision, plus UNGRADED
    incidentId           string | null
  commands/pending                      single slot (see transaction rule)
    id                   short random id, new per command
    command              OPEN | CLOSE | AUTO
    issuedBy             "decision" | auth uid
    issuedAt / expiresAt server timestamps, expiresAt = issuedAt + 30 s
  commands/lastAck                      written by the device
    commandId, command, result (APPLIED | REJECTED | FAILED), at, latencyMs
  visionConfig/                         per device; editable by signed-in users
    low, moderate        ALERT_ONLY | ALERT_AND_ARM | AUTO_CLOSE
    minConfidence        0.50–0.95
    alertOnSightings     bool
    (HIGH, CRITICAL, UNGRADED are fixed to auto-close and not stored)
  history/probe, history/vision         optional ring of the last 20 readings, written by the decision service

incidents/{incidentId}   deviceId, openedAt, closedAt, severity
alerts/{alertId}         deviceId, incidentId?, level, title, body, at
events/{eventId}         deviceId, incidentId?, at, code, text, by, kind
deviceUids/{deviceId}/{uid}: true        admin-only allowlist for device accounts (same model as gateDeviceUids)
```

## Things the app derives itself (not stored)

- **Offline:** `now − status.heartbeatAt > 20 s` (using the server time offset). This overrides every phase.
- **Outcome unknown:** `lastAck.commandId == pending.id` with a result other than APPLIED, or `now ≥ pending.expiresAt` with no matching ack.
- **Vision freshness:** `observedAt` within 10 s.

## commands/pending: transaction rule ("manual wins")

The app writes the slot with `runTransaction`:

- A **human** command always replaces the slot, including an automatic CLOSE that is still pending.
- The **decision service** may write only when the slot is empty, expired, or already holds one of its own commands.
  A human command during an incident moves `decision/phase` to `MANUAL_OVERRIDE`. The service then stops re-closing until it receives AUTO.

## Firmware contract changes (needs your sign-off)

The current sketch writes `sensor/*`, `alerts/*`, `barrier/*` and reads `command: {barrier, id}`. The new contract needs it to:

1. Write `status/*` in one atomic update with `heartbeatAt: {".sv": "timestamp"}` at least every 5 s.
2. Read `commands/pending`, apply it once per `id`, then write `commands/lastAck` with the result. `gatePosition` must come from
   the servo's commanded angle unless a position sensor is added; the app labels it accordingly.
3. Keep its local failsafe and the 5 s confirmation; the decision service never replaces them.

## Migration floodgate01 → floodgate_01

Do these steps together, in a quiet window:

1. Deploy merged rules that allow both paths.
2. Flash the firmware with `ROOT = /devices/floodgate_01` and the new contract.
3. Switch the website and the Android `FirebaseBarrierRepository` (or its fleet replacement) to the new path.
4. Copy `meta/location`; leave `floodgate01` readable for a week, then remove it and its rules.

## Rules sketch (merge into the live rules; do not deploy this file over them)

```json
"devices": {
  ".read": "auth != null && auth.token.firebase.sign_in_provider == 'password'",
  "$deviceId": {
    "status":   { ".write": "root.child('deviceUids').child($deviceId).child(auth.uid).val() == true" },
    "commands": {
      "pending": {
        ".write": "auth != null && auth.token.firebase.sign_in_provider == 'password'",
        ".validate": "newData.hasChildren(['id','command','issuedBy','issuedAt','expiresAt']) && newData.child('issuedBy').val() == auth.uid && newData.child('command').val().matches(/^(OPEN|CLOSE|AUTO)$/)"
      },
      "lastAck": { ".write": "root.child('deviceUids').child($deviceId).child(auth.uid).val() == true" }
    },
    "visionConfig": { ".write": "auth != null && auth.token.firebase.sign_in_provider == 'password'" }
  }
}
```

The vision, decision, incidents, alerts and events paths are written by the services through the Admin SDK, which bypasses rules.
Clients get no write access to them.

## Open questions

- Who registers a new floodgate in production (the "+" card)? The demo only adds one locally.
- Push notifications (HIGH and above) need FCM and a service; not part of this app change.
- Is a camera still or stream available for "Open camera"? The storyboard's Camera screen was not built for that reason.
