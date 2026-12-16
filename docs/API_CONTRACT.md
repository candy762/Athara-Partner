# Backend contract the app now expects

Implemented by `backend/` (Rust: Axum + sqlx + PostgreSQL). Sections marked **(server detail)** were added by that implementation.

Base URL per build type (`app/build.gradle.kts`). JSON everywhere, UTF-8, HTTPS only (cleartext only in `debug`).
All paths below are relative to the base URL. Everything outside `/v1/auth/**` needs `Authorization: Bearer <accessToken>`.

## Errors
Any 4xx returns `{ "code": "STRING", "message": "optional", "existingType": "optional", "fieldErrors": [ ... ] }`. The app reads `code` (and `fieldErrors` on `INVALID_REQUEST`):

| code | HTTP | meaning |
|---|---|---|
| `INVALID_CREDENTIALS` | 401 | wrong identifier or password (same answer for unknown user: no enumeration) |
| `IDENTIFIER_TAKEN` | 409 | mobile number already used; `existingType` = `PERSONAL`/`PARTNER` |
| `USERNAME_TAKEN` / `EMAIL_TAKEN` | 409 | |
| `ACCOUNT_NOT_FOUND` | 404 | social account not registered yet (`/social/login`), or unknown account on reset |
| `VERIFICATION_REQUIRED` | 403 | request needs a valid `phoneVerificationToken` (single use, bound to the number) |
| `INVALID_REQUEST` | 400 | body failed validation; `message` lists the fields and `fieldErrors` is `[{field, code, message}]` with **every** failing field. Field codes: `REQUIRED`, `INVALID`, `WRONG_TYPE`, `TOO_LONG`, `TOO_SHORT`, `WEAK`, `UNDERAGE`, `MARKUP` (HTML is rejected, not stripped), `TAKEN` (validate endpoint only) |
| `INVALID_CODE` | 400 | **(server detail)** wrong, expired or exhausted OTP |
| `INVALID_TOKEN` | 401 | **(server detail)** social ID token failed verification |
| `INVALID_REFRESH_TOKEN` | 401 | **(server detail)** refresh token unknown, expired, revoked or replayed |
| `ACCOUNT_EXISTS` | 409 | **(server detail)** social account already registered (sign in instead) |
| `RATE_LIMITED` | 429 | **(server detail)** `Retry-After` header is set |
| `UNKNOWN_RESOURCE` / `BAD_CURSOR` / `TOO_MANY_MUTATIONS` | 404 / 400 / 400 | **(server detail)** sync misuse |
| `INVALID_IMAGE` / `PAYLOAD_TOO_LARGE` | 400 / 413 | **(server detail)** photo upload |
| `SOCIAL_NOT_CONFIGURED` | 503 | **(server detail)** no `GOOGLE_CLIENT_IDS` set |

A 401 on any other endpoint triggers one refresh attempt. 408, 429 and 5xx are retried by the sync engine.

## Auth
| Method + path | Request | Success |
|---|---|---|
| `POST /v1/auth/signup` | `{name, identifier?, password, accountType, details?{industry,phone,registrationId}, username?, email?, birthday?, phoneVerificationToken?}` | `200 {accessToken, refreshToken, user}` |
| `POST /v1/auth/login` | `{identifier, password}` (identifier = username, email or E.164 mobile; lowercase/trimmed by the app) | `200 {accessToken, refreshToken, user}` |
| `POST /v1/auth/social/login` | `{provider: "google", idToken}`; server verifies signature, `aud`, `exp` | `200 {accessToken, refreshToken, user}` or `404 ACCOUNT_NOT_FOUND` |
| `POST /v1/auth/social/signup` | `{provider, idToken, identifier, accountType, phoneVerificationToken?}` | `200 {accessToken, refreshToken, user}` |
| `POST /v1/auth/password/reset` | `{identifier, newPassword, phoneVerificationToken}` | `200 user` (does NOT sign in; should revoke all refresh tokens) |
| `POST /v1/auth/phone/send-code` | `{phone}` (E.164) | `204` |
| `POST /v1/auth/phone/verify` | `{phone, code}` | `200 {verificationToken}` (short-lived, single-use, bound to the number) |
| `POST /v1/auth/refresh` | `{refreshToken}` | `200 {accessToken, refreshToken, user?}`. Rotate the refresh token; a 4xx here signs the user out |
| `POST /v1/auth/validate` | `{field, value}`; field is one of `name, username, email, identifier, password, birthday, accountType` | `200 {valid: true}` or `200 {valid: false, code, message}`; `TAKEN` for an already-used username/email/identifier. Rate limited (60/min/IP) |
| `POST /v1/auth/logout` | `{refreshToken}` | `204` (revoke it) |

