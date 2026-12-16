# athara client: partner

Standalone Android codebase for the **partner** account type. It builds one APK (`applicationId` `soc.athara.partner`).
It shares no source, Gradle project or database with `client-personal`.
Each client keeps its own copy of the core and shared layers, so a fix in one of them has to be applied to both.

```
cd client-partner
gradle wrapper            # first time only (the wrapper is not checked in)
./gradlew assembleDebug   # APK: src/app/application/build/outputs/apk/debug/
```

- Launch flow: splash -> onboarding (first launch) -> partner home (guest or signed in). There is no account type selection screen.
- Sign-in with an account of another type is rejected as if the account did not exist (the session is discarded and the refresh token revoked).
- Backend and API contract: `../backend`, `../docs/API_CONTRACT.md` (unchanged, one backend serves both apps).
- Debug builds call `http://127.0.0.1:8080/` (override with `-PapiBaseUrl=...`). Set staging and release URLs in `src/app/application/build.gradle.kts`.
- Google sign-in: register an Android OAuth client for `soc.athara.partner` (see `documentation/GOOGLE_SIGN_IN.md`).
