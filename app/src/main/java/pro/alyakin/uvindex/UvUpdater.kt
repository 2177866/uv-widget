package pro.alyakin.uvindex

import android.content.Context
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException

/**
 * Один путь обновления для фоновой задачи, главного экрана и настроек:
 * загрузить и сохранить в кеш → виджет → уведомления → часы.
 * Mutex не даёт запустить две загрузки одновременно (например, экран и WorkManager).
 */
object UvUpdater {
    /** Не задано место: нет города и нет геолокации. */
    class NoTargetException : Exception()

    private val mutex = Mutex()

    suspend fun refresh(context: Context): Forecast = mutex.withLock {
        val ctx = context.applicationContext
        val prefs = Prefs(ctx)
        val target = UvRepository.target(ctx) ?: throw NoTargetException()
        try {
            UvRepository.fetch(ctx, target).also { publish(ctx, it.today) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            prefs.fetchFailed = true
            WidgetRenderer.renderCached(ctx)
            throw e
        }
    }

    /**
     * Данные в кеше те же, но изменилась настройка, влияющая на их разбор («UV при ясном небе»):
     * перерисовать виджет, строку на экране блокировки и плитку на часах без запроса в сеть.
     */
    fun republish(context: Context) {
        val ctx = context.applicationContext
        val d = Prefs(ctx).lastData() ?: return
        WidgetRenderer.renderCached(ctx)
        Notifier.updateStatus(ctx, d)
        WearSync.push(ctx, d, urgent = false)
    }

    /** Ответ уже в кеше (UvRepository.fetch) — раздаём его виджету, уведомлениям и часам. */
    private fun publish(ctx: Context, d: UvData) {
        Prefs(ctx).fetchFailed = false
        WidgetRenderer.render(ctx, d)
        Notifier.afterUpdate(ctx, d)
        WearSync.push(ctx, d, urgent = true)
    }
}
