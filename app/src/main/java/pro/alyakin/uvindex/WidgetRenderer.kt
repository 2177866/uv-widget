package pro.alyakin.uvindex

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.view.View
import android.widget.RemoteViews
import java.util.Date

object WidgetRenderer {

    private val TEXT_IDS = intArrayOf(R.id.uv_level, R.id.uv_advice, R.id.uv_burn)
    private val TEXT2_IDS = intArrayOf(R.id.uv_max, R.id.uv_place)

    /** Отметка ⚠ берётся из настроек: последняя загрузка не удалась или данные старые. */
    fun render(ctx: Context, d: UvData, updating: Boolean = false) {
        val p = Prefs(ctx)
        val stale = p.isStale(d)
        push(ctx) { v, wDp, hDp -> fill(ctx, v, d, stale, p.showChart, wDp, hDp, updating) }
    }

    /** Готовые RemoteViews заданного размера (превью в настройках и debug-экран). */
    fun build(ctx: Context, d: UvData?, chart: Boolean, wDp: Int, hDp: Int): RemoteViews {
        val v = RemoteViews(ctx.packageName, layout(chart))
        if (d != null) fill(ctx, v, d, false, chart, wDp, hDp) else message(ctx, v, ctx.getString(R.string.loading))
        return v
    }

    private fun layout(chart: Boolean) = if (chart) R.layout.widget_uv_chart else R.layout.widget_uv

    /** Цвет подложки, текста и прозрачность — по настройкам. */
    private fun applyTheme(ctx: Context, v: RemoteViews) {
        val p = Prefs(ctx)
        val l = Triple(ctx.getColor(R.color.wl_bg), ctx.getColor(R.color.wl_text), ctx.getColor(R.color.wl_text2))
        val d = Triple(ctx.getColor(R.color.wd_bg), ctx.getColor(R.color.wd_text), ctx.getColor(R.color.wd_text2))
        // Для «Системного» лаунчер сам выберет светлый/тёмный вариант при отрисовке.
        val (day, night) = when (p.widgetTheme) { 1 -> l to l; 2 -> d to d; else -> l to d }
        v.setColorInt(R.id.bg, "setColorFilter", day.first, night.first)
        v.setInt(R.id.bg, "setImageAlpha", (p.bgOpacity.coerceIn(0, 100) * 255 / 100))
        TEXT_IDS.forEach { v.setColorInt(it, "setTextColor", day.second, night.second) }
        TEXT2_IDS.forEach { v.setColorInt(it, "setTextColor", day.third, night.third) }
        v.setColorInt(R.id.refresh, "setColorFilter", day.third, night.third)
    }


