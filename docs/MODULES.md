# Client modules

```
app
 └─ personal, partner, authentication, onboarding   (features)
     └─ identity-api, design-system, sync-engine
         └─ network
             └─ secure-storage
```

| Module | Package | Owns |
|---|---|---|
| `secure-storage` | `soc.athara.app.core.securestorage` | `KeystoreCipher`, `SecureStore`, `TokenStore` |
| `network` | `soc.athara.app.core.network` | `Core`, `ApiResult`, interceptor/authenticator, `SyncApi`, sync DTOs |
| `sync-engine` | `soc.athara.app.core.syncengine` | `SyncAdapter`, `TableSync`, `SyncCoordinator`, `SyncInstaller` |
| `identity-api` | `soc.athara.app.core.identityapi` | `AuthRepository`, `AuthUser`, `AccountType` (+ its strings/icons/accents), `Identity` |
| `design-system` | `soc.athara.app.shared.designsystem` | `AppTheme`, `AccountTypeBadge`, `ImageDecoding` |
| `authentication` | `soc.athara.app.shared.authentication` | Login/sign-up/setup UI, `RemoteAuthRepository`, `AuthApi` + auth DTOs |
| `personal` / `partner` | `soc.athara.app.modules.<name>` | Feature screens (partner has no Room DB or `SyncInstaller`: it only does Bluetooth payments) |

## Rules
- Features never depend on each other.
- Features reach the signed-in user through `Identity` (identity-api), not `Authentication`.
- Features still depend on `authentication` only for the `AccountSetupScreen` and `PersonalSetupFields` screens.
- `AuthenticationContract` lives in `identity-api` so features launch login without touching `authentication`.
- A new synced feature: implement `SyncInstaller` and add it to the list in `App.kt`.
- `App.onCreate` order: `Core.init` -> `Authentication.init()` -> `SyncInstaller.install` -> observe session.

## Directory layout
Directories follow `client/documentation/MODULE_STRUCTURE.txt` (`src/core`, `src/shared`, `src/modules`, `src/app`); see `client/documentation/ARCHITECTURE.md`. Gradle project names are unchanged, `client/settings.gradle.kts` maps them to directories. `onboarding` now sits with `app` (`src/app/onboarding`) and `authentication` with `shared`.