`user` = `{id, identifier?, displayName, provider, accountType, industry?, phone?, registrationId?, username?, email?, birthday?, about?, location?, photoUrl?, coverUrl?}`.
`id` is a string and becomes `ownerId` of every synced row. The server hashes passwords (argon2id/bcrypt); the app only sends them over TLS.

## Profile
| Method + path | Notes |
|---|---|
| `GET /v1/me` | `user`; called on every app start (server wins) |
| `PATCH /v1/me` | `{about?, location?}` returns `user`. **(server detail)** Replaces both fields: an omitted/null value clears it (the app omits blanks). `about` max 500, `location` max 120 chars |
| `DELETE /v1/me` | `204`; used when the user backs out of sign-up right after creating the account |
| `PUT /v1/me/photo/{kind}` | `multipart/form-data`, part `file`, `kind` = `profile` or `cover` (re-encoded to JPEG) or `logo` or `label` (brand images, re-encoded to PNG, max 1024 / 1600 px); returns `user` |
| `DELETE /v1/me/photo/{kind}` | returns `user`; 404 is tolerated |
| `GET /v1/me/photo/{kind}` | **(server detail)** the picture itself (`image/jpeg`); needs the bearer token and only serves the caller's own picture. This is what `photoUrl` / `coverUrl` point to (absolute URLs built from `PUBLIC_BASE_URL`, with a `?v=` cache-buster) |

Uploads are re-encoded to JPEG (EXIF removed), max 8 MB, profile <= 1024 px, cover <= 2048 px. `GET /health` (no auth) returns `{"status":"ok"}`.

`photoUrl` / `coverUrl` are downloaded with the app's HTTP client (bearer attached only if the URL is on the API host).

## Sync (server authoritative)
Resources: `members`, `teams`, `events`. Same endpoints for all.

`POST /v1/sync/{resource}/push` with `{mutations: [{clientId, serverId?, baseVersion, op: "upsert"|"delete", data?}]}` (max 50).
Respond `{results: [{clientId, status, record?}]}` with one result per mutation, in any order:
- `applied`: change accepted. Return `record` (needed for upserts: it carries `serverId` and `version`).
- `conflict`: the server kept its own state (`baseVersion` was stale). Return the current `record`; the app overwrites its local copy.
- `rejected`: invalid change. App drops it and re-pulls.
- `gone`: record no longer exists. App removes it locally.

`clientId` is a UUID and the idempotency key: a repeated push of the same `clientId` must return the same result, not create a duplicate.
`record` = `{serverId, clientId?, version, deleted, data}`; `version` increases on every server-side change.

`GET /v1/sync/{resource}?since=<cursor>&limit=200` returns `{records: [record], cursor, hasMore}`.
Deleted records come back with `deleted: true` (tombstones must be kept long enough for every device to see them). `since` absent = full download.
Cursor is opaque to the app; the same cursor must always continue where it left off.

`data` fields: members `{name, role?}`; teams `{name}`; events `{title, date}` (`yyyy-MM-dd`).

