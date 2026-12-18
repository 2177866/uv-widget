package io.uvwidget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent

class UvWidgetProvider : AppWidgetProvider() {

    override fun onEnabled(context: Context) = UvWorker.schedule(context)

    override fun onDisabled(context: Context) {
        UvWorker.cancel(context)
    }

    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        Prefs(context).lastData()?.let { WidgetRenderer.render(context, it, stale = false) }
            ?: WidgetRenderer.renderMessage(context, context.getString(R.string.loading))
        UvWorker.schedule(context)
        UvWorker.refreshNow(context)
    }

    override fun onAppWidgetOptionsChanged(
        context: Context, mgr: AppWidgetManager, id: Int, newOptions: android.os.Bundle
    ) = WidgetRenderer.renderCached(context)

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_REFRESH) {
            WidgetRenderer.renderMessage(context, context.getString(R.string.updating))
            UvWorker.refreshNow(context)
        }
    }

    companion object {
        const val ACTION_REFRESH = "io.uvwidget.REFRESH"
    }
}
