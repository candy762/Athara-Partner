# backend

Rust (Axum + sqlx + PostgreSQL) implementation of the **`/v1/auth`**, **`/v1/me`**, **`/v1/sync`**, **`/v1/wallet`**, **`/v1/proximity`**, **`/v1/partner`** and **`/v1/feed`** / **`/v1/posts`** APIs. It replaced the former Python/FastAPI service and keeps its wire format, error codes,
validation rules, rate limits and DB schema, so existing clients and existing databases keep working.

## Endpoints

| Method | Path | Notes |
|---|---|---|
| POST | `/v1/auth/signup` | PERSONAL / PARTNER |
| POST | `/v1/auth/validate` | live field check (`TAKEN`, `WEAK`, ...) |
| POST | `/v1/auth/login` | phone, email or username + password |
| POST | `/v1/auth/social/login`, `/social/signup` | Google ID tokens |
| POST | `/v1/auth/password/reset` | requires a phone proof |
| POST | `/v1/auth/phone/send-code` (204), `/phone/verify` | OTP |
| POST | `/v1/auth/refresh` | rotation + reuse detection per token family |
| POST | `/v1/auth/logout` (204) | revokes the token family |
| GET | `/health` | |
| GET / PATCH / DELETE | `/v1/me` | profile; PATCH replaces `about` (500) and `location` (120); DELETE removes the account and its media |
| GET / PUT / DELETE | `/v1/me/photo/{kind}` | `kind` = `profile`, `cover` (JPEG) or `logo`, `label` (PNG); PUT is multipart part `file`, max `MAX_PHOTO_BYTES` |
| POST | `/v1/sync/{resource}/push` | `resource` = `members`, `teams`, `events`; up to 50 mutations (`upsert`/`delete`) per batch in one transaction; per-item status `applied`, `conflict`, `gone`, `rejected` |
| GET | `/v1/sync/{resource}?since=&limit=` | records changed after cursor `since` (numeric), `limit` 1-500 (default 200); returns `records`, `cursor`, `hasMore` |
| GET | `/v1/partner/dashboard?range=30d` | PARTNER: `range` = `7d`, `30d`, `90d`, `365d`; revenue (sum of `PAYMENT_RECEIVED`), change vs. previous period in permille, daily trend, views, bookings, orders, rating |
| GET | `/v1/partner/bookings/upcoming?limit=5` | PARTNER: open (`PENDING`/`CONFIRMED`) future bookings, limit 1-50 |
| GET | `/v1/partner/activity?limit=10` | PARTNER: newest payments, bookings, non-draft campaigns and reviews merged, limit 1-50 |
| GET | `/v1/partner/reviews?limit=20&offset=0` | PARTNER: average, count, 1-5 star distribution and one page of reviews |
| POST | `/v1/partner/demo-data` (204) | PARTNER, dev only (404 when `TEST_BALANCE_ENABLED=false`): fills an empty account with sample data; 409 `ALREADY_SEEDED` |
| POST | `/v1/partner/posts` | PARTNER: multipart `caption` + repeated `media` files (201); max `MAX_POST_MEDIA` files, images re-encoded to JPEG (max side 2048), MP4/MOV/WebM kept as uploaded; 20 posts/hour |
| GET | `/v1/partner/posts/recent?limit=1` | PARTNER: own newest posts, limit 1-10 |
| GET | `/v1/feed/posts?limit=20&before=` | any signed-in account: newest posts of all partners with author, keyset cursor `nextCursor` |
| GET | `/v1/posts/{postId}/media/{mediaId}` | any signed-in account: the file, streamed, with `Range` support, cached for a year |
| GET | `/v1/wallet` | balance (`balanceMinor`, `currency`); the wallet is created on first use |
| PUT | `/v1/wallet/test-balance` | dev helper: sets the balance (0..100 000 000 000); 404 when `TEST_BALANCE_ENABLED=false` (default in production) |
| POST | `/v1/proximity/beacon` | PARTNER: one-time nonce + stable handle for the beacon (rate limit 30/min) |
| POST | `/v1/proximity/intents` | PERSONAL: create a payment intent from a scanned beacon (CREATED); caps, funds and signal checks |
| POST | `/v1/proximity/intents/claim` | PARTNER: claim by `beaconId` (+ `rssi`) or, for reduced mode, `intentId` (CLAIMED) |
| GET | `/v1/proximity/inbox` | PARTNER: up to 5 pending reduced-mode requests |
| POST | `/v1/proximity/intents/{id}/accept` | PARTNER: COMPLETED, moves the money, writes both ledger entries |
| POST | `/v1/proximity/intents/{id}/cancel`, `/decline` | payer (CREATED/CLAIMED) or merchant (CLAIMED) |
| GET | `/v1/proximity/intents/{id}` | status polling for payer or merchant |

`deps::CurrentUser` is the `Authorization: Bearer` extractor for routes that get ported later.

## Run

```bash
cp .env.example .env        # set DATABASE_URL and JWT_SECRET
cargo run --release         # BIND_ADDR defaults to 0.0.0.0:8080
cargo test                  # unit tests; integration tests (tests/api.rs) run when DATABASE_URL_TEST is set
# DATABASE_URL_TEST=postgresql://app:app@127.0.0.1:5432/app_test cargo test   # database name must end in _test
```

Keep `JWT_SECRET` stable: changing it signs every user out. Tokens and argon2id hashes issued by the old Python service still verify. `scripts/smoke.sh` is an end-to-end curl check against a running server (`make backend-smoke`).

