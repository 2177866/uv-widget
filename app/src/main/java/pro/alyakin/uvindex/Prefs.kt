package pro.alyakin.uvindex

import android.Manifest
import android.content.Context
import android.content.SharedPreferences
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

data class City(val name: String, val region: String?, val countryCode: String, val lat: Double, val lon: Double) {
    val label get() = listOfNotNull(name, region?.takeIf { it != name }).joinToString(", ")
}

class Prefs(context: Context) {
    // Через applicationContext файл настроек открывается один раз на процесс, а не в каждой Activity.
    private val sp = context.applicationContext.getSharedPreferences("uv", Context.MODE_PRIVATE)

    // --- Данные и место ---
    var intervalMinutes by long("interval", DEFAULT_INTERVAL)
    /** true — геолокация телефона, false — выбранный город. */
    var useGps by bool("use_gps", true)
    var countryCode by stringOrNull("country")

    // --- Виджет ---
    /** true — график по часам, false — только индекс. */
    var showChart by bool("show_chart", false)
    /** 0 — системный (Material You), 1 — светлый, 2 — тёмный. */
    var widgetTheme by int("widget_theme", 0)
    /** Непрозрачность фона виджета, 0..100. */
    var bgOpacity by int("bg_opacity", 100)
    var showIcons by bool("show_icons", true)
    var showWindow by bool("show_window", true)
    var showBurn by bool("show_burn", true)
    var showTemp by bool("show_temp", true)
    var chartTemp by bool("chart_temp", true)
    var showMax by bool("show_max", true)
    var showPlace by bool("show_place", true)
    var showTime by bool("show_time", true)
    var fahrenheit by bool("fahrenheit", false)
    /** UV при ясном небе (без учёта облаков) — худший случай для дня. */
    var clearSky by bool("clear_sky", false)
    /** Тема самого приложения: 0 — системная, 1 — светлая, 2 — тёмная. */
    var appTheme by int("app_theme", 0)

    // --- Персональные ---
    /** Тип кожи по Фицпатрику 1..6, 0 — не указан. */
    var skinType by int("skin_type", 0)
    /** SPF крема, 0 — без крема. */
    var spf by int("spf", 30)

    // --- Уведомления ---
    var alertEnabled by bool("alert_on", false)
    var alertThreshold by int("alert_threshold", 6)
    var summaryEnabled by bool("summary_on", false)
    var lockScreen by bool("lock_screen", false)
    var lastAlertDay by stringOrNull("last_alert_day")
    var lastSummaryDay by stringOrNull("last_summary_day")
    /** Когда нанесли крем (мс) и когда сработает напоминание (мс); 0 — нет. */
    var spfAppliedAt by long("spf_applied", 0)
    var spfReminderAt by long("spf_at", 0)

    var city: City?
        get() {
            val name = sp.getString("city_name", null) ?: return null
            return City(
                name, sp.getString("city_region", null), sp.getString("city_country", "") ?: "",
                sp.getString("city_lat", "0")!!.toDouble(), sp.getString("city_lon", "0")!!.toDouble()
            )
        }
        set(c) {
            sp.edit().putString("city_name", c?.name).putString("city_region", c?.region)
                .putString("city_country", c?.countryCode)
                .putString("city_lat", c?.lat?.toString()).putString("city_lon", c?.lon?.toString())
                .apply()
        }

    fun saveLocation(lat: Double, lon: Double) = sp.edit()
        .putString("lat", lat.toString()).putString("lon", lon.toString())
        .putLong("loc_time", System.currentTimeMillis()).apply()

    /** Последняя точка, если ей меньше maxAgeMs: UV меняется на десятки километров, GPS дёргать незачем. */
    fun recentLocation(maxAgeMs: Long): Pair<Double, Double>? =
        lastLocation()?.takeIf { System.currentTimeMillis() - sp.getLong("loc_time", 0) < maxAgeMs }

    fun lastLocation(): Pair<Double, Double>? {
        val lat = sp.getString("lat", null)?.toDoubleOrNull() ?: return null
        val lon = sp.getString("lon", null)?.toDoubleOrNull() ?: return null
        return lat to lon
    }

    // --- Кеш прогноза ---
    /** Источник данных (UvSource.id); null — источник по умолчанию. */
    var sourceId by stringOrNull("source")

    /** Сохранить ответ источника целиком: из него берутся и «сейчас», и график, и неделя. */
    fun saveForecast(sourceId: String, raw: String, place: String?, fetchedAt: Long) = sp.edit()
        .putString("fc_source", sourceId).putString("fc_raw", raw)
        .putString("fc_place", place).putLong("fc_time", fetchedAt)
        .apply()

