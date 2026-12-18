package io.uvwidget

import android.content.Context
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.cancellation.CancellationException

/**
 * Один путь обновления для фоновой задачи, главного экрана и настроек:
 * загрузить → сохранить → виджет → уведомления → часы.
 * Mutex не даёт запустить две загрузки одновременно (например, экран и WorkManager).
 */
object UvUpdater {
    /** Не задано место: нет города и нет геолокации. */
    class NoTargetException : Exception()

    private val mutex = Mutex()

    suspend fun refresh(context: Context): UvData = mutex.withLock {
        val ctx = context.applicationContext
        val prefs = Prefs(ctx)
        val target = UvRepository.target(ctx) ?: throw NoTargetException()
        try {
            UvRepository.fetch(ctx, target).also { publish(ctx, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            prefs.fetchFailed = true
            WidgetRenderer.renderCached(ctx)
            throw e
        }
    }

    private fun publish(ctx: Context, d: UvData) {
        val prefs = Prefs(ctx)
        prefs.saveData(d)
        prefs.fetchFailed = false
        WidgetRenderer.render(ctx, d)
        Notifier.afterUpdate(ctx, d)
        WearSync.push(ctx, d)
    }
}
