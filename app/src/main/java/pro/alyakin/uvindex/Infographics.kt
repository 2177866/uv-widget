package pro.alyakin.uvindex

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.Html
import android.transition.TransitionManager
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.R as M
import com.google.android.material.color.MaterialColors
import kotlin.math.roundToInt

/** Пояснения с инфографикой: шкала UV, время до ожога по типам кожи, памятка по SPF. */
object Infographics {

    private fun dp(ctx: Context, v: Int) = (v * ctx.resources.displayMetrics.density).roundToInt()
    private fun attr(v: View, a: Int) = MaterialColors.getColor(v, a)
    private fun html(ctx: Context, res: Int) =
        Html.fromHtml(ctx.getString(res).replace("\n", "<br>"), Html.FROM_HTML_MODE_COMPACT)

    private fun text(ctx: Context, res: Int, style: Int = M.style.TextAppearance_Material3_BodyMedium) =
        TextView(ctx).apply { text = html(ctx, res); setTextAppearance(style) }

    /** Раскрывающийся блок «Заголовок ▾» под карточкой. */
    fun expandable(parent: LinearLayout, title: Int, fill: (LinearLayout) -> Unit) {
        val ctx = parent.context
        val body = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPaddingRelative(0, dp(ctx, 4), 0, dp(ctx, 4))
        }
        val header = TextView(ctx).apply {
            text = ctx.getString(title) + "  ▾"
            setTextAppearance(M.style.TextAppearance_Material3_LabelLarge)
            setPaddingRelative(0, dp(ctx, 12), 0, dp(ctx, 8))
            minHeight = dp(ctx, 44)
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            background = with(ctx.obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground))) {
                getDrawable(0).also { recycle() }
            }
        }
        parent.addView(header)
        parent.addView(body)
        header.post { header.setTextColor(attr(header, androidx.appcompat.R.attr.colorPrimary)) }
        var filled = false
        header.setOnClickListener {
            if (!filled) { fill(body); filled = true }
            TransitionManager.beginDelayedTransition(parent.rootView as ViewGroup)
            val open = body.visibility != View.VISIBLE
            body.visibility = if (open) View.VISIBLE else View.GONE
            header.text = ctx.getString(title) + if (open) "  ▴" else "  ▾"
        }
    }

    // ------------------------------------------------------------ Шкала UV

    fun uvScale(body: LinearLayout, current: Double?) {
        val ctx = body.context
        body.addView(text(ctx, R.string.info_uv_body))
        body.addView(UvScaleView(ctx, current), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 74)).apply { topMargin = dp(ctx, 8) })
        val rows = listOf(
            1.0 to R.string.scale_low, 4.0 to R.string.scale_moderate, 6.5 to R.string.scale_high,
            9.0 to R.string.scale_very_high, 11.0 to R.string.scale_extreme,
        )
        for ((uv, res) in rows) {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                // Без этого многострочный текст выравнивается по базовой линии и обрезается снизу.
                isBaselineAligned = false
                gravity = Gravity.CENTER_VERTICAL
                setPaddingRelative(0, dp(ctx, 6), 0, dp(ctx, 6))
            }
            row.addView(TextView(ctx).apply {
                text = Sun.adviceEmoji(uv).split(" ").last()
                gravity = Gravity.CENTER
                textSize = 16f
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Sun.color(uv)) }
            }, LinearLayout.LayoutParams(dp(ctx, 32), dp(ctx, 32)))
            row.addView(text(ctx, res).apply { setPaddingRelative(dp(ctx, 12), 0, 0, 0) },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            body.addView(row)
        }
        body.addView(text(ctx, R.string.info_uv_note, M.style.TextAppearance_Material3_BodySmall).apply {
            setPaddingRelative(0, dp(ctx, 6), 0, 0)
        })
    }

    /** Полоса шкалы ВОЗ с отметкой текущего значения. */
    private class UvScaleView(ctx: Context, private val current: Double?) : View(ctx) {
        private val bands = listOf(0.0 to 3.0, 3.0 to 6.0, 6.0 to 8.0, 8.0 to 11.0, 11.0 to 13.0)
        private val labels = listOf("0–2", "3–5", "6–7", "8–10", "11+")
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val d = resources.displayMetrics.density

        override fun onDraw(c: Canvas) {
            val w = width.toFloat()
            val top = 26 * d
            val barH = 26 * d
            val total = 13.0
            val onSurface = MaterialColors.getColor(this, M.attr.colorOnSurface)
            bands.forEachIndexed { i, (a, b) ->
                val l = (a / total * w).toFloat()
                val r = (b / total * w).toFloat()
                p.color = Sun.color(a + 0.5)
                val rect = RectF(l + if (i > 0) 1.5f * d else 0f, top, r, top + barH)
                c.drawRoundRect(rect, if (i == 0 || i == bands.lastIndex) 8 * d else 0f, 8 * d, p)
                if (i in 1 until bands.lastIndex) c.drawRect(rect, p)
                p.color = Color.BLACK; p.textSize = 12 * d; p.textAlign = Paint.Align.CENTER
                p.typeface = Typeface.DEFAULT_BOLD
                c.drawText(labels[i], (l + r) / 2, top + barH / 2 + 4.5f * d, p)
            }
            // Порог защиты — с 3.
            p.color = onSurface; p.typeface = Typeface.DEFAULT; p.textSize = 11 * d
            p.textAlign = Paint.Align.LEFT
            val x3 = (3.0 / total * w).toFloat()
            c.drawText("🧴 ≥ 3", x3 + 2 * d, top + barH + 16 * d, p)
            if (current != null) {
                val x = (current.coerceIn(0.0, 12.9) / total * w).toFloat().coerceIn(8 * d, w - 8 * d)
                val path = Path().apply {
                    moveTo(x - 7 * d, top - 10 * d); lineTo(x + 7 * d, top - 10 * d); lineTo(x, top - 1 * d); close()
                }
                p.color = onSurface; c.drawPath(path, p)
                p.textAlign = Paint.Align.CENTER; p.typeface = Typeface.DEFAULT_BOLD; p.textSize = 12 * d
                val label = "${context.getString(R.string.now_label)} ${Sun.formatUv(current)}"
                c.drawText(label, x.coerceIn(30 * d, w - 30 * d), top - 13 * d, p)
            }
        }
    }

    // ------------------------------------------------------------ Тип кожи

    val SKIN_COLORS = listOf(0xFFF6D7C3, 0xFFEBC09F, 0xFFD39E76, 0xFFB57B4F, 0xFF8D5524, 0xFF4A2C17).map { it.toInt() }

    fun skinGuide(body: LinearLayout, uvRef: Double, selected: Int) {
        val ctx = body.context
        body.addView(text(ctx, R.string.info_skin_body))
        val uv = uvRef.coerceAtLeast(3.0)
        body.addView(TextView(ctx).apply {
            text = ctx.getString(R.string.skin_bars_fmt, uv.roundToInt())
            setTextAppearance(M.style.TextAppearance_Material3_TitleSmall)
            setPaddingRelative(0, dp(ctx, 14), 0, dp(ctx, 6))
        })
        val mins = (1..6).map { Sun.burnMinutes(uv, it) ?: 0 }
        val names = listOf("I", "II", "III", "IV", "V", "VI")
        body.addView(HBars(ctx, names, mins.map { it.toFloat() }, mins.map { Sun.formatMinutes(ctx, it) },
            SKIN_COLORS, swatches = true, highlight = selected - 1),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 6 * 28)))
    }

    // ------------------------------------------------------------ SPF

    fun spfGuide(body: LinearLayout, selectedSpf: Int) {
        val ctx = body.context
        val tiles = listOf(
            Triple("🥄", R.string.tile_face, R.string.tile_face_sub),
            Triple("🧴", R.string.tile_body, R.string.tile_body_sub),
            Triple("⏱", R.string.tile_before, R.string.tile_before_sub),
            Triple("🔁", R.string.tile_reapply, R.string.tile_reapply_sub),
        )
        for (pair in tiles.chunked(2)) {
            val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
            pair.forEachIndexed { i, (emoji, title, sub) ->
                val tile = LinearLayout(ctx).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPaddingRelative(dp(ctx, 8), dp(ctx, 10), dp(ctx, 8), dp(ctx, 10))
                }
                tile.post {
                    tile.background = GradientDrawable().apply {
                        cornerRadius = dp(ctx, 14).toFloat()
                        setColor(attr(tile, M.attr.colorSurfaceContainerHighest))
                    }
                }
                tile.addView(TextView(ctx).apply { text = emoji; textSize = 26f; gravity = Gravity.CENTER })
                tile.addView(TextView(ctx).apply {
                    text = ctx.getString(title); gravity = Gravity.CENTER
                    setTextAppearance(M.style.TextAppearance_Material3_TitleSmall)
                })
                tile.addView(TextView(ctx).apply {
                    text = ctx.getString(sub); gravity = Gravity.CENTER
                    setTextAppearance(M.style.TextAppearance_Material3_BodySmall)
                })
                row.addView(tile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (i > 0) marginStart = dp(ctx, 8)
                })
            }
            body.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(ctx, 8) })
        }
        body.addView(TextView(ctx).apply {
            text = ctx.getString(R.string.spf_block_title)
            setTextAppearance(M.style.TextAppearance_Material3_TitleSmall)
            setPaddingRelative(0, dp(ctx, 8), 0, dp(ctx, 6))
        })
        // Доля задержанных UVB = 1 − 1/SPF (при правильном количестве крема).
        val spfs = listOf(15, 30, 50)
        val share = spfs.map { (1 - 1.0 / it) * 100 }
        body.addView(HBars(ctx, spfs.map { "SPF $it" }, share.map { (it - 80).toFloat() },
            share.map { "%.0f%%".format(it) }, spfs.map { 0xFF5C8DD6.toInt() }, swatches = false,
            highlight = spfs.indexOf(selectedSpf)),
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 3 * 28)))
        body.addView(text(ctx, R.string.info_spf_body).apply { setPaddingRelative(0, dp(ctx, 12), 0, 0) })
    }

    /** Горизонтальные столбики: подпись слева, значение справа, выбранный — жирным с обводкой. */
    private class HBars(
        ctx: Context, private val names: List<String>, private val values: List<Float>,
        private val labels: List<String>, private val colors: List<Int>,
        private val swatches: Boolean, private val highlight: Int,
    ) : View(ctx) {
        private val p = Paint(Paint.ANTI_ALIAS_FLAG)
        private val d = resources.displayMetrics.density

        override fun onDraw(c: Canvas) {
            val on = MaterialColors.getColor(this, M.attr.colorOnSurface)
            val track = MaterialColors.getColor(this, M.attr.colorSurfaceContainerHighest)
            val rowH = height.toFloat() / names.size
            val nameW = (if (swatches) 56 else 60) * d
            p.textSize = 13 * d; p.typeface = Typeface.DEFAULT_BOLD
            val valueW = labels.maxOf { p.measureText(it) } + 12 * d
            val barMaxW = width - nameW - valueW
            val maxV = values.maxOrNull()?.coerceAtLeast(1f) ?: 1f
            names.forEachIndexed { i, name ->
                val cy = rowH * i + rowH / 2
                val hl = i == highlight
                p.typeface = if (hl) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                p.textSize = 13 * d; p.color = on; p.textAlign = Paint.Align.LEFT
                var x = 0f
                if (swatches) {
                    p.color = colors[i]; c.drawCircle(9 * d, cy, 8 * d, p)
                    x = 24 * d; p.color = on
                }
                c.drawText(name, x, cy + 4.5f * d, p)
                val barH = rowH * 0.55f
                val rect = RectF(nameW, cy - barH / 2, nameW + barMaxW, cy + barH / 2)
                p.color = track; c.drawRoundRect(rect, barH / 2, barH / 2, p)
                rect.right = nameW + (barMaxW * values[i] / maxV).coerceAtLeast(barH)
                p.color = if (swatches) colors[i] else if (hl) colors[i] else (colors[i] and 0x00FFFFFF) or 0x99000000.toInt()
                c.drawRoundRect(rect, barH / 2, barH / 2, p)
                if (hl) {
                    p.style = Paint.Style.STROKE; p.strokeWidth = 2 * d; p.color = on
                    c.drawRoundRect(rect, barH / 2, barH / 2, p); p.style = Paint.Style.FILL
                }
                p.color = on; p.textAlign = Paint.Align.RIGHT
                c.drawText(labels[i], width.toFloat(), cy + 4.5f * d, p)
            }
        }
    }
}
