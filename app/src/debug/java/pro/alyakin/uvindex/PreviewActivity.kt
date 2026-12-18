package pro.alyakin.uvindex

import android.graphics.Color
import android.os.Bundle
import android.util.TypedValue
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch

/**
 * Только для debug-сборки: рисует виджет в нескольких размерах на одном экране.
 * adb shell am start -n pro.alyakin.uvindex/.PreviewActivity --ez chart true
 */
class PreviewActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val chart = intent.getBooleanExtra("chart", true)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(48), dp(16), dp(16))
            setBackgroundColor(Color.parseColor("#5C6B7A"))
        }
        setContentView(ScrollView(this).apply { addView(col) })

        lifecycleScope.launch {
            val prefs = Prefs(this@PreviewActivity)
            val real = prefs.lastData()
                ?: UvRepository.target(this@PreviewActivity)
                    ?.let { runCatching { UvRepository.fetch(this@PreviewActivity, it).today }.getOrNull() }
                ?: return@launch
            // --ef uv 10.9: тот же прогноз, растянутый так, чтобы «сейчас» было равно заданному (проверка длинных чисел).
            val target = intent.getFloatExtra("uv", -1f).toDouble()
            val data = if (target < 0 || real.uvNow() <= 0.0) real else {
                val k = target / real.uvNow()
                real.copy(uv = real.uv * k, uvMaxToday = real.uvMaxToday?.times(k), hourly = real.hourly.map { it * k })
            }
            if (intent.getBooleanExtra("store", false)) storeLayout(col, data) else sizes(col, data, chart)
        }
    }

    /** Все размеры подряд с подписями — для проверки вёрстки. Pixel: 2×2 ≈ 170×170 dp, 3×2 ≈ 260×170, 4×2 ≈ 350×170. */
    private fun sizes(col: LinearLayout, data: UvData, chart: Boolean) {
        val sizes = if (chart) listOf(170 to 170, 260 to 170, 350 to 170)
                    else listOf(110 to 110, 170 to 170, 260 to 170)
        for ((w, h) in sizes) {
            col.addView(TextView(this).apply {
                text = "${w}×${h} dp"
                setTextColor(Color.WHITE)
                setPadding(0, dp(12), 0, dp(4))
            })
            col.addView(widget(data, chart, w, h), LinearLayout.LayoutParams(dp(w), dp(h)))
        }
    }

    /**
     * Для скриншотов магазина: без подписей, в две колонки.
     * Слева 2×2 с графиком и 2×2 с числом, справа высокий 2×4; ниже 3×2 и 4×2.
     */
    private fun storeLayout(col: LinearLayout, data: UvData) {
        val gap = dp(12)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        left.addView(widget(data, true, 170, 170), LinearLayout.LayoutParams(dp(170), dp(170)))
        left.addView(widget(data, false, 170, 170), LinearLayout.LayoutParams(dp(170), dp(170)).apply { topMargin = gap })
        row.addView(left)
        row.addView(widget(data, true, 170, 352), LinearLayout.LayoutParams(dp(170), dp(352)).apply { marginStart = gap })
        col.addView(row)
        for (w in listOf(260, 352)) {
            col.addView(widget(data, true, w, 170), LinearLayout.LayoutParams(dp(w), dp(170)).apply { topMargin = gap })
        }
    }

    private fun widget(data: UvData, chart: Boolean, w: Int, h: Int) = FrameLayout(this).also { host ->
        host.addView(WidgetRenderer.build(this, data, chart, w, h).apply(applicationContext, host))
    }

    private fun dp(v: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
}