## Partner reviews (PARTNER accounts only)
`GET /v1/partner/reviews?limit=20&offset=0` (`limit` 1-50, `offset` >= 0) returns the account's rating summary plus one page of reviews, newest first:

```json
{"average": 4.4, "count": 48, "distribution": [1, 2, 3, 9, 33],
 "items": [{"id": "...", "rating": 5, "at": 1760000000, "reviewer": "Maria S."}]}
```

- `average` has one decimal and is `null` when `count` is 0. `distribution` is `[n1, n2, n3, n4, n5]`: how many 1-star ... 5-star reviews. The summary always covers all reviews, whatever `limit`/`offset` are.
- `reviewer` is the reviewer's display name, or `null` when that account no longer exists. Reviews carry a rating only for now (no comment text).
- Other account types get `403 NOT_ALLOWED`; no token gets `401`.
- Reviews belong to the partner account, not to a single showcase card: showcase cards are not on the server yet.

## Server behaviour notes **(server detail)**
- `identifier` is always an E.164 mobile number. Login accepts username, email (contains `@`) or that number.
- Password rule (also enforced by the app): 8-128 chars with a letter and a digit. Usernames: `^[a-z][a-z0-9_]{2,19}$` (lowercased). Minimum age 13.
- `signup` / `social/signup` require a phone proof only when the server runs with `REQUIRE_PHONE_VERIFICATION_SIGNUP=true`. `password/reset` always does, and the proof must belong to that account's number.
- `POST /v1/auth/phone/send-code`: 30 s between codes, 5 per hour per number. Codes expire after 5 min and lock after 5 wrong tries.
- Refresh tokens rotate on every use. Re-using an already-rotated token revokes the whole session family, except within a 30 s grace window.
- Sync: `applied`/`conflict`/`gone` for an existing record always include the record (tombstones have `deleted: true`, `data: {}`). A retry of the same create (same `clientId`, no `serverId`) is treated as the same record. A change whose data already equals the server's is `applied` without a new version. Pull cursors are the decimal string of a global sequence number; tombstones are kept 90 days.
- Data validation per resource: members `{name, role?}`; teams `{name}`; events `{title, date}`. Anything else is `rejected`.

## Input validation **(server detail)**
- All text is sanitized before it is stored: Unicode NFC, control/zero-width/bidi characters removed, whitespace collapsed (bios keep single line breaks). Text containing markup (`<b>`, `</x>`, `<!--`) is rejected with `MARKUP`; a plain `a < b` is fine.
- Limits: name 100, username 3-20 (`[a-z][a-z0-9_]`), email 254, password 8-128 (letter + digit), about 500, location 120, industry/registrationId 100, phone 30, OTP code exactly 6 digits. Oversized bodies are cut off by schema caps before field rules run.
- Types are strict: a number where a string is expected is `WRONG_TYPE`, never coerced.
- Sync records apply the same sanitizer and markup rule; a bad record is answered `rejected`.
- The client mirrors these rules for instant feedback; the server is always the authority.

## Wallet **(server detail)**
| Call | Notes |
|---|---|
| `GET /v1/wallet` | `200 {balanceMinor, currency}`. The wallet is created on first use (starting balance from `TEST_STARTING_BALANCE_MINOR` for PERSONAL accounts, 0 otherwise). |
| `PUT /v1/wallet/test-balance` | `{balanceMinor}` (0..100 000 000 000), returns the wallet. Dev helper: `404` when `TEST_BALANCE_ENABLED=false` (the production default). |

## Proximity payments **(server detail)**
Tap-to-pay flow, see `BLUETOOTH_PAYMENTS.md`. An intent moves `CREATED` -> `CLAIMED` -> `COMPLETED`, or ends `CANCELLED` (also the result of `/decline`) or `EXPIRED`.

