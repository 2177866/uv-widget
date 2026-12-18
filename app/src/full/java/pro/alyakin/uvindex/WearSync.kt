package pro.alyakin.uvindex

import android.content.Context
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable

/**
 * Отправляет последние данные на часы (плитка Wear OS). Без часов — просто ничего не происходит.
 * Передаются только числа: подписи часы берут из своих ресурсов, на языке часов.
 */
object WearSync {
    const val PATH = "/uv"

    /**
     * @param urgent будить часы сразу. Только для новой загрузки: перерисовка из кеша (тик раз в 30 минут,
     * смена настройки) ждёт обычной синхронизации, иначе часы просыпаются каждые полчаса и тратят батарею.
     */
    fun push(ctx: Context, d: UvData, urgent: Boolean) {
        val req = PutDataMapRequest.create(PATH).apply {
            val window = Sun.protectionWindow(d.hourly)
            // То же значение по линии прогноза, что в виджете и уведомлении.
            val uv = d.uvNow()
            dataMap.putDouble("uv", uv)
            dataMap.putDouble("max", d.uvMaxToday ?: -1.0)
            dataMap.putString("place", d.place ?: "")
            dataMap.putLong("time", d.updatedAt)
            dataMap.putInt("win_from", window?.first ?: -1)
            dataMap.putInt("win_to", window?.second ?: -1)
            dataMap.putInt("burn_min", Sun.burnMinutes(uv, Prefs(ctx).skinType) ?: -1)
        }.asPutDataRequest().apply { if (urgent) setUrgent() }
        runCatching { Wearable.getDataClient(ctx).putDataItem(req) }
    }
}
