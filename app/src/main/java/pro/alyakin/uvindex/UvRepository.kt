package pro.alyakin.uvindex

import android.annotation.SuppressLint
import android.content.Context
import android.location.Address
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.resume

/** Где брать данные: место (город или геолокация), загрузка из источника, кеш, поиск городов. */
object UvRepository {

    /** Где показывать UV: выбранный город или геолокация телефона. */
    suspend fun target(context: Context): Target? {
        val prefs = Prefs(context)
        if (!prefs.useGps) {
            return prefs.city?.let { Target(it.lat, it.lon, it.name) }
        }
        return gpsLocation(context)?.let { Target(it.first, it.second, null) }
    }

    @SuppressLint("MissingPermission")
    private suspend fun gpsLocation(context: Context): Pair<Double, Double>? {
        val prefs = Prefs(context)
        prefs.recentLocation(LOCATION_CACHE_MS)?.let { return it }
        if (Prefs.hasLocationPermission(context)) {
            val loc = currentLocation(context) ?: lastKnown(context)
            if (loc != null) {
                prefs.saveLocation(loc.latitude, loc.longitude)
                return loc.latitude to loc.longitude
            }
        }
        return prefs.lastLocation()
    }

    /**
     * Геолокация средствами самого Android (LocationManager), без Google Play Services:
     * так приложение работает и на телефонах без сервисов Google.
     */
    @SuppressLint("MissingPermission")
    private suspend fun currentLocation(context: Context): Location? {
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val provider = listOf(LocationManager.FUSED_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.GPS_PROVIDER)
            .firstOrNull { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) } ?: return null
        return withTimeoutOrNull(20_000) {
            suspendCancellableCoroutine { cont ->
                val cancel = CancellationSignal()
                cont.invokeOnCancellation { cancel.cancel() }
                runCatching {
                    lm.getCurrentLocation(provider, cancel, context.mainExecutor) { if (cont.isActive) cont.resume(it) }
                }.onFailure { if (cont.isActive) cont.resume(null) }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun lastKnown(context: Context): Location? {
        val lm = context.getSystemService(LocationManager::class.java) ?: return null
        val now = SystemClock.elapsedRealtimeNanos()
        return runCatching {
            lm.getProviders(true).mapNotNull { lm.getLastKnownLocation(it) }
                // Точка старше суток могла остаться в другом городе — лучше спросить заново.
                .filter { now - it.elapsedRealtimeNanos < MAX_FIX_AGE_NS }
                .maxByOrNull { it.elapsedRealtimeNanos }
        }.getOrNull()
    }

    /**
     * Загрузить прогноз из выбранного источника, сохранить ответ в кеш и вернуть разобранным.
     * Сеть и геокодер — в фоновом потоке.
     */
    suspend fun fetch(context: Context, t: Target): Forecast = withContext(Dispatchers.IO) {
        val prefs = Prefs(context)
        val source = UvSources.byId(prefs.sourceId)
        val raw = source.download(t, prefs.fahrenheit)
        val place = t.place ?: placeName(context, t.lat, t.lon)
        val now = System.currentTimeMillis()
        val forecast = source.parse(raw, place, now, prefs.clearSky)
        prefs.saveForecast(source.id, raw, place, now)
        forecast
    }

    /** Поиск города в стране через Open-Meteo Geocoding. */
    suspend fun searchCities(query: String, countryCode: String?): List<City> = withContext(Dispatchers.IO) {
        val url = "https://geocoding-api.open-meteo.com/v1/search?count=20&format=json" +
            "&language=" + Locale.getDefault().language + "&name=" + URLEncoder.encode(query.trim(), "UTF-8") +
            (countryCode?.let { "&countryCode=$it" } ?: "")
        parseCities(Http.get(url))
    }

    internal fun parseCities(raw: String): List<City> =
        geoJson.decodeFromString<GeoResponse>(raw).results.map {
            City(it.name, it.admin1?.ifBlank { null }, it.countryCode.orEmpty(), it.latitude, it.longitude)
        }

    private val geoJson = Json { ignoreUnknownKeys = true }

    @Serializable
    private class GeoResponse(val results: List<GeoCity> = emptyList())

    @Serializable
    private class GeoCity(
        val name: String,
        val admin1: String? = null,
        @SerialName("country_code") val countryCode: String? = null,
        val latitude: Double,
        val longitude: Double,
    )

    private suspend fun placeName(context: Context, lat: Double, lon: Double): String? {
        val prefs = Prefs(context)
        prefs.cachedPlace(lat, lon, CACHE_RADIUS_M)?.let { return it }
        val name = geocode(context, lat, lon)?.let { it.locality ?: it.subAdminArea ?: it.adminArea }
        if (name != null) prefs.cachePlace(lat, lon, name)
        return name
    }

    /** Адрес по координатам. Android 13+ — асинхронный API; старый синхронный — только на 12. */
    private suspend fun geocode(context: Context, lat: Double, lon: Double): Address? {
        val geocoder = Geocoder(context, Locale.getDefault())
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            @Suppress("DEPRECATION")
            return runCatching { geocoder.getFromLocation(lat, lon, 1)?.firstOrNull() }.getOrNull()
        }
        return withTimeoutOrNull(GEOCODER_TIMEOUT_MS) {
            suspendCancellableCoroutine { cont ->
                geocoder.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                    override fun onGeocode(list: MutableList<Address>) { if (cont.isActive) cont.resume(list.firstOrNull()) }
                    override fun onError(message: String?) { if (cont.isActive) cont.resume(null) }
                })
            }
        }
    }

    /** Точка геолокации считается актуальной 45 минут. */
    private const val LOCATION_CACHE_MS = 45 * 60 * 1000L
    private const val MAX_FIX_AGE_NS = 24 * 60 * 60 * 1_000_000_000L
    private const val CACHE_RADIUS_M = 5_000f
    private const val GEOCODER_TIMEOUT_MS = 10_000L
}
