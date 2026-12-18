package pro.alyakin.uvindex

import android.content.Context
import androidx.work.*
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException

class UvWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        return try {
            UvUpdater.refresh(ctx)
            Result.success()
        } catch (e: CancellationException) {
            // Задачу отменил WorkManager — это не ошибка загрузки, повторять не нужно.
            throw e
        } catch (_: UvUpdater.NoTargetException) {
            WidgetRenderer.renderMessage(
                ctx, ctx.getString(if (Prefs(ctx).useGps) R.string.need_location else R.string.need_city)
            )
            Result.success()
        } catch (_: Exception) {
            // Виджет уже перерисован с ⚠ внутри UvUpdater.
            if (runAttemptCount < 3) Result.retry() else Result.success()
        }
    }

    companion object {
        private const val PERIODIC = "uv_periodic"
        private const val TICK = "uv_tick"
        private const val ONCE = "uv_once"
        private val NET = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(ctx: Context, replace: Boolean = false) {
            val minutes = Prefs(ctx).intervalMinutes
            val req = PeriodicWorkRequestBuilder<UvWorker>(minutes, TimeUnit.MINUTES)
                .setConstraints(NET).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                PERIODIC,
                if (replace) ExistingPeriodicWorkPolicy.CANCEL_AND_REENQUEUE
                else ExistingPeriodicWorkPolicy.KEEP,
                req
            )
            // Значение по линии прогноза и ⚠ меняются со временем и без сети: перерисовываем из кеша.
            val tick = PeriodicWorkRequestBuilder<UvTickWorker>(TICK_MINUTES, TimeUnit.MINUTES).build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(TICK, ExistingPeriodicWorkPolicy.KEEP, tick)
        }

        fun refreshNow(ctx: Context) {
            val req = OneTimeWorkRequestBuilder<UvWorker>().setConstraints(NET)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST).build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(ONCE, ExistingWorkPolicy.REPLACE, req)
        }

        fun cancel(ctx: Context) = WorkManager.getInstance(ctx).run {
            cancelUniqueWork(PERIODIC); cancelUniqueWork(TICK)
        }

        private const val TICK_MINUTES = 30L
    }
}

/**
 * Перерисовка из кеша без сети, раз в 30 минут: виджет, строка на экране блокировки и часы
 * двигаются по сохранённому прогнозу, а устаревшие данные получают ⚠, даже если загрузки не было.
 */
class UvTickWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        UvUpdater.republish(applicationContext)
        return Result.success()
    }
}
