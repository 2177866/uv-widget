package io.uvwidget.wear

import androidx.wear.tiles.TileService
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataEventBuffer
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.WearableListenerService

/** Получает данные с телефона, сохраняет их и просит систему перерисовать плитку. */
class PhoneDataListener : WearableListenerService() {
    override fun onDataChanged(events: DataEventBuffer) {
        for (e in events) {
            if (e.type != DataEvent.TYPE_CHANGED || e.dataItem.uri.path != "/uv") continue
            val m = DataMapItem.fromDataItem(e.dataItem).dataMap
            getSharedPreferences("uv", MODE_PRIVATE).edit()
                .putFloat("uv", m.getDouble("uv").toFloat())
                .putFloat("max", m.getDouble("max").toFloat())
                .putString("place", m.getString("place"))
                .putLong("time", m.getLong("time"))
                .putString("window", m.getString("window"))
                .putString("burn", m.getString("burn"))
                .putString("label", m.getString("label"))
                .apply()
        }
        TileService.getUpdater(this).requestUpdate(UvTileService::class.java)
    }
}
