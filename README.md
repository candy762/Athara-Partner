# athara

Three codebases in one repository. The two Android clients are fully isolated from each other.

| Codebase | Path | APK `applicationId` |
|---|---|---|
| **athara:client-personal** | `client-personal/` | `soc.athara.personal` |
| **athara:client-partner** | `client-partner/` | `soc.athara.partner` |
| **athara:backend** | `backend/` (Rust, Axum, sqlx, PostgreSQL) | n/a |

Each client is its own Gradle build (open the folder itself in Android Studio, not the repository root) with its own copy of
`src/core`, `src/shared`, `src/app` and exactly one account module under `src/modules`. There is no account selection screen.
A login with an account of another type is rejected as if the account did not exist. See `client-<type>/README.md`.

Deploying to a VPS (HTTPS, Globe Labs SMS, backups): `docs/DEPLOY_VPS.md`.

`docs/API_CONTRACT.md` stays the single source of truth for the client/backend interface: change it first, then the backend and both clients.

```bash
make backend-run                 # API on http://localhost:8080 (emulator: http://10.0.2.2:8080); needs Rust and PostgreSQL
make client-build-personal       # or -partner
make backend-test                # cargo test (unit tests)
make backend-smoke               # end-to-end curl check against a running server
```
# Athara-Partner