| Call | Who | Body / result |
|---|---|---|
| `POST /v1/proximity/beacon` | PARTNER | `200 {handle, nonce, expiresAt, ttlSeconds}`; 30 per minute |
| `POST /v1/proximity/intents` | PERSONAL | `{amountMinor, currency?, merchantHandle, merchantNonce, rssi, reducedMode?}` returns the intent `{intentId, status, amountMinor, currency, expiresAt, beaconId?, merchantName?, proximity?, reducedMode}`; caps, funds and signal rules are checked |
| `POST /v1/proximity/intents/claim` | PARTNER | `{beaconId, rssi?}` or, reduced mode, `{intentId}`; returns the intent with `payerName` |
| `GET /v1/proximity/inbox` | PARTNER | `200 {requests: [intent]}` (up to 5 pending reduced-mode requests) |
| `POST /v1/proximity/intents/{id}/accept` | PARTNER | moves the money, writes both ledger entries, returns the intent |
| `POST /v1/proximity/intents/{id}/cancel`, `/decline` | payer (CREATED/CLAIMED) or merchant (CLAIMED) | returns the intent |
| `GET /v1/proximity/intents/{id}` | payer or merchant | status polling |

## Partner dashboard (PARTNER accounts only) **(server detail)**
| Call | Result |
|---|---|
| `GET /v1/partner/dashboard?range=30d` | `range` = `7d`, `30d`, `90d`, `365d`. `{range, currency, revenueMinor, revenueChangePermille, trendMinor[], views, bookings, orders, rating, ratingCount}`; revenue is the sum of `PAYMENT_RECEIVED`, the change is against the previous period |
| `GET /v1/partner/bookings/upcoming?limit=5` | `{bookings: [{id, title, startsAt, guests, status}]}`, open (`PENDING`/`CONFIRMED`) future bookings, limit 1-50 |
| `GET /v1/partner/activity?limit=10` | `{items: [{id, at, type, ...}]}` newest payments, bookings, non-draft campaigns and reviews merged, limit 1-50 |
| `POST /v1/partner/demo-data` | `204`; fills an empty account with sample data. `404` when `TEST_BALANCE_ENABLED=false`, `409 ALREADY_SEEDED` |

## Posts and feed **(server detail)**
| Call | Notes |
|---|---|
| `POST /v1/partner/posts` | PARTNER, `multipart/form-data`: `caption`, optional `places` (JSON array of `{name, latitude, longitude}`, at most 10, the first is the main location) or a plain `location` text (no coordinates), plus repeated `media` files. `201` with the post. At most `MAX_POST_MEDIA` files; images are re-encoded to JPEG (max side 2048), MP4/MOV/WebM are kept; 20 posts per hour. Errors: `EMPTY_POST`, `TOO_LONG`, `TOO_MANY_MEDIA`, `INVALID_IMAGE`. |
| `GET /v1/partner/posts/recent?limit=1` | PARTNER: `{posts: [post]}`, own newest posts, limit 1-10 |
| `GET /v1/feed/posts?limit=20&before=` | any signed-in account: `{posts: [post], nextCursor}`, newest posts of all partners, keyset cursor; a malformed `before` is `400` |
| `GET /v1/posts/{postId}/media/{mediaId}` | any signed-in account: the file, streamed, single `Range` supported (206/416), cached for a year |

A post is `{id, caption?, createdAt, location?, latitude?, longitude?, places?: [{name, latitude, longitude}], media: [{id, kind: IMAGE|VIDEO, url}], author?: {id, name, location}}`. `location`/`latitude`/`longitude` are the main (first) place; the feed sends them as explicit nulls and `places` as `[]` when a post has none. `author.location` is the post's own location when it has one, otherwise the partner's profile location.

`PATCH /v1/partner/posts/{postId}` takes `{caption?, location?, places?}`. The place fields are left unchanged unless `location` or `places` is present; then both are replaced (`places` wins, otherwise the plain `location` text with no coordinates; neither clears the post's location). Errors on places: `TOO_LONG` (more than 10 or a name over 120 characters), `INVALID` (empty name or coordinates out of range), `WRONG_TYPE`.