    /** Прогноз из кеша. Разбор запоминается: виджет и экраны читают его часто. */
    fun cachedForecast(): Forecast? {
        val raw = sp.getString("fc_raw", null) ?: return null
        val source = UvSources.byId(sp.getString("fc_source", null))
        val place = sp.getString("fc_place", null)
        val time = sp.getLong("fc_time", 0)
        val key = CacheKey(source.id, raw.length, raw.hashCode(), place, time, clearSky, System.currentTimeMillis() / SLOT_MS)
        memo?.let { (k, f) -> if (k == key) return f }
        return runCatching { source.parse(raw, place, time, clearSky) }.getOrNull()
            ?.also { memo = key to it }
    }

    fun lastData(): UvData? = cachedForecast()?.today

    /** Последняя загрузка не удалась — на виджете показываем ⚠ у времени. */
    var fetchFailed by bool("fetch_failed", false)

    /** Данные устарели: загрузка не удалась или им больше 2 часов (при редком обновлении — интервал + 30 мин). */
    fun isStale(d: UvData, now: Long = System.currentTimeMillis()) =
        fetchFailed || now - d.updatedAt > maxOf(120L, intervalMinutes + 30) * 60_000

    /** Название места из кеша, если координаты сдвинулись меньше чем на radiusM. */
    fun cachedPlace(lat: Double, lon: Double, radiusM: Float): String? {
        val name = sp.getString("geo_name", null) ?: return null
        val cLat = sp.getString("geo_lat", null)?.toDoubleOrNull() ?: return null
        val cLon = sp.getString("geo_lon", null)?.toDoubleOrNull() ?: return null
        val d = FloatArray(1)
        android.location.Location.distanceBetween(lat, lon, cLat, cLon, d)
        return name.takeIf { d[0] < radiusM }
    }

    fun cachePlace(lat: Double, lon: Double, name: String) = sp.edit()
        .putString("geo_lat", lat.toString()).putString("geo_lon", lon.toString()).putString("geo_name", name)
        .apply()

    // Делегаты, чтобы не писать get/set для каждой настройки.
    private fun bool(key: String, def: Boolean) = pref({ getBoolean(key, def) }, { putBoolean(key, it) })
    private fun int(key: String, def: Int) = pref({ getInt(key, def) }, { putInt(key, it) })
    private fun long(key: String, def: Long) = pref({ getLong(key, def) }, { putLong(key, it) })
    private fun stringOrNull(key: String) = pref<String?>({ getString(key, null) }, { putString(key, it) })

    private fun <T> pref(
        get: SharedPreferences.() -> T,
        put: SharedPreferences.Editor.(T) -> Unit,
    ) = object : ReadWriteProperty<Any?, T> {
        override fun getValue(thisRef: Any?, property: KProperty<*>): T = sp.get()
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) = sp.edit().apply { put(value) }.apply()
    }

    private data class CacheKey(
        val source: String, val length: Int, val hash: Int, val place: String?, val time: Long, val clearSky: Boolean,
        /**
         * Номер 15-минутного отрезка: разбор повторяется, чтобы сдвигался текущий час, а после полуночи
         * сменилось «сегодня». 15 минут — потому что пояса бывают со смещением :30 и :45 (Индия, Непал),
         * и местный час начинается на границе такого отрезка, а не часа UTC.
         */
        val slot: Long,
    )

    companion object {
        @Volatile private var memo: Pair<CacheKey, Forecast>? = null
        private const val SLOT_MS = 15 * 60_000L

        const val DEFAULT_INTERVAL = 60L
        /** WorkManager не позволяет периодические задачи чаще 15 минут. */
        val INTERVALS = listOf(15L, 30L, 60L, 120L, 180L, 360L)
        val SPFS = listOf(0, 15, 30, 50)
        /** Языки интерфейса: пустой тег — язык системы. */
        val LANGUAGES = listOf("" to null, "en" to "English", "ru" to "Русский", "de" to "Deutsch",
            "es" to "Español", "fr" to "Français", "he" to "עברית", "zh-CN" to "中文（简体）")

        fun hasLocationPermission(c: Context) =
            ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_COARSE_LOCATION) ==
                PackageManager.PERMISSION_GRANTED

        fun hasBackgroundPermission(c: Context) =
            ContextCompat.checkSelfPermission(c, Manifest.permission.ACCESS_BACKGROUND_LOCATION) ==
                PackageManager.PERMISSION_GRANTED
    }
}
