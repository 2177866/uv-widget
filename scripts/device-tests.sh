#!/bin/bash
# Проверки на эмуляторе: скриншоты (английский, светлая и тёмная тема), геолокация,
# утечки памяти (LeakCanary), StrictMode и Monkey. Работает локально и в GitHub Actions.
# Использование: scripts/device-tests.sh <debug-apk> <папка-для-результатов>
set -u
APK=${1:?apk}; OUT=${2:?out}
SHOTS="$OUT/screenshots"; mkdir -p "$SHOTS"
PKG=pro.alyakin.uvindex
adb wait-for-device
for i in $(seq 1 100); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 3; done
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb uninstall $PKG >/dev/null 2>&1
adb install -r "$APK" | tail -1
adb shell cmd locale set-app-locales $PKG --locales en
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
# Эмулятор помнит режим полёта между запусками (его мог включить прошлый Monkey).
adb shell cmd connectivity airplane-mode disable
adb shell svc wifi enable
adb shell cmd uimode night no

# Настройки: Рио-де-Жанейро, тип кожи II, SPF 30, график на виджете.
cat > /tmp/uv.xml <<'XML'
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <boolean name="use_gps" value="false" />
    <boolean name="show_chart" value="true" />
    <long name="interval" value="60" />
    <int name="skin_type" value="2" />
    <int name="spf" value="30" />
    <boolean name="alert_on" value="true" />
    <int name="alert_threshold" value="6" />
    <boolean name="summary_on" value="true" />
    <int name="bg_opacity" value="85" />
    <string name="country">BR</string>
    <string name="city_name">Rio de Janeiro</string>
    <string name="city_region">Rio de Janeiro</string>
    <string name="city_country">BR</string>
    <string name="city_lat">-22.90642</string>
    <string name="city_lon">-43.18223</string>
</map>
XML
adb push /tmp/uv.xml /data/local/tmp/uv.xml >/dev/null
adb shell "run-as $PKG mkdir -p shared_prefs && run-as $PKG cp /data/local/tmp/uv.xml shared_prefs/uv.xml"
adb shell am force-stop $PKG
adb logcat -c

shot() { adb exec-out screencap -p > "$SHOTS/$1.png"; echo "saved $1"; }
start() { adb shell am force-stop $PKG; adb shell am start -W -n "$PKG/$1" "${@:2}" >/dev/null; }
tap_text() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  local b=$(adb shell cat /sdcard/ui.xml | tr '>' '\n' | grep -F "text=\"$1\"" | head -1 | grep -o 'bounds="[^"]*"' | grep -o '[0-9]\+')
  [ -z "$b" ] && { echo "not found: $1"; return 1; }
  set -- $b; adb shell input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 ))
}
up() { adb shell input swipe 540 1900 540 600 500; sleep 2; }

# ---------- Скриншоты ----------
start .MainActivity; sleep 15; shot 01-home
up; up; shot 02-home-week
start .PreviewActivity --ez chart true; sleep 8; shot 03-widget
start .SettingsActivity --ei tab 0; sleep 5; shot 04-settings
start .SettingsActivity --ei tab 1; sleep 4; up
tap_text "How do I find my skin type?  ▾"; sleep 2; up; shot 05-skin-guide
start .SettingsActivity --ei tab 2; sleep 3
tap_text "Which UV index is dangerous?  ▾"; sleep 2; up; shot 06-uv-guide
adb shell cmd uimode night yes; sleep 3
start .MainActivity; sleep 12; shot 07-home-dark
start .PreviewActivity --ez chart true; sleep 8; shot 08-widget-dark
adb shell cmd uimode night no

# ---------- Геолокация (LocationManager, без Google Play Services) ----------
# Monkey мог включить режим полёта или выключить геолокацию через быстрые настройки — возвращаем как было.
adb shell cmd connectivity airplane-mode disable
adb shell svc wifi enable
adb shell settings put secure location_mode 3
# Координаты задаём заранее, чтобы приложение не получило точку эмулятора по умолчанию.
for i in 1 2 3; do adb emu geo fix 151.2093 -33.8688 >/dev/null 2>&1; sleep 2; done
adb shell pm grant $PKG android.permission.ACCESS_COARSE_LOCATION
# Настройки правим при остановленном приложении, иначе оно перезапишет файл значением из памяти.
adb shell am force-stop $PKG
adb shell "run-as $PKG sed -i 's/name=\"use_gps\" value=\"false\"/name=\"use_gps\" value=\"true\"/' shared_prefs/uv.xml"
# Данные только что загружены — без сброса времени экран не пойдёт в сеть (кеш на 10 минут).
adb shell "run-as $PKG sed -i 's/name=\"fc_time\" value=\"[0-9]*\"/name=\"fc_time\" value=\"0\"/' shared_prefs/uv.xml"
start .MainActivity
# getCurrentLocation ждёт новую точку после запроса: подаём её несколько раз, пока приложение ждёт (Сидней).
for i in $(seq 1 8); do adb emu geo fix 151.2093 -33.8688 >/dev/null 2>&1; sleep 3; done
shot qa-gps
adb shell "run-as $PKG cat shared_prefs/uv.xml" | grep -E 'name="(lat|lon)"' > "$OUT/gps.txt"
adb shell dumpsys location | grep -iE "last location|provider \[|enabled" | head -20 > "$OUT/gps-dumpsys.txt"

