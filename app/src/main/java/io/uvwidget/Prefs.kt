package io.uvwidget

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
    private val sp = context.getSharedPreferences("uv", Context.MODE_PRIVATE)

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

    fun saveLocation(lat: Double, lon: Double) =
        sp.edit().putString("lat", lat.toString()).putString("lon", lon.toString()).apply()

    fun lastLocation(): Pair<Double, Double>? {
        val lat = sp.getString("lat", null)?.toDoubleOrNull() ?: return null
        val lon = sp.getString("lon", null)?.toDoubleOrNull() ?: return null
        return lat to lon
    }

    fun saveData(d: UvData) = sp.edit()
        .putFloat("uv", d.uv.toFloat())
        .putFloat("max", d.uvMaxToday?.toFloat() ?: -1f)
        .putString("place", d.place)
        .putLong("time", d.updatedAt)
        .putString("hourly", d.hourly.joinToString(","))
        .putInt("cur_hour", d.currentHour)
        .putString("temp", d.temp?.toString())
        .putString("hourly_temp", d.hourlyTemp.joinToString(","))
        .apply()

    fun lastData(): UvData? {
        if (!sp.contains("uv")) return null
        return UvData(
            sp.getFloat("uv", 0f).toDouble(),
            sp.getFloat("max", -1f).toDouble().takeIf { it >= 0 },
            sp.getString("place", null),
            sp.getLong("time", 0),
            sp.getString("hourly", "")!!.split(",").mapNotNull { it.toDoubleOrNull() },
            sp.getInt("cur_hour", 12),
            sp.getString("temp", null)?.toDoubleOrNull(),
            sp.getString("hourly_temp", "")!!.split(",").mapNotNull { it.toDoubleOrNull() },
        )
    }

    // Делегаты, чтобы не писать get/set для каждой настройки.
    private fun bool(key: String, def: Boolean) = pref(key, { getBoolean(key, def) }, { putBoolean(key, it) })
    private fun int(key: String, def: Int) = pref(key, { getInt(key, def) }, { putInt(key, it) })
    private fun long(key: String, def: Long) = pref(key, { getLong(key, def) }, { putLong(key, it) })
    private fun stringOrNull(key: String) = pref<String?>(key, { getString(key, null) }, { putString(key, it) })

    private fun <T> pref(
        @Suppress("UNUSED_PARAMETER") key: String,
        get: SharedPreferences.() -> T,
        put: SharedPreferences.Editor.(T) -> Unit,
    ) = object : ReadWriteProperty<Any?, T> {
        override fun getValue(thisRef: Any?, property: KProperty<*>): T = sp.get()
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) = sp.edit().apply { put(value) }.apply()
    }

    companion object {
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
