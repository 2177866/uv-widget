<div align="center">

<img src="fastlane/metadata/android/en-US/images/icon.png" alt="UV Index icon" width="128" height="128">

# UV Index

**Android home-screen widget for the UV index — hourly chart, 7-day forecast, time to sunburn and sunscreen reminders.**

[![CI](https://github.com/2177866/uv-widget/actions/workflows/ci.yml/badge.svg)](https://github.com/2177866/uv-widget/actions/workflows/ci.yml)
[![CodeQL](https://github.com/2177866/uv-widget/actions/workflows/codeql.yml/badge.svg)](https://github.com/2177866/uv-widget/actions/workflows/codeql.yml)
[![Release](https://img.shields.io/github/v/release/2177866/uv-widget)](https://github.com/2177866/uv-widget/releases/latest)
[![Downloads](https://img.shields.io/github/downloads/2177866/uv-widget/total)](https://github.com/2177866/uv-widget/releases)
![Android 12+](https://img.shields.io/badge/Android-12%2B-3DDC84?logo=android&logoColor=white)
![No trackers](https://img.shields.io/badge/trackers-0-brightgreen)
[![License: MIT](https://img.shields.io/github/license/2177866/uv-widget)](LICENSE)

<a href="https://apps.obtainium.imranr.dev/redirect.html?r=obtainium://add/https://github.com/2177866/uv-widget"><img src="https://raw.githubusercontent.com/ImranR98/Obtainium/main/assets/graphics/badge_obtainium.png" alt="Get it on Obtainium" height="54"></a>
<a href="https://github.com/2177866/uv-widget/releases/latest"><img src="https://img.shields.io/badge/Get%20it%20on-GitHub-181717?style=for-the-badge&logo=github" alt="Get it on GitHub" height="40"></a>

<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="22%" alt="Main screen">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.png" width="22%" alt="Widget sizes">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="22%" alt="Skin type guide">
<img src="fastlane/metadata/android/en-US/images/phoneScreenshots/4.png" width="22%" alt="Dark theme">

[Русский](#ru)

</div>

## Features
- **Widget:** current UV on the WHO colour scale, or an hourly chart (3–4 bars on a narrow widget, the whole day on a wide one); protection icons 🕶 🧴 👒 ⛱; refresh button; tap opens the app.
- **App:** today by hour and a 7-day forecast with temperature, protection window, time to sunburn for your skin type (Fitzpatrick I–VI), SPF guidance with infographics.
- **Notifications:** UV threshold alert, morning summary, sunscreen re-apply reminder, UV on the lock screen.
- **Location:** approximate location **or** a city picked by country and name. Location is optional.
- Material You, light/dark theme, adjustable widget opacity.
- **Languages:** English, Русский, Deutsch, Español, Français, עברית, 中文 (follows the system language by default).
- Wear OS tile.

## Download
Every [release](https://github.com/2177866/uv-widget/releases/latest) has three APKs (Android 12+), all signed with the same key:

| File | What it is |
|---|---|
| `uv-index-foss-X.Y.apk` | **Recommended.** No Google Play Services, no proprietary code. |
| `uv-index-X.Y.apk` | Same app plus data sync to the Wear OS tile (uses Google Play Services). |
| `uv-index-wear-X.Y.apk` | Wear OS tile, install on the watch together with `uv-index-X.Y.apk`. |

The two phone APKs share the package name and signature, so you can switch between them without losing settings.

**Signing certificate SHA-256:** `0f:09:3b:01:8f:70:ce:70:5a:fe:b5:69:fa:e2:6c:e1:5a:c3:e8:a0:9b:43:f8:c5:b8:f9:e8:69:8f:91:49:10`

## Quality and security
- Unit tests, Android Lint and a build of every variant on each commit ([CI](.github/workflows/ci.yml)); [CodeQL](.github/workflows/codeql.yml) code scanning.
- Emulator run weekly and before every release: screenshots, location, StrictMode, LeakCanary and 5,000 [Monkey](https://developer.android.com/studio/test/other-testing-tools/monkey) events ([device tests](.github/workflows/device-tests.yml)).
- Every release is scanned with [MobSF](https://github.com/MobSF/Mobile-Security-Framework-MobSF) ([workflow](.github/workflows/mobsf.yml), [report](docs/security-report.md)).
- A release is published only if the emulator run (no crashes, no memory leaks) and MobSF (no high-severity findings) pass.

## Privacy
No account, no ads, no analytics, no trackers. The app sends only coordinates (or a city name when you search) to [Open-Meteo](https://open-meteo.com). Settings stay on the device.

Weather data by [Open-Meteo.com](https://open-meteo.com) (CC BY 4.0).

## Build
```
./gradlew assembleFossDebug          # FOSS debug build
./gradlew assembleFossRelease        # release, signed if keystore.properties exists
./gradlew testFossDebugUnitTest lintFossDebug
```
`keystore.properties` (not in the repo):
```
storeFile=/path/to/release.jks
storePassword=...
keyAlias=uvwidget
keyPassword=...
```
Debug builds include [LeakCanary](https://square.github.io/leakcanary/) and StrictMode.

### Releasing
1. Bump `versionCode` and `versionName` in `app/build.gradle.kts` (and `wear/build.gradle.kts`); `versionCode = major×10000 + minor×100 + patch`.
2. Add `fastlane/metadata/android/{en-US,ru-RU}/changelogs/<versionCode>.txt`.
3. `git tag vX.Y && git push origin vX.Y` — GitHub Actions builds, signs and publishes the release. The tag must equal `versionName`.

## License
MIT, see [LICENSE](LICENSE).

---

<a id="ru"></a>
# Виджет UV-индекса

Виджет и приложение для Android: текущий UV-индекс в вашем местоположении или в выбранном городе.

- **Виджет:** UV по шкале ВОЗ или график по часам, значки защиты, кнопка обновления, нажатие открывает приложение.
- **Приложение:** график на сегодня и прогноз на 7 дней с температурой, время до ожога по типу кожи, советы по SPF.
- **Уведомления:** порог UV, утренняя сводка, напоминание обновить крем, UV на экране блокировки.
- Геолокация необязательна: можно выбрать страну и город.
- 7 языков, светлая и тёмная тема, плитка для Wear OS.

**Скачать:** [последний релиз](https://github.com/2177866/uv-widget/releases/latest). Рекомендуется `uv-index-foss-X.Y.apk`, без сервисов Google. `uv-index-X.Y.apk` нужен, только если пользуетесь плиткой на часах. Обе версии подписаны одним ключом и ставятся друг поверх друга.

Без аккаунта, рекламы и слежки. Данные о погоде: [Open-Meteo.com](https://open-meteo.com).