# ---------- Утечки: повороты экрана и переходы, затем анализ кучи ----------
adb shell settings put system accelerometer_rotation 0
for i in 1 2 3 4 5; do
  adb shell settings put system user_rotation 1; sleep 2; adb shell settings put system user_rotation 0; sleep 2
  adb shell am start -n $PKG/.SettingsActivity >/dev/null; sleep 2; adb shell input keyevent 4; sleep 2
done
adb shell input keyevent 3; sleep 30

# ---------- Monkey: 5000 случайных действий ----------
# Темп 100 мс: на медленном эмуляторе без ускорения окна (в т.ч. LeakCanary) успевают получить фокус.
adb shell monkey -p $PKG --pct-syskeys 0 --throttle 100 -s 42 -v 5000 > "$OUT/monkey.txt" 2>&1
adb shell input keyevent 3; sleep 20

adb logcat -d > "$OUT/logcat.txt"
adb logcat -d -b crash > "$OUT/crash.txt"

# ---------- Итог ----------
CRASH=$(grep -c "FATAL EXCEPTION" "$OUT/crash.txt")
MONKEY=$(grep -c "Monkey finished" "$OUT/monkey.txt")
LEAKS=$(grep -oE "[0-9]+ APPLICATION LEAKS" "$OUT/logcat.txt" | tail -1 | grep -oE "^[0-9]+")
LEAKS=${LEAKS:-0}
# UvApp пишет каждое нарушение StrictMode с тегом UvStrictMode: APP — в стеке есть код приложения.
STRICT_APP=$(grep -c "UvStrictMode: APP" "$OUT/logcat.txt")
STRICT_LIB=$(grep -c "UvStrictMode: LIB" "$OUT/logcat.txt")
grep -A30 "UvStrictMode: APP" "$OUT/logcat.txt" > "$OUT/strictmode.txt"
# Разрешено одно: чтение настроек (Prefs: открытие файла и тема) в UvApp.onCreate — тема нужна до первого кадра.
# Нарушение пропускается, только если это DiskReadViolation и в стеке есть и Prefs, и UvApp.onCreate.
# Любое другое — запись на диск, сеть, тот же Prefs вне onCreate — провал.
STRICT_NEW=$(awk '
  function done() { if (n) bad += !(rd && pr && app) }
  /UvStrictMode: APP/ { done(); n = 1; rd = ($0 ~ /DiskReadViolation/); pr = 0; app = 0 }
  /pro\.alyakin\.uvindex\.Prefs\.(<init>|getAppTheme)/ { pr = 1 }
  /pro\.alyakin\.uvindex\.UvApp\.onCreate/ { app = 1 }
  END { done(); print bad + 0 }' "$OUT/strictmode.txt")
{
  echo "crashes: $CRASH"
  echo "monkey finished: $MONKEY"
  [ "$MONKEY" = 1 ] || echo "monkey stopped: $(grep -m1 -E 'ANR in|CRASH:|NOT RESPONDING|System appears' "$OUT/monkey.txt" | tr -d '/*')"
  echo "leakcanary application leaks: $LEAKS"
  echo "strictmode violations: app code $STRICT_APP (unexpected: $STRICT_NEW), libraries/system $STRICT_LIB (details: strictmode.txt)"
  echo "gps (expect Sydney, lat -33.86): $(grep -q 'name="lat">-33.8' "$OUT/gps.txt" && echo ok || echo FAILED) $(tr '\n' ' ' < "$OUT/gps.txt")"
} | tee "$OUT/summary.txt"
# Провал: падение, незавершённый Monkey, утечка памяти или новое нарушение StrictMode в коде приложения.
[ "$CRASH" = 0 ] && [ "$MONKEY" = 1 ] && [ "$LEAKS" = 0 ] && [ "$STRICT_NEW" = 0 ]
