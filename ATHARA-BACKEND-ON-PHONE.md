# Athara backend on an Android phone (Termux + proot-distro Ubuntu)

How the Rust backend (`backend/`, Axum + sqlx) runs on the same phone as the Android app, with no PC and no hosting.

## MinIO (media storage)

Photos, videos and showcase pictures are stored in MinIO. If you started MinIO by hand earlier, stop it first.

```bash
bash setup-postgres.sh      # first time
bash setup-minio.sh         # first time: builds MinIO if needed, creates keys, starts it
bash setup-backend.sh
bash run-backend.sh
```

After every new proot login: `bash setup-postgres.sh start && bash setup-minio.sh start && bash run-backend.sh`.
Keys are in `.athara-minio`; the console is at http://127.0.0.1:9001. Where this document mentions `MEDIA_DIR`, it is
out of date: back up MinIO's data folder (`/root/athara-minio-data`) together with the database.
The Docker files (`docker-compose.yml`, `deploy/`) have not been updated for MinIO.

## 1. How it works

```
Android phone
├── Athara app (APK)  ──HTTP──►  http://127.0.0.1:8080/
└── Termux
    └── proot-distro Ubuntu
        ├── PostgreSQL  (127.0.0.1:5432, started by setup-postgres.sh)
        └── backend-rust  (0.0.0.0:8080)  ──sqlx──►  PostgreSQL
            └── photos and post media (backend/data/media)
```

- Termux and proot share the phone's network, so a server inside Ubuntu is reachable from any app at `127.0.0.1:8080`.
- If the phone's LAN address is on mobile data (`ccmni*`, `rmnet*`), other devices cannot reach it. This setup is for the app on the **same phone**.
- PostgreSQL is not started automatically: start it after every new proot login (section 4).
- Nothing is needed from the internet at runtime. Google sign-in stays disabled (503) until `GOOGLE_CLIENT_IDS` is set.
- Building the Android client on the phone is not feasible (x86-only `aapt2`, low RAM and disk). Build the APK elsewhere.

## 2. The scripts (run from the project root)

| Script | Purpose |
|---|---|
| `setup-postgres.sh` | **Run first.** Installs PostgreSQL, creates role/database `app` with a random password, writes `.athara-pg`. Also `start`, `stop`, `status`, `backup`. |
| `setup-backend.sh` | Installs the Rust toolchain (rustup) if missing, builds `backend/` in release mode, runs `cargo test`, creates `backend/.env`, starts a throwaway server on a temporary database and runs `backend/scripts/smoke.sh`, then writes `.athara-state`. |
| `run-backend.sh` | `start`, `stop`, `restart`, `status`, `logs`, `fg`, `build`. Writes `athara-logs/run-*.log` and `server.log`. |
| `backend-test.sh` | `cargo test` plus a live curl smoke test (auth, refresh reuse, wallet, dashboard, posts, feed, media) on a throwaway `*_test` database. |

All logs use `[PASS]/[WARN]/[FAIL]/[INFO]/[FACT]` lines. A log without `##[END]` means the script was killed.
`.athara-state` holds machine-specific paths and is not committed: `setup-backend.sh` creates it.

A release build needs about 1.5 GB for `target/` plus about 1 GB for the toolchain. On low-RAM phones use `JOBS=1 bash setup-backend.sh`.
Use `FEATURES=heif` to accept HEIC/HEIF/AVIF uploads (needs `libheif >= 1.17`).

## 3. Running the server

The server must be the **main process** of its own proot session; a background job inside an interactive proot shell dies when the shell exits.

1. In Termux (outside proot) open a **new session**.
2. Start PostgreSQL (needed again after each fresh proot login), then the API:

```bash
termux-wake-lock
proot-distro login ubuntu -- bash -lc 'cd /root/<project> && bash setup-postgres.sh start && bash run-backend.sh fg'
```

3. Leave the session open. Stop with **Ctrl+C**.

Check it from any session: `curl http://127.0.0.1:8080/health` returns `{"status":"ok"}`. `/` shows "Not found": that is normal.
After you change Rust sources run `bash run-backend.sh build` (or `REBUILD=1 bash run-backend.sh start`).

## 4. Making the app connect

The API address is compiled into the APK; there is no in-app setting. The debug default is `http://127.0.0.1:8080/` (this phone). For an emulator build with `-PapiBaseUrl=http://10.0.2.2:8080/`. Cleartext HTTP is only allowed in the debug build. The backend's `PUBLIC_BASE_URL` (used to build photo and media URLs) should match.

## 5. Keeping it running

- Acquire the Termux wake lock in Termux itself (calling it from inside proot does not work).
- Set Termux to unrestricted battery and lock it in the recent-apps screen.
- If Android still kills it (log ends without a shutdown message), the phantom process killer (Android 12+) may be responsible; disabling it needs `adb`.

## 6. Configuration (`backend/.env`)

Created by `setup-backend.sh` and never overwritten. See `backend/.env.example` for every setting.

| Key | Value |
|---|---|
| `APP_ENV` | `development` (production requires an https `PUBLIC_BASE_URL`, a 32+ char `JWT_SECRET` and a real OTP sender) |
| `DATABASE_URL` | `postgresql://app:<random>@127.0.0.1:5432/app` (from `setup-postgres.sh`) |
| `MEDIA_DIR` | `./data/media` |
| `JWT_SECRET` | random, 64 chars. Keep it stable or every login is invalidated |
| `OTP_SENDER` | `console` (codes are printed in the server output) |
| `GOOGLE_CLIENT_IDS` | empty (Google sign-in returns 503) |
| `TEST_BALANCE_ENABLED` | on outside production; set `false` for production (it also gates `/v1/partner/demo-data`) |

Do not commit `.env`.

## 7. Troubleshooting

`run-backend.sh` prints a `[DIAG]` line when the server log matches a known failure. Common ones:

| Symptom | Cause | Fix |
|---|---|---|
| `Connection refused` on 127.0.0.1:5432 | PostgreSQL is not running (proot has no auto-start) | `bash setup-postgres.sh start` |
| `password authentication failed` | `.env` URL and the database role disagree | `bash setup-postgres.sh`, then `bash setup-backend.sh` |
| PostgreSQL will not start | stale socket dir, no `/dev/shm`, or disk full | `tail /var/log/postgresql/*.log` |
| Compiler killed during the build | out of memory | `JOBS=1 bash run-backend.sh build`, close other apps |
| `GLIBC_x.y not found` | binary built on another system | rebuild here: `bash run-backend.sh build` |
| Server gone after leaving proot | background children die with the login shell | run `bash run-backend.sh fg` as the session's main command |
| `Address already in use` | another server on port 8080 | stop it, or `PORT=8081` and match it in the APK |
| App cannot connect, no request lines in the log | APK built with the wrong `API_BASE_URL` | rebuild the debug APK |

## 8. Open items

- Disk is tight on phones. `athara-logs/server.log` rotates at 5 MB; delete old `athara-logs/*.log` if space runs low.
- **Backup:** `bash setup-postgres.sh backup` writes a `pg_dump` file to `backups/`; photos and post media are separate files in `backend/data/media`. Restore with `pg_restore --clean -d "$DATABASE_URL" <file>`.
- Schema changes go in a new `backend/migrations/NNNN_name.sql` file; the server applies pending ones at start (sqlx migrations).
- Real SMS goes through Globe Labs (`OTP_SENDER=globelabs`, see `docs/DEPLOY_VPS.md`); production refuses `OTP_SENDER=console`.
