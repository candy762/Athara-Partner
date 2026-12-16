# Bluetooth proximity payments

Implements `Proximity_Payment_Design.md`. Bluetooth LE is the only payment method: the Pay button always opens the
Bluetooth card and the partner centre button always starts Bluetooth collecting. (The earlier NFC tap-to-pay flow was
removed to focus the MVP on phones without NFC.)

## Flow
1. Partner (scanning on): `POST /v1/proximity/beacon` every ~11 s, broadcasts `{handle, nonce}`; scans for payer beacons.
2. Payer: scans, takes the median RSSI of the strongest partner beacon over ~1 s, `POST /v1/proximity/intents` (amount, handle, nonce, rssi). Gets a single-use `beaconId` and broadcasts it.
3. Partner hears it, takes the median RSSI, `POST /v1/proximity/intents/claim` (beaconId, rssi). Server compares both readings: `NEAR`, `BORDERLINE`, or `TOO_FAR` (400, intent stays open for a retry).
4. Partner sees amount + payer name (+ a warning when `BORDERLINE` or reduced mode) and taps Accept (`/accept`) or Cancel (`/decline`). Money moves only in Accept, through `settle_transfer` (the only place balances change).

Reduced mode (payer phone cannot advertise): payer sends `reducedMode: true`; lower caps; the partner finds it in `GET /v1/proximity/inbox` and claims by `intentId`; always `BORDERLINE`.

## Endpoints (all need a bearer token)
| Method + path | Who | Notes |
|---|---|---|
| `POST /v1/proximity/beacon` | Partner | `{handle, nonce, expiresAt, ttlSeconds}` |
| `POST /v1/proximity/intents` | Payer | `{amountMinor, currency, merchantHandle, merchantNonce, rssi, reducedMode}` -> intent with `beaconId` |
| `POST /v1/proximity/intents/claim` | Partner | `{beaconId, rssi}` or (reduced mode) `{intentId}` |
| `GET /v1/proximity/inbox` | Partner | `{requests: [intent]}` reduced-mode requests |
| `POST /v1/proximity/intents/{id}/accept` | Partner | idempotent; moves the money |
| `POST /v1/proximity/intents/{id}/decline` | Partner | only after claiming |
| `POST /v1/proximity/intents/{id}/cancel` | Payer | while open |
| `GET /v1/proximity/intents/{id}` | Either | payer polls this |

Status values: `CREATED, CLAIMED, COMPLETED, CANCELLED, EXPIRED` (declined = `CANCELLED`).
New error codes: `TOO_FAR`, `AMOUNT_OVER_LIMIT`, `DAILY_LIMIT` (plus `INVALID_TOKEN`, `SESSION_NOT_OPEN`, `INSUFFICIENT_FUNDS`, `NOT_ALLOWED`, `NOT_FOUND`, `ALREADY_COMPLETED`).
Deviation from the design draft: claim is `POST /intents/claim` by beacon id (the partner only knows the beacon id, not the intent id).

## Beacon format (manufacturer data, company id `0xFFFF`)
Merchant `[0x11][handle 6B][nonce 8B]` (15 B). Payer `[0x12][beaconId 12B]` (13 B). Text form everywhere else: unpadded base64url (8 / 11 / 16 chars).

## Before real use
- **Calibrate** `PROXIMITY_RSSI_*` and the advertise power (`BeaconAdvertiser`, currently `TX_POWER_LOW`) on real phone pairs, with cases and different grips (design section 8). The defaults are placeholders.
- **Replace company id `0xFFFF`** (reserved for testing) with a registered id, or switch to a service UUID.
- Partner is told about reduced-mode requests by **polling** (2 s), not FCM push. Add FCM if the app is not always in front.
- Both apps must stay in front with the screen on; leaving the screen cancels the payment.
- Android 11 needs location permission and the location switch on for scanning; Android 12+ needs only "Nearby devices".
- Not done: per-device-model thresholds, Play Integrity checks, certificate pinning.

## Tests
- Backend: unit tests in `backend/src/proximity_rules.rs` and `backend/src/proximity.rs` (`cargo test`, no database). The API flow itself is not covered by automated tests yet.
- Client: `shared/payments/src/test/.../ble/` (codec, RSSI tracker). Run `./gradlew :payments:testDebugUnitTest`.
