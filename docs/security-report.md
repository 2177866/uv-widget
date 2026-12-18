# Security and quality report — v2.1

Date: 2026-12-18. APKs: `uv-index-foss-2.1.apk` (FOSS) and `uv-index-2.1.apk` (with Wear OS sync), release builds with R8.

## Summary

| Check | Tool | Result |
|---|---|---|
| Static analysis of the APK | MobSF | FOSS 71/100, full 69/100; **0 high**, warnings only in libraries (see below) |
| Trackers | MobSF (432 known trackers) | **0** |
| Proprietary code in FOSS build | apkanalyzer | **0** Google Play Services classes |
| Code scanning | GitHub CodeQL (`security-and-quality`) | on every commit |
| Lint | Android Lint | 0 errors, 54 warnings (style, unused resources) |
| Unit tests | JUnit | 5/5 passed |
| Random UI events | Monkey, 5,000 events, seed 42 | 0 crashes, 0 ANR |
| Main-thread disk/network | StrictMode | 0 violations in app code |
| Memory leaks | LeakCanary after 5 rotations + screen changes | no retained objects reported |

## Permissions

| Permission | Why |
|---|---|
| `INTERNET` | Load UV data from Open-Meteo |
| `ACCESS_COARSE_LOCATION` | Optional: UV for the current location (approximate only, no precise GPS) |
| `ACCESS_BACKGROUND_LOCATION` | Optional: let the widget refresh location while the app is closed |
| `POST_NOTIFICATIONS` | Optional: UV alerts and sunscreen reminders |

Location is never required: the user can pick a city instead.

## Network

Only HTTPS to `api.open-meteo.com` and `geocoding-api.open-meteo.com`. No cleartext traffic, no other hosts.

## MobSF warnings and their status

| Finding | Source | Status |
|---|---|---|
| `allowBackup` not set | app | **Fixed** in 2.1: backup and device transfer disabled (data contains last coordinates) |
| Exported `SystemJobService`, `DiagnosticsReceiver`, `ProfileInstallReceiver` | AndroidX WorkManager / ProfileInstaller | False positive: protected by system-only permissions `BIND_JOB_SERVICE` and `DUMP` |
| Raw SQL queries | WorkManager (Room) internal database | Library code, no user input |
| Insecure random | Kotlin / AndroidX | Not used for security; the app has no cryptography |
| Hardcoded secrets (3 strings) | Library constants (hashes, UUID) | False positive: no keys or tokens in the app |
| Temp file (full build only) | Google Play Services | Library code |
| Logging | Libraries | The app itself does not log |

## How to reproduce

- MobSF: run the [MobSF workflow](../.github/workflows/mobsf.yml) (Actions → MobSF → Run workflow); PDF/JSON reports are attached to the run.
- Emulator checks: [device tests workflow](../.github/workflows/device-tests.yml) or `scripts/device-tests.sh <debug-apk> <out-dir>` locally.
