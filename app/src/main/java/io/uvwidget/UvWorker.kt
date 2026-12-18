package io.uvwidget

import android.content.Context
import androidx.work.*
import java.util.concurrent.TimeUnit

class UvWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        val prefs = Prefs(ctx)
        val target = UvRepository.target(ctx)
        if (target == null) {
            WidgetRenderer.renderMessage(
                ctx, ctx.getString(if (prefs.useGps) R.string.need_location else R.string.need_city)
            )
            return Result.success()
        }
        return try {
            val data = UvRepository.fetch(ctx, target)
            prefs.saveData(data)
            WidgetRenderer.render(ctx, data, stale = false)
            Notifier.afterUpdate(ctx, data)
            WearSync.push(ctx, data)
            Result.success()
        } catch (e: Exception) {
            prefs.lastData()?.let { WidgetRenderer.render(ctx, it, stale = true) }
            if (runAttemptCount < 3) Result.retry() else Result.success()
        }
    }

    companion object {
        private const val PERIODIC = "uv_periodic"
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
        }

        fun refreshNow(ctx: Context) {
            val req = OneTimeWorkRequestBuilder<UvWorker>().setConstraints(NET)
                .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST).build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(ONCE, ExistingWorkPolicy.REPLACE, req)
        }

        fun cancel(ctx: Context) = WorkManager.getInstance(ctx).cancelUniqueWork(PERIODIC)
    }
}
