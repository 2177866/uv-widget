package io.uvwidget

import android.content.Context
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable

/** Отправляет последние данные на часы (плитка Wear OS). Без часов — просто ничего не происходит. */
object WearSync {
    const val PATH = "/uv"

    fun push(ctx: Context, d: UvData) {
        runCatching {
            val req = PutDataMapRequest.create(PATH).apply {
                dataMap.putDouble("uv", d.uv)
                dataMap.putDouble("max", d.uvMaxToday ?: -1.0)
                dataMap.putString("place", d.place ?: "")
                dataMap.putLong("time", d.updatedAt)
                dataMap.putString("window", Sun.windowText(ctx, d.hourly))
                dataMap.putString("label", Sun.level(ctx, d.uv).first)
                val burn = Sun.burnMinutes(d.uv, Prefs(ctx).skinType)
                dataMap.putString("burn", burn?.let { ctx.getString(R.string.burn_fmt, Sun.formatMinutes(ctx, it)) } ?: "")
            }.asPutDataRequest().setUrgent()
            Wearable.getDataClient(ctx).putDataItem(req)
        }
    }
}
