package pro.alyakin.uvindex

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import pro.alyakin.uvindex.databinding.ActivityMainBinding
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.color.MaterialColors
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** Главный экран: текущий UV, советы, график на сегодня и прогноз на неделю. */
class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var b: ActivityMainBinding
    private val vm: MainViewModel by viewModels()

    /** Напоминание шлёт уведомление — сначала спрашиваем разрешение. */
    private var afterNotify: (() -> Unit)? = null
    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) afterNotify?.invoke()
        afterNotify = null
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        b = ActivityMainBinding.inflate(layoutInflater)
        setContentView(b.root)
        prefs = Prefs(this)

        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, 0)
            b.scroll.setPadding(0, 0, 0, bars.bottom + dp(8)); insets
        }
        b.toolbar.apply {
            inflateMenu(R.menu.main)
            setOnMenuItemClickListener {
                when (it.itemId) {
                    R.id.action_refresh -> vm.refresh(force = true)
                    R.id.action_settings -> startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
                }
                true
            }
        }
        // Язык мог поменяться — обновим каналы уведомлений и виджет.
        Notifier.createChannels(this)
        WidgetRenderer.renderCached(this)
        UvWorker.schedule(this)
        b.btnApplied.setOnClickListener {
            if (Notifier.canNotify(this)) pickAppliedTime(System.currentTimeMillis())
            else {
                afterNotify = { pickAppliedTime(System.currentTimeMillis()) }
                askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        b.btnChangeTime.setOnClickListener {
            pickAppliedTime(prefs.spfAppliedAt.takeIf { it > 0 } ?: System.currentTimeMillis())
        }
        b.btnCancel.setOnClickListener { SpfReminder.stop(this); refreshSpf() }
        Infographics.expandable(b.infoUvHome, R.string.info_uv_title) {
            Infographics.uvScale(it, vm.state.value.forecast?.today?.uvNow())
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.state.collect(::render)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refreshSpf()
        // Вернулись из настроек или из другого приложения: свежие данные не перезагружаются.
        vm.refresh(force = false)
    }

    private var shown: Forecast? = null

    private fun render(st: MainViewModel.State) {
        val f = st.forecast
        // Перерисовываем, только если прогноз сменился: графики — битмапы, их не стоит рисовать зря.
        if (f != null && f !== shown) {
            shown = f
            showNow(f.today)
            showWeek(f)
        }
        val msg = when {
            st.error != null -> getString(st.error)
            f == null && st.loading -> getString(R.string.updating)
            else -> null
        }
        b.status.text = msg ?: ""
        b.status.visibility = if (msg == null) View.GONE else View.VISIBLE
    }

    private fun showNow(d: UvData) {
        val uv = d.uvNow()
        val (label, color) = Sun.level(this, uv)
        b.heroValue.text = uv.roundToInt().toString()
        b.heroCircle.setColorFilter(color)
        b.heroLevel.text = label
        b.heroPlace.text = d.place ?: ""
        b.heroTemp.text = Sun.temp(d.temp)?.takeIf { prefs.showTemp } ?: ""
        val time = android.text.format.DateFormat.getTimeFormat(this).format(Date(d.updatedAt))
        b.heroMeta.text =
            listOfNotNull(
                getString(R.string.uv_now_fmt, "%.1f".format(uv), getString(R.string.updated_fmt, time)),
                getString(R.string.clear_sky_mark).takeIf { prefs.clearSky },
            ).joinToString(" · ")

        val chips = b.advice
        chips.removeAllViews()
        Sun.advice(uv).forEach { a ->
            chips.addView(Chip(this).apply {
                text = "${a.emoji}  ${getString(a.label)}"
                isClickable = false; isCheckable = false
            })
        }

        val stats = b.stats
        stats.removeAllViews()
        val window = Sun.protectionWindow(d.hourly)
        addStat(stats, getString(R.string.protect_label),
            window?.let { "${it.first}–${it.second}" } ?: "—")
        addStat(stats, getString(R.string.max_today_label), d.uvMaxToday?.roundToInt()?.toString() ?: "—")
        addStat(stats, getString(R.string.burn_label),
            Sun.burnMinutes(uv, prefs.skinType)?.let { "~" + Sun.formatMinutes(this, it) } ?: "—")

        val on = MaterialColors.getColor(stats, com.google.android.material.R.attr.colorOnSurface)
        val line = MaterialColors.getColor(stats, com.google.android.material.R.attr.colorTertiary)
        val w = screenWidthDp() - 64
        b.chartToday.setImageBitmap(
            ChartRenderer.draw(d.hourly, d.nowPosition(), d.currentHour, 24, w * 3, 170 * 3, on,
                temps = d.hourlyTemp.takeIf { prefs.chartTemp && it.size >= 24 }, lineColor = line)
        )
    }

    private fun addStat(parent: LinearLayout, label: String, value: String) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPaddingRelative(dp(12), dp(10), dp(12), dp(10))
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(MaterialColors.getColor(parent,
                    com.google.android.material.R.attr.colorSurfaceContainerHighest))
            }
        }
        box.addView(TextView(this).apply {
            text = value
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_TitleMedium)
            maxLines = 1
        })
        box.addView(TextView(this).apply {
            text = label
            setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodySmall)
            setTextColor(MaterialColors.getColor(parent, com.google.android.material.R.attr.colorOnSurfaceVariant))
        })
        val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        if (parent.childCount > 0) lp.marginStart = dp(8)
        parent.addView(box, lp)
    }

    private fun showWeek(f: Forecast) {
        // «Сегодня» — по времени выбранного места, а не телефона. Прошедшие дни (кеш вчерашний) не показываем.
        val today = f.today.localNow().toLocalDate()
        val week = f.days.filter { !it.date.isBefore(today) }
        val days = b.days
        val on = MaterialColors.getColor(days, com.google.android.material.R.attr.colorOnSurface)
        val sub = MaterialColors.getColor(days, com.google.android.material.R.attr.colorOnSurfaceVariant)
        val line = MaterialColors.getColor(days, com.google.android.material.R.attr.colorTertiary)
        val locale = Locale.getDefault()
        val showTemp = prefs.chartTemp

        b.weekLegend.text = SpannableStringBuilder().apply {
            append("■ ", ForegroundColorSpan(0xFFFB8C00.toInt()), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append(getString(R.string.legend_uv))
            if (showTemp) {
                append("     ")
                append("● ", ForegroundColorSpan(line), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                append(getString(R.string.legend_temp))
            }
        }
        val labels = week.map { it.date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale) }
        b.chartWeek.setImageBitmap(
            ChartRenderer.drawWeek(week, labels, (screenWidthDp() - 64) * 3, 190 * 3, on, line, showTemp)
        )

        days.removeAllViews()
        val fmt = DateTimeFormatter.ofPattern("EEEE, d MMMM", locale)
        for (d in week) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPaddingRelative(0, dp(8), 0, dp(8))
            }
            row.addView(TextView(this).apply {
                text = d.max.roundToInt().toString()
                gravity = Gravity.CENTER
                setTextColor(Color.BLACK)
                textSize = 16f
                setTypeface(typeface, android.graphics.Typeface.BOLD)
                background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Sun.color(d.max)) }
            }, LinearLayout.LayoutParams(dp(40), dp(40)))
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPaddingRelative(dp(14), 0, dp(8), 0) }
            col.addView(TextView(this).apply {
                text = when (d.date) {
                    today -> getString(R.string.today)
                    today.plusDays(1) -> getString(R.string.tomorrow)
                    else -> d.date.format(fmt).replaceFirstChar { it.titlecase(locale) }
                }
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
                setTextColor(on)
            })
            col.addView(TextView(this).apply {
                text = "${Sun.level(this@MainActivity, d.max).first} · ${Sun.windowText(this@MainActivity, d.hourly)}"
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyMedium)
                setTextColor(sub)
            })
            row.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (d.tempMax != null) {
                row.addView(TextView(this).apply {
                    text = listOfNotNull(Sun.temp(d.tempMax), Sun.temp(d.tempMin)).joinToString(" / ")
                    setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
                    setTextColor(on)
                })
            }
            days.addView(row)
        }
    }

    /** Системный выбор времени (циферблат); по умолчанию — сейчас, округлено до 5 минут. */
    private fun pickAppliedTime(initial: Long) {
        val cal = Calendar.getInstance().apply { timeInMillis = initial }
        val picker = MaterialTimePicker.Builder()
            .setTimeFormat(if (android.text.format.DateFormat.is24HourFormat(this)) TimeFormat.CLOCK_24H else TimeFormat.CLOCK_12H)
            .setHour(cal.get(Calendar.HOUR_OF_DAY))
            .setMinute(cal.get(Calendar.MINUTE) / 5 * 5)
            .setTitleText(R.string.pick_time_title)
            .setInputMode(MaterialTimePicker.INPUT_MODE_CLOCK)
            .build()
        picker.addOnPositiveButtonClickListener {
            val now = System.currentTimeMillis()
            val at = Calendar.getInstance().apply {
                set(Calendar.HOUR_OF_DAY, picker.hour); set(Calendar.MINUTE, picker.minute)
                set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            }.timeInMillis
            // Время в будущем — значит, это было вчера вечером.
            SpfReminder.start(this, if (at > now + 60_000) at - 86_400_000L else at)
            refreshSpf()
        }
        picker.show(supportFragmentManager, "applied_time")
    }

    private fun refreshSpf() {
        val fmt = android.text.format.DateFormat.getTimeFormat(this)
        val active = prefs.spfReminderAt > System.currentTimeMillis()
        b.spfStatus.text = if (active) {
            listOfNotNull(
                prefs.spfAppliedAt.takeIf { it > 0 }?.let { getString(R.string.applied_at_fmt, fmt.format(Date(it))) },
                getString(R.string.reminder_at_fmt, fmt.format(Date(prefs.spfReminderAt))),
            ).joinToString("\n")
        } else getString(R.string.reminder_none)
        b.btnApplied.visibility = if (active) View.GONE else View.VISIBLE
        b.spfActions.visibility = if (active) View.VISIBLE else View.GONE
    }

    private fun screenWidthDp() = resources.configuration.screenWidthDp
    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()
}
