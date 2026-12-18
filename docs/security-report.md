# Security and quality report — v2.1 (pre-release)

Date: 2026-12-18. **Source of the numbers:** local builds of the `main` branch in a separate WSL distro, not a tagged release
(tag v2.1 does not exist yet). From v2.1 on, the same checks run in GitHub Actions before every release:
the release is published only if the emulator run and the MobSF scan pass (see [release.yml](../.github/workflows/release.yml));
the reports of that run are attached to it as artifacts.

## Summary

| Check | Tool | Result |
|---|---|---|
| Static analysis of the APK | MobSF v4 (local build of commit b49d331 + backup fix) | FOSS 71/100, full 69/100; **0 high**, warnings only in libraries (see below) |
| Trackers | MobSF (432 known trackers) | **0** |
| Proprietary code in FOSS build | APK class scan | **0** Google Play Services classes |
| Code scanning | GitHub CodeQL (`security-and-quality`) | on every commit; results in the Security tab |
| Lint | Android Lint | 0 errors, 58 warnings (style, unused resources) |
| Unit tests | JUnit | 16/16 passed (UV maths, Open-Meteo parsing, time zones, interpolation, chart window) |
| Random UI events | Monkey, 5,000 events, seed 42, emulator API 34 | 0 crashes, 0 ANR |
| Memory leaks | LeakCanary after rotations, screen changes and Monkey | 0 application leaks |
| Main thread disk/network | StrictMode, every violation logged with its full stack | 24–27 in app code, all of one kind (below); 0 network |
| Location without Google libraries | emulator, coordinates set by the test | location received, place name resolved |

### StrictMode: what remains and why

The first honest count (full stacks instead of the first 3 lines) was 118 violations, all disk reads of the settings file
on the main thread. Opening the settings through the application context removed the per-screen ones.
The remaining 24–27 are one read at process start (3 stack variants per start; Monkey restarts the app 8–9 times):
the app theme must be known before the first frame is drawn, so this read is intentionally synchronous.
The file is a few kilobytes. Network access on the main thread: none.

## Permissions

| Permission | Why |
|---|---|
| `INTERNET` | Load UV data from Open-Meteo |
| `ACCESS_NETWORK_STATE` | Do not start a refresh without a connection; show saved data instead |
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
