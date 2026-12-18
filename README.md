# UV Index Widget

Android home-screen widget and app showing the current UV index for your location or a chosen city.

**Русский ниже.**

## Features
- Widget: current UV with WHO colour scale, or an hourly chart for the day (3–4 bars on a narrow widget, the whole day on a wide one); protection icons 🕶 🧴 👒 ⛱; refresh button; tap opens the app.
- App: today by hour and 7-day forecast with temperature, protection window, time to sunburn for your skin type (Fitzpatrick I–VI), SPF guidance.
- Notifications: UV threshold alert, morning summary, sunscreen re-apply reminder, UV on the lock screen.
- Location: approximate GPS **or** a city picked by country + name (GPS is optional).
- Material You, light/dark theme, adjustable widget opacity.
- Languages: English, Русский, Deutsch, Español, Français, עברית, 中文 (follows system language by default).
- Wear OS tile (`wear` module).

## Data
Weather data by [Open-Meteo.com](https://open-meteo.com) (CC BY 4.0). No API key, no account, no analytics. The app sends only coordinates (or a city name for search) to Open-Meteo.

## Install
Download the APK from [Releases](../../releases). Requires Android 12+.

## Build
```
gradle assembleDebug          # debug build
gradle assembleRelease        # release build, signed if keystore.properties exists
```
`keystore.properties` (not in the repo):
```
storeFile=/path/to/release.jks
storePassword=...
keyAlias=uvwidget
keyPassword=...
```

## License
MIT, see [LICENSE](LICENSE).

---

# Виджет UV-индекса

Виджет и приложение для Android: текущий UV-индекс в вашем местоположении или в выбранном городе.

- Виджет: UV по шкале ВОЗ или график по часам, значки защиты, кнопка обновления, нажатие открывает приложение.
- Приложение: график на сегодня и прогноз на 7 дней с температурой, время до ожога по типу кожи, советы по SPF.
- Уведомления: порог UV, утренняя сводка, напоминание обновить крем, UV на экране блокировки.
- Геолокация необязательна: можно выбрать страну и город.
- 7 языков, светлая и тёмная тема, плитка для Wear OS.

Данные: [Open-Meteo.com](https://open-meteo.com). APK — в разделе [Releases](../../releases), нужен Android 12+.
