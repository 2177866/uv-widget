package pro.alyakin.uvindex

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Напоминание обновить крем через N минут после нанесения. */
object SpfReminder {
    private const val WORK = "spf_reminder"

    /** @param appliedAt когда нанесли крем (мс); по умолчанию — сейчас. */
    fun start(ctx: Context, appliedAt: Long = System.currentTimeMillis()) {
        val prefs = Prefs(ctx)
        val uv = prefs.lastData()?.uv ?: 5.0
        val minutes = Sun.reapplyMinutes(uv, prefs.skinType, prefs.spf)
        val at = appliedAt + minutes * 60_000L
        val delay = (at - System.currentTimeMillis()).coerceAtLeast(60_000L)
        val req = OneTimeWorkRequestBuilder<SpfWorker>()
            .setInitialDelay(delay, TimeUnit.MILLISECONDS).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(WORK, ExistingWorkPolicy.REPLACE, req)
        prefs.spfAppliedAt = appliedAt
        prefs.spfReminderAt = System.currentTimeMillis() + delay
        Notifier.cancelSpf(ctx)
    }

    fun stop(ctx: Context) {
        WorkManager.getInstance(ctx).cancelUniqueWork(WORK)
        Prefs(ctx).apply { spfReminderAt = 0; spfAppliedAt = 0 }
    }
}

class SpfWorker(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {
    override fun doWork(): Result {
        Prefs(applicationContext).spfReminderAt = 0
        Notifier.showSpfReminder(applicationContext)
        return Result.success()
    }
}

/** Кнопка «Нанёс — напомнить снова» в уведомлении. */
class SpfReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_APPLIED) SpfReminder.start(context)
    }

    companion object {
        const val ACTION_APPLIED = "pro.alyakin.uvindex.SPF_APPLIED"
    }
}