    private fun fill(
        ctx: Context, v: RemoteViews, d: UvData, stale: Boolean, chart: Boolean, wDp: Int, hDp: Int,
        updating: Boolean = false,
    ) {
        val p = Prefs(ctx)
        applyTheme(ctx, v)
        val uv = d.uvNow()
        val (label, color) = Sun.level(ctx, uv)
        // Данные не за сегодня (по времени места) — показываем дату, а не только время.
        val fetchedDay = java.time.Instant.ofEpochMilli(d.updatedAt).atOffset(d.zone).toLocalDate()
        val time = if (fetchedDay == d.localNow().toLocalDate())
            android.text.format.DateFormat.getTimeFormat(ctx).format(Date(d.updatedAt))
        else android.text.format.DateFormat.getMediumDateFormat(ctx).format(Date(d.updatedAt)) + " " +
            android.text.format.DateFormat.getTimeFormat(ctx).format(Date(d.updatedAt))
        // ☀ — показан UV при ясном небе, ⚠ — данные устарели.
        val stamp = (time + (if (p.clearSky) " ☀" else "") + (if (stale) " ⚠" else "") + if (updating) " ↻" else "")
            .takeIf { p.showTime || updating }
        val window = Sun.windowText(ctx, d.hourly).takeIf { p.showWindow && d.hourly.isNotEmpty() }
        val max = d.uvMaxToday?.let { ctx.getString(R.string.max_fmt, Sun.formatUv(it)) }?.takeIf { p.showMax }
        val burn = Sun.burnMinutes(uv, p.skinType)
            ?.let { ctx.getString(R.string.burn_fmt, Sun.formatMinutes(ctx, it)) }?.takeIf { p.showBurn }
        val temp = Sun.temp(d.temp)?.takeIf { p.showTemp }
        val place = d.place?.takeIf { p.showPlace }
        val narrow = wDp < 220

        v.setTextViewText(R.id.uv_value, Sun.formatUv(uv))
        // «10.3» — четыре знака: уменьшаем шрифт, чтобы число осталось в круге.
        if (uv >= 9.95) v.setTextViewTextSize(R.id.uv_value, android.util.TypedValue.COMPLEX_UNIT_SP, if (chart) 14f else 18f)
        v.setInt(R.id.circle, "setColorFilter", color)

        // Значки защиты: в узком виджете — только эмодзи, в широком — с подписями.
        val advice = when {
            !p.showIcons -> null
            chart && wDp >= 300 -> Sun.adviceText(ctx, uv)
            else -> Sun.adviceEmoji(uv)
        }
        v.setTextViewText(R.id.uv_advice, advice ?: "")
        v.setViewVisibility(R.id.uv_advice, if (advice != null) View.VISIBLE else View.GONE)

        if (!chart) {
            v.setTextViewText(R.id.uv_level, label)
            // На минимальном размере «макс» не помещается.
            val second = listOfNotNull(temp, window, max.takeIf { wDp >= 150 })
            v.setTextViewText(R.id.uv_max, second.joinToString(" · "))
            v.setViewVisibility(R.id.uv_max, if (second.isEmpty()) View.GONE else View.VISIBLE)
            v.setTextViewText(R.id.uv_burn, burn ?: "")
            v.setViewVisibility(R.id.uv_burn, if (burn != null) View.VISIBLE else View.GONE)
            val last = listOfNotNull(place, stamp)
            v.setTextViewText(R.id.uv_place, last.joinToString(" · "))
            v.setViewVisibility(R.id.uv_place, if (last.isEmpty()) View.GONE else View.VISIBLE)
            v.setViewVisibility(R.id.chart, View.GONE)
            return
        }

        // Режим графика. Шапка подстраивается под ширину:
        //  узкий (<220):   «уровень · t°» / «защита · ожог · время»
        //  средний (<300): «уровень · t°» / «ожог · время», справа защита и макс
        //  широкий:        «уровень · t° · ожог» / «город · время», справа защита и макс
        val right = listOfNotNull(window, max).joinToString("\n")
        when {
            narrow -> {
                v.setViewVisibility(R.id.uv_max, View.GONE)
                v.setTextViewText(R.id.uv_level, listOfNotNull(label, temp).joinToString(" · "))
                v.setTextViewText(R.id.uv_place, listOfNotNull(window, burn, stamp).joinToString(" · "))
            }
            wDp < 300 -> {
                v.setViewVisibility(R.id.uv_max, if (right.isEmpty()) View.GONE else View.VISIBLE)
                v.setTextViewText(R.id.uv_max, right)
                v.setTextViewText(R.id.uv_level, listOfNotNull(label, temp).joinToString(" · "))
                v.setTextViewText(R.id.uv_place, listOfNotNull(burn ?: place, stamp).joinToString(" · "))
            }
            else -> {
                v.setViewVisibility(R.id.uv_max, if (right.isEmpty()) View.GONE else View.VISIBLE)
                v.setTextViewText(R.id.uv_max, right)
                v.setTextViewText(R.id.uv_level, listOfNotNull(label, temp, burn).joinToString(" · "))
                v.setTextViewText(R.id.uv_place, listOfNotNull(place, stamp).joinToString(" · "))
            }
        }
        if (d.hourly.isNotEmpty()) {
            val header = 52 + if (advice != null) 16 else 0
            val chartHDp = (hDp - header).coerceAtLeast(40)
            // Узкий виджет (2×2) — 5 ближайших часов, шире — сколько влезет (весь день, если помещается).
            val maxBars = if (narrow) 5 else ((wDp - 16) / 14).coerceIn(5, 24)
            val temps = d.hourlyTemp.takeIf { p.chartTemp && it.size >= 24 }
            fun chartFor(text: Int) = ChartRenderer.draw(
                d.hourly, d.nowPosition(), d.currentHour, maxBars, (wDp - 16) * 3, chartHDp * 3,
                textColor = text, temps = temps,
            )
            val light = ctx.getColor(R.color.wl_text)
            val dark = ctx.getColor(R.color.wd_text)
            when (p.widgetTheme) {
                1 -> v.setImageViewBitmap(R.id.chart, chartFor(light))
                2 -> v.setImageViewBitmap(R.id.chart, chartFor(dark))
                // Системная тема: два варианта картинки, лаунчер сам выберет нужный при смене дня/ночи.
                else -> v.setIcon(R.id.chart, "setImageIcon",
                    Icon.createWithBitmap(chartFor(light)), Icon.createWithBitmap(chartFor(dark)))
            }
            v.setViewVisibility(R.id.chart, View.VISIBLE)
        } else {
            v.setViewVisibility(R.id.chart, View.GONE)
        }
    }

