package pro.alyakin.uvindex

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import kotlin.math.roundToInt

object Notifier {
    private const val CH_UV = "uv_alerts"
    private const val CH_SPF = "spf_reminder"
    private const val CH_STATUS = "uv_status"
    private const val ID_ALERT = 1
    private const val ID_SUMMARY = 2
    private const val ID_SPF = 3
    private const val ID_STATUS = 4
    private const val SUMMARY_FROM_HOUR = 7

    /** Создаёт каналы; при смене языка повторный вызов обновляет их названия. */
    fun createChannels(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH_UV, ctx.getString(R.string.ch_uv), NotificationManager.IMPORTANCE_DEFAULT)
                .apply { description = ctx.getString(R.string.ch_uv_desc) }
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_SPF, ctx.getString(R.string.ch_spf), NotificationManager.IMPORTANCE_HIGH)
        )
        // Без звука и вибрации, но не «беззвучная» важность: такие уведомления Pixel показывает на экране блокировки.
        nm.createNotificationChannel(
            NotificationChannel(CH_STATUS, ctx.getString(R.string.ch_status), NotificationManager.IMPORTANCE_DEFAULT)
                .apply {
                    setSound(null, null); enableVibration(false); setShowBadge(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
        )
    }

    fun canNotify(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    /** Вызывается после каждого обновления данных. */
    fun afterUpdate(ctx: Context, d: UvData) {
        val prefs = Prefs(ctx)
        // «Сегодня» и «после 7 утра» — по времени места, для которого данные, а не телефона.
        val now = d.localNow()
        val today = now.toLocalDate().toString()

        if (prefs.alertEnabled && d.uv >= prefs.alertThreshold && prefs.lastAlertDay != today) {
            val (label, _) = Sun.level(ctx, d.uv)
            val burn = Sun.burnMinutes(d.uv, prefs.skinType)
                ?.let { " " + ctx.getString(R.string.n_alert_burn_fmt, Sun.formatMinutes(ctx, it)) } ?: ""
            show(ctx, CH_UV, ID_ALERT,
                ctx.getString(R.string.n_alert_title_fmt, d.uv.roundToInt(), label),
                ctx.getString(R.string.n_alert_text_fmt, prefs.alertThreshold) + burn)
            prefs.lastAlertDay = today
        }

        if (prefs.summaryEnabled && prefs.lastSummaryDay != today &&
            now.hour >= SUMMARY_FROM_HOUR && d.hourly.isNotEmpty()
        ) {
            val window = Sun.protectionWindow(d.hourly)
            val max = d.uvMaxToday?.roundToInt() ?: d.hourly.max().roundToInt()
            val text = if (window == null) ctx.getString(R.string.n_summary_low_fmt, max)
                else ctx.getString(R.string.n_summary_text_fmt, window.first, window.second, max)
            show(ctx, CH_UV, ID_SUMMARY,
                ctx.getString(R.string.n_summary_title) + (d.place?.let { " · $it" } ?: ""), text)
            prefs.lastSummaryDay = today
        }

        updateStatus(ctx, d)
    }

    /** Постоянное уведомление с текущим UV — видно на экране блокировки и в строке состояния. */
    fun updateStatus(ctx: Context, d: UvData? = Prefs(ctx).lastData()) {
        val prefs = Prefs(ctx)
        if (!prefs.lockScreen || d == null || !canNotify(ctx)) {
            NotificationManagerCompat.from(ctx).cancel(ID_STATUS)
            return
        }
        val uv = d.uvNow()
        val (label, color) = Sun.level(ctx, uv)
        val title = listOfNotNull(
            ctx.getString(R.string.uv_now_fmt, uv.roundToInt().toString(), label),
            Sun.temp(d.temp)?.takeIf { prefs.showTemp },
        ).joinToString(" · ")
        val text = listOfNotNull(
            Sun.adviceEmoji(uv),
            Sun.windowText(ctx, d.hourly).takeIf { d.hourly.isNotEmpty() },
            Sun.burnMinutes(uv, prefs.skinType)?.let { ctx.getString(R.string.burn_fmt, Sun.formatMinutes(ctx, it)) },
            d.place,
        ).joinToString(" · ")
        val n = NotificationCompat.Builder(ctx, CH_STATUS)
            .setSmallIcon(numberIcon(uv.roundToInt()))
            .setColor(color)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(openApp(ctx, ID_STATUS))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .build()
        notify(ctx, ID_STATUS, n)
    }

    /** Значок для строки состояния — цифра UV (белая маска, систему раскрашивает сама). */
    private fun numberIcon(value: Int): IconCompat {
        val size = 96
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = if (value >= 10) 72f else 88f
        }
        val y = size / 2f - (p.descent() + p.ascent()) / 2
        Canvas(bmp).drawText(value.toString(), size / 2f, y, p)
        return IconCompat.createWithBitmap(bmp)
    }

    fun showSpfReminder(ctx: Context) {
        val again = PendingIntent.getBroadcast(
            ctx, 0, Intent(ctx, SpfReceiver::class.java).setAction(SpfReceiver.ACTION_APPLIED),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        show(ctx, CH_SPF, ID_SPF, ctx.getString(R.string.n_spf_title), ctx.getString(R.string.n_spf_text),
            NotificationCompat.Action(0, ctx.getString(R.string.n_spf_again), again))
    }

    fun cancelSpf(ctx: Context) = NotificationManagerCompat.from(ctx).cancel(ID_SPF)

    private fun openApp(ctx: Context, id: Int) = PendingIntent.getActivity(
        ctx, id, Intent(ctx, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun show(ctx: Context, ch: String, id: Int, title: String, text: String,
                     action: NotificationCompat.Action? = null) {
        if (!canNotify(ctx)) return
        val n = NotificationCompat.Builder(ctx, ch)
            .setSmallIcon(R.drawable.ic_sun)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openApp(ctx, id))
            .setAutoCancel(true)
            .apply { action?.let { addAction(it) } }
            .build()
        notify(ctx, id, n)
    }

    private fun notify(ctx: Context, id: Int, n: Notification) {
        try {
            NotificationManagerCompat.from(ctx).notify(id, n)
        } catch (_: SecurityException) {
        }
    }
}
