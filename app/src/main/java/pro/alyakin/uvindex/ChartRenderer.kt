package pro.alyakin.uvindex

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Графики: почасовой UV линией (+ линия температуры) и UV/температура по дням. */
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
     * Почасовой UV линией: прямые отрезки между часовыми точками прогноза — та же формула,
     * что даёт значение в круге (uvAt). Вертикальная линия «сейчас» стоит в точное время,
     * точка на ней — ровно то значение, что показано в круге.
     *
     * @param now положение «сейчас» в часах (10.5 — 10:30) или null — данные не за сегодня, без отметки.
     * @param fallbackHour час для выбора окна, если now == null.
     * @param maxBars сколько часов помещается по ширине (см. window).
     * @param temps почасовая температура на сутки или null — без линии температуры.
     */
    fun draw(
        hourly: List<Double>, now: Double?, fallbackHour: Int, maxBars: Int, w: Int, h: Int,
        textColor: Int = Color.WHITE, temps: List<Double>? = null, lineColor: Int = textColor,
    ): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        if (hourly.isEmpty()) return bmp
        val c = Canvas(bmp)
        val hours = window(hourly, now?.toInt() ?: fallbackHour, maxBars)
        val first = hours.first()
        val last = hours.last()

        val labelH = 34f
        val side = 14f
        // Если есть температура — сверху отдельная полоса под её линию, чтобы подписи не налезали на график.
        // В высоком виджете полоса не растёт дальше 150 px: температура — подсказка, главное — UV.
        val strip = if (temps != null) min(h * 0.28f, 150f) else 0f
        val top = strip + 40f
        val base = h - labelH
        val nowValue = now?.takeIf { it >= first && it <= last }?.let { uvAt(hourly, it) }
        val scaleMax = max(3.0, ceil(maxOf(hours.maxOf { hourly.getOrElse(it) { 0.0 } }, nowValue ?: 0.0)))
        val step = (w - 2 * side) / (last - first).coerceAtLeast(1)
        fun x(t: Double) = (side + (t - first) * step).toFloat()
        fun y(v: Double) = (base - v / scaleMax * (base - top)).toFloat()

        // Заливка и линия раскрашены по шкале ВОЗ: граница цвета — на высоте 3, 6, 8 и 11.
        val shader = levelShader(base, ::y, scaleMax)
        val line = Path()
        hours.forEachIndexed { i, hr ->
            val px = x(hr.toDouble()); val py = y(hourly.getOrElse(hr) { 0.0 })
            if (i == 0) line.moveTo(px, py) else line.lineTo(px, py)
        }
        val area = Path(line).apply { lineTo(x(last.toDouble()), base); lineTo(x(first.toDouble()), base); close() }
        c.drawPath(area, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.shader = shader; alpha = 80 })
        c.drawLine(side, base, w - side, base, Paint().apply { color = alpha(textColor, 50); strokeWidth = 2f })
        c.drawPath(line, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = 6f; strokeJoin = Paint.Join.ROUND; strokeCap = Paint.Cap.ROUND
            this.shader = shader
        })

        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = alpha(textColor, 170); textSize = 22f; textAlign = Paint.Align.CENTER
        }
        val everyHour = hours.size <= 8
        hours.filter { everyHour || it % 3 == 0 }.forEach { hr -> c.drawText(hr.toString(), x(hr.toDouble()), h - 8f, text) }

        if (now != null && nowValue != null) {
            val nx = x(now)
            val ny = y(nowValue)
            // Подпись — то же округлённое значение, что в круге; не выходит за края картинки.
            val label = Paint(text).apply { color = textColor; textSize = 26f; isFakeBoldText = true }
            val labelY = ny - 20f
            // Пунктир не перечёркивает подпись: разрыв от верха цифры до круга.
            val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = alpha(textColor, 150); strokeWidth = 3f
                pathEffect = DashPathEffect(floatArrayOf(10f, 8f), 0f)
            }
            val gapTop = labelY + label.ascent() - 6f
            // Слишком короткий верхний отрезок выглядит как случайная чёрточка — не рисуем.
            if (gapTop - (top - 30f) > 24f) c.drawLine(nx, top - 30f, nx, gapTop, dash)
            c.drawLine(nx, ny, nx, base, dash)
            c.drawCircle(nx, ny, 11f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Sun.color(nowValue) })
            c.drawCircle(nx, ny, 11f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = 4f; color = textColor
            })
            val half = label.measureText("00.0") / 2
            c.drawText(Sun.formatUv(nowValue), nx.coerceIn(half, w - half), labelY, label)
        }

        if (temps != null) {
            val pts = hours.map { hr -> x(hr.toDouble()) to temps.getOrElse(hr) { 0.0 } }
            drawLine(c, pts, 30f, strip - 4f, lineColor, textColor,
                labelAt = setOfNotNull(
                    pts.indices.maxByOrNull { pts[it].second },
                    pts.indices.minByOrNull { pts[it].second },
                ))
        }
        return bmp
    }

    /** Вертикальный градиент с резкими границами уровней ВОЗ. */
    private fun levelShader(base: Float, y: (Double) -> Float, scaleMax: Double): LinearGradient {
        val bounds = listOf(0.0, 3.0, 6.0, 8.0, 11.0).filter { it < scaleMax }
        val colors = mutableListOf<Int>()
        val stops = mutableListOf<Float>()
        val top = y(scaleMax)
        fun pos(v: Double) = ((base - y(v)) / (base - top)).coerceIn(0f, 1f)
        bounds.forEachIndexed { i, b ->
            val col = Sun.color(b + 0.01)
            val end = bounds.getOrNull(i + 1) ?: scaleMax
            colors += col; stops += pos(b)
            colors += col; stops += pos(end)
        }
        return LinearGradient(0f, base, 0f, top, colors.toIntArray(), stops.toFloatArray(), Shader.TileMode.CLAMP)
    }

    /** Линия температуры: значения [lo..hi] укладываются между top и bottom (px). */
    private fun drawLine(
        c: Canvas, pts: List<Pair<Float, Double>>, top: Float, bottom: Float,
        lineColor: Int, textColor: Int, labelAt: Set<Int>,
    ) {
        if (pts.size < 2) return
        // Шкала не уже 6 градусов: колебание на 1° не должно выглядеть обрывом.
        val span = (pts.maxOf { it.second } - pts.minOf { it.second }).coerceAtLeast(MIN_TEMP_SPAN)
        val lo = (pts.maxOf { it.second } + pts.minOf { it.second }) / 2 - span / 2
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

    private const val MIN_TEMP_SPAN = 6.0
}
