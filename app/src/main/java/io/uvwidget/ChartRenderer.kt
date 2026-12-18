package io.uvwidget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/** Графики: почасовой UV столбиками (+ линия температуры) и UV/температура по дням. */
object ChartRenderer {

    private fun alpha(c: Int, a: Int) = Color.argb(a, Color.red(c), Color.green(c), Color.blue(c))

    /**
     * Какие часы показать. Весь светлый день (от первого до последнего часа с UV, с запасом в час),
     * если влезает. Иначе — maxBars часов начиная с текущего; а если впереди уже темно
     * (вечер на узком виджете) — часы вокруг дневного максимума, чтобы не рисовать пустые столбики.
     */
    internal fun window(hourly: List<Double>, currentHour: Int, maxBars: Int): List<Int> {
        val lit = hourly.indices.filter { hourly[it] >= 0.05 }
        val from = minOf((lit.firstOrNull() ?: 6) - 1, currentHour).coerceIn(0, 23)
        val to = maxOf((lit.lastOrNull() ?: 18) + 1, currentHour).coerceIn(0, 23)
        if (to - from + 1 <= maxBars) return (from..to).toList()
        val last = 24 - maxBars
        var start = currentHour.coerceIn(0, last)
        if (lit.isNotEmpty() && (start until start + maxBars).none { it in lit }) {
            val peak = hourly.indices.maxBy { hourly[it] }
            start = (peak - maxBars / 2).coerceIn(0, last)
        }
        return (start until start + maxBars).toList()
    }

    /**
     * @param maxBars сколько столбцов помещается по ширине. Если весь светлый день
     * не влезает — показываем окно, начиная с текущего часа (на узком виджете это 4 часа вперёд).
     * @param temps почасовая температура на сутки или null — без линии температуры.
     */
    fun draw(
        hourly: List<Double>, currentHour: Int, maxBars: Int, w: Int, h: Int,
        textColor: Int = Color.WHITE, temps: List<Double>? = null, lineColor: Int = textColor,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        if (hourly.isEmpty()) return bmp
        val c = Canvas(bmp)
        val hours = window(hourly, currentHour, maxBars)
        val everyHour = hours.size <= 8

        val labelH = 34f
        // Если есть температура — сверху отдельная полоса под линию, чтобы подписи не налезали на столбики.
        val strip = if (temps != null) h * 0.28f else 0f
        val topPad = strip + 34f
        val chartH = h - labelH - topPad
        val scaleMax = max(3.0, ceil(hourly.slice(hours).maxOrNull() ?: 3.0))
        val slot = w.toFloat() / hours.size
        val barW = slot * 0.7f

        val bar = Paint(Paint.ANTI_ALIAS_FLAG)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = alpha(textColor, 170); textSize = 22f; textAlign = Paint.Align.CENTER
        }
        val valText = Paint(text).apply { color = textColor; textSize = 26f; isFakeBoldText = true }
        val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 3f; color = textColor
        }

        hours.forEachIndexed { i, hr ->
            val v = hourly.getOrElse(hr) { 0.0 }
            val cx = slot * i + slot / 2
            val bh = max(3f, (v / scaleMax * chartH).toFloat())
            val rect = RectF(cx - barW / 2, topPad + chartH - bh, cx + barW / 2, topPad + chartH)
            val col = Sun.color(v)
            val isNow = hr == currentHour
            bar.color = if (isNow) col else alpha(col, 110)
            c.drawRoundRect(rect, 5f, 5f, bar)
            if (isNow) {
                c.drawRoundRect(rect, 5f, 5f, outline)
                c.drawText(v.roundToInt().toString(), cx, rect.top - 8f, valText)
            }
            if (isNow || everyHour || hr % 3 == 0) {
                c.drawText(hr.toString(), cx, h - 8f, if (isNow) valText else text)
            }
        }

        if (temps != null) {
            val pts = hours.mapIndexed { i, hr -> (slot * i + slot / 2) to temps.getOrElse(hr) { 0.0 } }
            drawLine(c, pts, 30f, strip - 4f, lineColor, textColor,
                labelAt = setOfNotNull(
                    pts.indices.maxByOrNull { pts[it].second },
                    pts.indices.minByOrNull { pts[it].second },
                ))
        }
        return bmp
    }

    /** Линия температуры: значения [lo..hi] укладываются между top и bottom (px). */
    private fun drawLine(
        c: Canvas, pts: List<Pair<Float, Double>>, top: Float, bottom: Float,
        lineColor: Int, textColor: Int, labelAt: Set<Int>,
    ) {
        if (pts.size < 2) return
        val lo = pts.minOf { it.second }
        val hi = pts.maxOf { it.second }
        val span = (hi - lo).coerceAtLeast(1.0)
        fun y(t: Double) = (bottom - (t - lo) / span * (bottom - top)).toFloat()
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 4f; color = lineColor
            strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
        }
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = lineColor }
        val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f; color = Color.WHITE }
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = textColor; textSize = 22f; textAlign = Paint.Align.CENTER; isFakeBoldText = true
        }
        val path = Path()
        pts.forEachIndexed { i, (x, t) -> if (i == 0) path.moveTo(x, y(t)) else path.lineTo(x, y(t)) }
        c.drawPath(path, line)
        pts.forEachIndexed { i, (x, t) ->
            if (i in labelAt) {
                c.drawCircle(x, y(t), 6f, halo)
                c.drawCircle(x, y(t), 6f, dot)
                c.drawText("${t.roundToInt()}°", x, y(t) - 12f, label)
            }
        }
    }

    /** Неделя: столбики максимального UV и линия максимальной температуры. */
    fun drawWeek(
        days: List<DayForecast>, dayLabels: List<String>, w: Int, h: Int,
        textColor: Int, lineColor: Int, showTemp: Boolean,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        if (days.isEmpty()) return bmp
        val c = Canvas(bmp)
        val labelH = 44f
        val strip = if (showTemp && days.all { it.tempMax != null }) h * 0.30f else 0f
        val topPad = strip + 40f
        val chartH = h - labelH - topPad
        val slot = w.toFloat() / days.size
        val barW = slot * 0.5f
        val scaleMax = max(6.0, ceil(days.maxOf { it.max }))
        val bar = Paint(Paint.ANTI_ALIAS_FLAG)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = alpha(textColor, 190); textSize = 28f; textAlign = Paint.Align.CENTER
        }
        val valText = Paint(text).apply { color = textColor; textSize = 30f; isFakeBoldText = true }
        days.forEachIndexed { i, d ->
            val cx = slot * i + slot / 2
            val bh = max(4f, (d.max / scaleMax * chartH).toFloat())
            val rect = RectF(cx - barW / 2, topPad + chartH - bh, cx + barW / 2, topPad + chartH)
            bar.color = Sun.color(d.max)
            c.drawRoundRect(rect, 10f, 10f, bar)
            c.drawText(d.max.roundToInt().toString(), cx, rect.top - 10f, valText)
            c.drawText(dayLabels.getOrElse(i) { "" }, cx, h - 10f, text)
        }
        if (showTemp && days.all { it.tempMax != null }) {
            val pts = days.mapIndexed { i, d -> (slot * i + slot / 2) to d.tempMax!! }
            drawLine(c, pts, 34f, strip - 6f, lineColor, lineColor, pts.indices.toSet())
        }
        return bmp
    }
}