On start the server applies the SQL files in `migrations/` (`sqlx::migrate!`, tracked in `_sqlx_migrations`; sqlx takes its own advisory lock). The baseline `0001_baseline.sql` is idempotent, so a database made by the Python service or an older build is adopted unchanged. To change the schema add `migrations/NNNN_name.sql`; never edit an applied file. The baseline creates `users`, `social_identities`, `refresh_tokens`, `phone_codes`, `phone_proofs`, `sync_counter`, `sync_records`, `wallets`, `ledger_entries`, `merchant_beacons` and `proximity_intents`
if missing; existing tables are not altered.

## Docker

```bash
JWT_SECRET=$(openssl rand -base64 48) docker compose up --build   # from the repo root: PostgreSQL + backend on :8080
docker build -t athara-backend backend                           # image only
```

The image runs as a non-root user, keeps files in the `/data` volume and has a `/health` healthcheck. It defaults to `APP_ENV=production`, which needs `JWT_SECRET`, `DATABASE_URL`, an https `PUBLIC_BASE_URL` and a real OTP sender (`OTP_SENDER=globelabs`); the compose file uses `development` for local runs.

## Layout

`src/routes/auth.rs` handlers · `validators.rs`/`sanitize.rs` input rules · `schemas.rs` request bodies and
FastAPI-style `fieldErrors` · `security.rs` argon2/JWT/HMAC · `phone.rs` OTP · `google.rs` ID-token check ·
`users.rs` queries and `UserOut` · `partner.rs` dashboard/activity/reviews/demo data · `posts.rs` post upload, feed and media storage · `routes/partner.rs` their handlers and media streaming · `sync.rs` sync engine (validation, versions, `seq` counter) · `routes/sync.rs` push/pull handlers · `payments.rs` wallet + ledger · `proximity.rs`/`proximity_rules.rs` tap-to-pay sessions and signal rules · `routes/wallet.rs`, `routes/proximity.rs` · `ratelimit.rs` · `deps.rs` state and extractors.

## Differences from the retired Python service

- The maintenance job cleans auth rows, sync tombstones older than
  `TOMBSTONE_RETENTION_DAYS` and stale proximity data.
- Sync: `baseVersion` accepts integers, integral floats, booleans and numeric strings (like pydantic); `date` accepts only
  `YYYY-MM-DD` (Python 3.11+ also accepts `YYYYMMDD` and ISO week dates).
- Birthday accepts `YYYY-MM-DD` and `YYYYMMDD` (Python 3.11+ also accepts ISO week dates such as `2000-W05-1`).
- Malformed JSON gives `INVALID_REQUEST` with an empty `fieldErrors`.
- Google signing keys are fetched from `googleapis.com/oauth2/v3/certs` and cached (10 s clock-skew leeway).
- Rate limiters are in-memory and per process, as before.
- Pictures use the `image` crate instead of Pillow: JPEG/PNG/GIF/WebP/BMP/TIFF are accepted, EXIF rotation is
  applied for JPEG only, and resizing uses Lanczos3, so output bytes differ slightly.
- **HEIC/HEIF/AVIF uploads** need the optional `heif` cargo feature (`cargo build --release --features heif`), which
  links the system **libheif** (>= 1.17; `libheif-dev`, `pkg-config`, `clang` to build, `libheif1` to run; see the
  Dockerfile header). Without it these files are rejected as `INVALID_IMAGE`. The Python service itself only reads
  them if Pillow was built with AVIF support (HEIC needs `pillow-heif`, which is not in its requirements).
- `GET /v1/me/photo/{kind}` sends `ETag`, `Last-Modified`, `Accept-Ranges` and `Cache-Control`, and answers a single
  `Range` (206, or 416 with `Content-Range: bytes */size`; `If-Range` is honoured). Multi-range, malformed or
  non-`bytes` Range headers are ignored (whole file, 200) where Starlette answers 400 or multipart. Like Starlette's
  `FileResponse` it never answers 304. The ETag is a hash of mtime+size, not byte-identical to Starlette's.
- Partner/posts:
  - Query parameters outside their range (`limit=0`, `offset=-1`, `range` longer than 8 characters) answer `400 INVALID_REQUEST`
    with `fieldErrors`, like FastAPI.
  - `MAX_POST_REQUEST_BYTES` counts the bytes uploaded, not the re-encoded size of images. Files are spooled to disk in
    chunks, never held whole in memory (images are decoded in memory, capped by `MAX_PHOTO_BYTES`).
  - A caption longer than 64 KiB is rejected as `TOO_LONG` without being read in full. When more than `MAX_POST_MEDIA`
    files are sent the request is refused (`TOO_MANY_MEDIA`) as soon as the extra file starts; parts after it are not read.
  - A request that is not multipart is treated as an empty form (`EMPTY_POST`).
  - Post images go through the same pipeline as profile pictures (the `image` crate, Lanczos3), so bytes differ slightly from Pillow.
  - Demo data uses a seeded `StdRng` (stable per partner), not Python's `random.Random`, so the sample numbers differ.
  - Media files are served as a stream with `Content-Length`, `ETag`, `Last-Modified` and a single `Range` (206/416).

## Media storage (MinIO)

Set `S3_ENDPOINT`, `S3_ACCESS_KEY`, `S3_SECRET_KEY`, `S3_BUCKET` (this replaces `MEDIA_DIR`). The bucket is created at
startup. Integration tests also need a running MinIO (`S3_BUCKET_TEST`, default `athara-test`).

Showcase cards: `GET /v1/partner/showcase`, `PUT|DELETE /v1/partner/showcase/{cardId}`,
`POST /v1/partner/showcase/images`, `GET /v1/partner/showcase/images/{imageId}`. Partner accounts only, own data only.
