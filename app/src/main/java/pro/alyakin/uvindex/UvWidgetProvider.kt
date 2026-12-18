package pro.alyakin.uvindex

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

class UvWidgetProvider : AppWidgetProvider() {

    override fun onEnabled(context: Context) = UvWorker.schedule(context)

    override fun onDisabled(context: Context) {
        UvWorker.cancel(context)
    }

    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        Prefs(context).lastData()?.let { WidgetRenderer.render(context, it) }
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
            val prefs = Prefs(context)
            val last = prefs.lastData()
            if (!online(context)) {
                // Без сети задача всё равно не запустится: сразу показываем кеш с ⚠ вместо вечного «Обновление…».
                prefs.fetchFailed = true
                if (last != null) WidgetRenderer.render(context, last)
                else WidgetRenderer.renderMessage(context, context.getString(R.string.no_network))
                return
            }
            // Данные остаются на месте, у времени появляется ↻ до прихода новых.
            if (last != null) WidgetRenderer.render(context, last, updating = true)
            else WidgetRenderer.renderMessage(context, context.getString(R.string.updating))
            UvWorker.refreshNow(context)
        }
    }

    private fun online(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    companion object {
        const val ACTION_REFRESH = "pro.alyakin.uvindex.REFRESH"
    }
}
