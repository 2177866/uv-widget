package io.uvwidget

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
 * adb shell am start -n io.uvwidget/.PreviewActivity --ez chart true
 */
class PreviewActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val chart = intent.getBooleanExtra("chart", true)
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(32), dp(16), dp(16))
            setBackgroundColor(Color.parseColor("#5C6B7A"))
        }
        setContentView(ScrollView(this).apply { addView(col) })

        lifecycleScope.launch {
            val prefs = Prefs(this@PreviewActivity)
            val data = prefs.lastData()
                ?: UvRepository.target(this@PreviewActivity)
                    ?.let { runCatching { UvRepository.fetch(this@PreviewActivity, it) }.getOrNull() }
                    ?.also { prefs.saveData(it) }
                ?: return@launch
            // Pixel: 2×2 ≈ 170×170 dp, 3×2 ≈ 260×170, 4×2 ≈ 350×170
            val sizes = if (chart) listOf(170 to 170, 260 to 170, 350 to 170)
                        else listOf(110 to 110, 170 to 170, 260 to 170)
            for ((w, h) in sizes) {
                col.addView(TextView(this@PreviewActivity).apply {
                    text = "${w}×${h} dp"
                    setTextColor(Color.WHITE)
                    setPadding(0, dp(12), 0, dp(4))
                })
                val host = FrameLayout(this@PreviewActivity)
                host.addView(WidgetRenderer.build(this@PreviewActivity, data, chart, w, h).apply(applicationContext, host))
                col.addView(host, LinearLayout.LayoutParams(dp(w), dp(h)))
            }
        }
    }

    private fun dp(v: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()
}