    private fun message(ctx: Context, v: RemoteViews, msg: String) {
        applyTheme(ctx, v)
        v.setTextViewText(R.id.uv_value, "--")
        v.setTextViewText(R.id.uv_level, ctx.getString(R.string.uv_index))
        v.setTextViewText(R.id.uv_max, "")
        v.setViewVisibility(R.id.uv_advice, View.GONE)
        v.setViewVisibility(R.id.uv_burn, View.GONE)
        v.setViewVisibility(R.id.uv_place, View.VISIBLE)
        v.setTextViewText(R.id.uv_place, msg)
        v.setViewVisibility(R.id.chart, View.GONE)
    }

    fun renderMessage(ctx: Context, msg: String) = push(ctx) { v, _, _ -> message(ctx, v, msg) }

    /** Перерисовать из кеша (после изменения размера или настроек). */
    fun renderCached(ctx: Context) {
        Prefs(ctx).lastData()?.let { render(ctx, it) }
    }

    private fun push(ctx: Context, fill: (RemoteViews, Int, Int) -> Unit) {
        val mgr = AppWidgetManager.getInstance(ctx)
        val ids = mgr.getAppWidgetIds(ComponentName(ctx, UvWidgetProvider::class.java))
        val layout = layout(Prefs(ctx).showChart)
        for (id in ids) {
            val opts = mgr.getAppWidgetOptions(id)
            // В портретной ориентации ширина ≈ MIN_WIDTH, высота ≈ MAX_HEIGHT.
            val wDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 110).coerceAtLeast(80)
            val hDp = opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110).coerceAtLeast(80)
            val v = RemoteViews(ctx.packageName, layout)
            fill(v, wDp, hDp)
            // Нажатие на виджет открывает приложение, значок в углу — обновляет данные.
            v.setOnClickPendingIntent(android.R.id.background, openIntent(ctx))
            v.setOnClickPendingIntent(R.id.refresh, refreshIntent(ctx))
            mgr.updateAppWidget(id, v)
        }
    }

    private fun openIntent(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 1, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun refreshIntent(ctx: Context): PendingIntent {
        val i = Intent(ctx, UvWidgetProvider::class.java).setAction(UvWidgetProvider.ACTION_REFRESH)
        return PendingIntent.getBroadcast(
            ctx, 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
