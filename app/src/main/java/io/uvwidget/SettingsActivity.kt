package io.uvwidget

import android.Manifest
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.FrameLayout
import android.widget.Filter
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.google.android.material.tabs.TabLayout
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.textfield.TextInputLayout
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

/** Настройки на трёх вкладках: виджет, персональные, уведомления. */
class SettingsActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private var cityResults: List<City> = emptyList()

    private val countries: List<Pair<String, String>> by lazy {
        Locale.getISOCountries()
            .map { it to Locale("", it).getDisplayCountry(Locale.getDefault()) }
            .sortedBy { it.second }
    }

    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        refreshLocationUi(); refetch()
    }
    private val askBackground = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        refreshLocationUi()
    }

    /** После запроса разрешения на уведомления — выполнить отложенное действие. */
    private var afterNotify: (() -> Unit)? = null
    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) afterNotify?.invoke()
        afterNotify = null
        refreshNotifyUi()
    }

    private fun withNotifyPermission(action: () -> Unit) {
        if (Notifier.canNotify(this)) action()
        else { afterNotify = action; askNotify.launch(Manifest.permission.POST_NOTIFICATIONS) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        prefs = Prefs(this)

        val pages = listOf<View>(findViewById(R.id.page_widget), findViewById(R.id.page_personal), findViewById(R.id.page_notify))
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.root)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, 0)
            pages.forEach { it.setPadding(0, 0, 0, bars.bottom) }
            insets
        }
        findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener { finish() }

        val tabs = findViewById<TabLayout>(R.id.tabs)
        listOf(R.string.tab_widget, R.string.tab_personal, R.string.tab_notifications)
            .forEach { tabs.addTab(tabs.newTab().setText(it)) }
        val start = savedInstanceState?.getInt("tab") ?: intent.getIntExtra("tab", 0)
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) = pages.forEachIndexed { i, p ->
                p.visibility = if (i == t.position) View.VISIBLE else View.GONE
            }
            override fun onTabUnselected(t: TabLayout.Tab) {}
            override fun onTabReselected(t: TabLayout.Tab) {}
        })
        tabs.getTabAt(start)?.select()
        pages.forEachIndexed { i, p -> p.visibility = if (i == start) View.VISIBLE else View.GONE }

        setupWidgetTab()
        setupPersonalTab()
        setupNotifyTab()

        // Пояснения с инфографикой.
        val last = prefs.lastData()
        Infographics.expandable(findViewById(R.id.info_skin), R.string.info_skin_title) {
            // То же значение UV, что и в тексте над графиком.
            Infographics.skinGuide(it, prefs.lastData()?.uv ?: 8.0, prefs.skinType)
        }
        Infographics.expandable(findViewById(R.id.info_spf), R.string.info_spf_title) {
            Infographics.spfGuide(it, prefs.spf)
        }
        Infographics.expandable(findViewById(R.id.info_uv), R.string.info_uv_title) {
            Infographics.uvScale(it, last?.uv)
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("tab", findViewById<TabLayout>(R.id.tabs).selectedTabPosition)
    }

    override fun onResume() {
        super.onResume()
        refreshLocationUi(); refreshNotifyUi(); refreshPersonalUi(); updatePreview()
    }

    // ---------------------------------------------------------------- Виджет

    private fun setupWidgetTab() {
        toggle(R.id.loc_mode, if (prefs.useGps) R.id.loc_gps else R.id.loc_city) { id ->
            prefs.useGps = id == R.id.loc_gps
            refreshLocationUi(); refetch()
        }
        findViewById<View>(R.id.btn_permission).setOnClickListener {
            askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
        }
        findViewById<View>(R.id.btn_background).setOnClickListener {
            // На Android 11+ откроются системные настройки, где нужно выбрать «Разрешить всегда».
            askBackground.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
        }
        setupCountryAndCity()

        toggle(R.id.view_mode, if (prefs.showChart) R.id.view_chart else R.id.view_index) { id ->
            prefs.showChart = id == R.id.view_chart; widgetChanged()
        }
        toggle(R.id.theme, listOf(R.id.theme_system, R.id.theme_light, R.id.theme_dark)[prefs.widgetTheme]) { id ->
            prefs.widgetTheme = listOf(R.id.theme_system, R.id.theme_light, R.id.theme_dark).indexOf(id); widgetChanged()
        }
        val opacityValue = findViewById<TextView>(R.id.opacity_value)
        findViewById<Slider>(R.id.opacity).apply {
            value = (prefs.bgOpacity / 5 * 5).toFloat().coerceIn(0f, 100f)
            setLabelFormatter { "${it.roundToInt()}%" }
            opacityValue.text = "${value.roundToInt()}%"
            addOnChangeListener { _, v, _ -> opacityValue.text = "${v.roundToInt()}%"; prefs.bgOpacity = v.roundToInt(); updatePreview() }
            addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(s: Slider) {}
                override fun onStopTrackingTouch(s: Slider) = WidgetRenderer.renderCached(this@SettingsActivity)
            })
        }

        switch(R.id.sw_icons, prefs.showIcons) { prefs.showIcons = it; widgetChanged() }
        switch(R.id.sw_window, prefs.showWindow) { prefs.showWindow = it; widgetChanged() }
        switch(R.id.sw_burn, prefs.showBurn) { prefs.showBurn = it; widgetChanged() }
        switch(R.id.sw_temp, prefs.showTemp) { prefs.showTemp = it; widgetChanged(); Notifier.updateStatus(this) }
        switch(R.id.sw_chart_temp, prefs.chartTemp) { prefs.chartTemp = it; widgetChanged() }
        switch(R.id.sw_max, prefs.showMax) { prefs.showMax = it; widgetChanged() }
        switch(R.id.sw_place, prefs.showPlace) { prefs.showPlace = it; widgetChanged() }
        switch(R.id.sw_time, prefs.showTime) { prefs.showTime = it; widgetChanged() }

        val appThemes = listOf(R.id.app_theme_system, R.id.app_theme_light, R.id.app_theme_dark)
        toggle(R.id.app_theme, appThemes[prefs.appTheme.coerceIn(0, 2)]) { id ->
            prefs.appTheme = appThemes.indexOf(id)
            UvApp.applyTheme(prefs.appTheme)
        }

        toggle(R.id.units, if (prefs.fahrenheit) R.id.unit_f else R.id.unit_c) { id ->
            prefs.fahrenheit = id == R.id.unit_f; refetch()
        }

        // Язык: пустой тег — язык системы.
        val langs = Prefs.LANGUAGES.map { (tag, name) -> tag to (name ?: getString(R.string.lang_system)) }
        // Сравниваем по языку без региона; иврит в старой нотации Java — «iw».
        fun lang(tag: String) = tag.substringBefore('-').substringBefore(',').replace("iw", "he")
        val current = lang(AppCompatDelegate.getApplicationLocales().toLanguageTags())
        dropdown(R.id.language, langs.map { it.second }, langs.indexOfFirst { lang(it.first) == current }.coerceAtLeast(0)) { pos ->
            val tag = langs[pos].first
            AppCompatDelegate.setApplicationLocales(
                if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag)
            )
        }

        val labels = Prefs.INTERVALS.map {
            if (it < 60) getString(R.string.every_min_fmt, it) else getString(R.string.every_hour_fmt, it / 60)
        }
        dropdown(R.id.interval, labels, Prefs.INTERVALS.indexOf(prefs.intervalMinutes).coerceAtLeast(0)) { pos ->
            prefs.intervalMinutes = Prefs.INTERVALS[pos]
            UvWorker.schedule(this, replace = true)
        }
    }

    private fun setupCountryAndCity() {
        val country = findViewById<MaterialAutoCompleteTextView>(R.id.country)
        val names = countries.map { it.second }
        country.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, names))
        val code = prefs.countryCode ?: prefs.city?.countryCode?.ifBlank { null } ?: Locale.getDefault().country
        countries.firstOrNull { it.first == code }?.let { country.setText(it.second, false) }
        country.setOnItemClickListener { parent, _, pos, _ ->
            val name = parent.getItemAtPosition(pos) as String
            prefs.countryCode = countries.first { it.second == name }.first
            hideKeyboard(country)
        }

        val query = findViewById<MaterialAutoCompleteTextView>(R.id.city_query)
        val layout = findViewById<TextInputLayout>(R.id.city_layout)
        layout.setEndIconOnClickListener { searchCity(query) }
        query.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) { searchCity(query); true } else false
        }
        query.setOnItemClickListener { _, _, pos, _ ->
            val c = cityResults.getOrNull(pos) ?: return@setOnItemClickListener
            prefs.city = c
            query.setText("", false)
            hideKeyboard(query)
            refreshLocationUi(); refetch()
        }
    }

    private fun searchCity(query: MaterialAutoCompleteTextView) {
        val q = query.text.toString()
        if (q.isBlank()) return
        val layout = findViewById<TextInputLayout>(R.id.city_layout)
        layout.helperText = getString(R.string.searching)
        lifecycleScope.launch {
            runCatching { UvRepository.searchCities(q, prefs.countryCode) }
                .onSuccess { list ->
                    cityResults = list
                    query.setAdapter(NoFilterAdapter(list.map { it.label }))
                    layout.helperText = getString(if (list.isEmpty()) R.string.city_not_found else R.string.choose_from_list)
                    if (list.isNotEmpty()) query.showDropDown()
                }
                .onFailure { layout.helperText = getString(R.string.search_error_fmt, it.message ?: "") }
        }
    }

    private fun refreshLocationUi() {
        val gps = prefs.useGps
        val fg = Prefs.hasLocationPermission(this)
        val bg = Prefs.hasBackgroundPermission(this)
        findViewById<View>(R.id.gps_box).visibility = if (gps) View.VISIBLE else View.GONE
        findViewById<View>(R.id.city_box).visibility = if (gps) View.GONE else View.VISIBLE
        findViewById<View>(R.id.btn_permission).visibility = if (fg) View.GONE else View.VISIBLE
        findViewById<View>(R.id.btn_background).visibility = if (fg && !bg) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.city_selected).text =
            prefs.city?.let { getString(R.string.city_selected_fmt, it.label) } ?: getString(R.string.city_none)
    }

    /** Превью виджета прямо в настройках — так же, как его нарисует лаунчер. */
    private fun updatePreview() {
        val host = findViewById<FrameLayout>(R.id.preview)
        val chart = prefs.showChart
        val (w, h) = if (chart) 260 to 170 else 150 to 150
        host.layoutParams = host.layoutParams.apply { width = dp(w); height = dp(h) }
        host.removeAllViews()
        runCatching {
            host.addView(WidgetRenderer.build(this, prefs.lastData(), chart, w, h).apply(applicationContext, host))
        }
    }

    private fun widgetChanged() {
        updatePreview()
        WidgetRenderer.renderCached(this)
    }

    /** Заново загрузить данные (сменилось место или единицы) и обновить виджет. */
    private fun refetch() {
        lifecycleScope.launch {
            val t = UvRepository.target(this@SettingsActivity) ?: return@launch
            runCatching { UvRepository.fetch(this@SettingsActivity, t) }.onSuccess { d ->
                prefs.saveData(d)
                WidgetRenderer.render(this@SettingsActivity, d, stale = false)
                WearSync.push(this@SettingsActivity, d)
                Notifier.updateStatus(this@SettingsActivity, d)
                updatePreview(); refreshPersonalUi()
            }
        }
    }

    // ---------------------------------------------------------- Персональные

    private fun setupPersonalTab() {
        val list = findViewById<LinearLayout>(R.id.skin_list)
        val names = resources.getStringArray(R.array.skin_types)
        for (type in 1..6) {
            val card = MaterialCardView(this, null, com.google.android.material.R.attr.materialCardViewOutlinedStyle).apply {
                isCheckable = true
                radius = dp(14).toFloat()
                tag = type
                setOnClickListener {
                    prefs.skinType = if (prefs.skinType == type) 0 else type
                    personalChanged()
                }
            }
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPaddingRelative(dp(14), dp(12), dp(40), dp(12))
            }
            row.addView(View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(Infographics.SKIN_COLORS[type - 1])
                    setStroke(dp(1), 0x33000000)
                }
            }, LinearLayout.LayoutParams(dp(28), dp(28)))
            row.addView(TextView(this).apply {
                text = names[type]
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
                setPaddingRelative(dp(14), 0, 0, 0)
            })
            card.addView(row)
            list.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(8) })
        }

        val spfIds = listOf(R.id.spf_0, R.id.spf_15, R.id.spf_30, R.id.spf_50)
        toggle(R.id.spf, spfIds[Prefs.SPFS.indexOf(prefs.spf).coerceAtLeast(0)]) { id ->
            prefs.spf = Prefs.SPFS[spfIds.indexOf(id)]; personalChanged()
        }
    }

    private fun personalChanged() {
        refreshPersonalUi()
        widgetChanged()
        Notifier.updateStatus(this)
    }

    private fun refreshPersonalUi() {
        val list = findViewById<LinearLayout>(R.id.skin_list)
        for (i in 0 until list.childCount) {
            val card = list.getChildAt(i) as MaterialCardView
            card.isChecked = card.tag == prefs.skinType
            card.strokeColor = MaterialColors.getColor(card,
                if (card.isChecked) com.google.android.material.R.attr.colorPrimary
                else com.google.android.material.R.attr.colorOutlineVariant)
            card.strokeWidth = dp(if (card.isChecked) 2 else 1)
        }
        val uv = prefs.lastData()?.uv
        val burn = uv?.let { Sun.burnMinutes(it, prefs.skinType) }
        findViewById<TextView>(R.id.burn_info).text = when {
            prefs.skinType == 0 -> getString(R.string.burn_need_skin)
            uv == null -> ""
            burn == null -> getString(R.string.burn_low)
            else -> getString(R.string.burn_now_fmt, Sun.formatMinutes(this, burn)) +
                (if (prefs.spf > 0) " " + getString(R.string.burn_reapply_fmt, prefs.spf,
                    Sun.formatMinutes(this, Sun.reapplyMinutes(uv, prefs.skinType, prefs.spf))) else "")
        }
    }

    // ---------------------------------------------------------- Уведомления

    private fun setupNotifyTab() {
        val alert = findViewById<MaterialSwitch>(R.id.sw_alert)
        alert.isChecked = prefs.alertEnabled && Notifier.canNotify(this)
        alert.setOnCheckedChangeListener { b, on -> guarded(b, on) { prefs.alertEnabled = it; prefs.lastAlertDay = null; refreshNotifyUi() } }

        val value = findViewById<TextView>(R.id.alert_value)
        findViewById<Slider>(R.id.threshold).apply {
            this.value = prefs.alertThreshold.toFloat().coerceIn(1f, 11f)
            value.text = getString(R.string.alert_value_fmt, prefs.alertThreshold)
            addOnChangeListener { _, v, _ ->
                prefs.alertThreshold = v.roundToInt(); prefs.lastAlertDay = null
                value.text = getString(R.string.alert_value_fmt, prefs.alertThreshold)
            }
        }

        val summary = findViewById<MaterialSwitch>(R.id.sw_summary)
        summary.isChecked = prefs.summaryEnabled && Notifier.canNotify(this)
        summary.setOnCheckedChangeListener { b, on -> guarded(b, on) { prefs.summaryEnabled = it } }

        val lock = findViewById<MaterialSwitch>(R.id.sw_lock)
        lock.isChecked = prefs.lockScreen && Notifier.canNotify(this)
        lock.setOnCheckedChangeListener { b, on -> guarded(b, on) { prefs.lockScreen = it; Notifier.updateStatus(this) } }

    }

    /** Включение требует разрешения на уведомления; выключение — сразу. */
    private fun guarded(b: android.widget.CompoundButton, on: Boolean, set: (Boolean) -> Unit) {
        if (!on) { set(false); return }
        if (Notifier.canNotify(this)) { set(true); return }
        b.isChecked = false
        withNotifyPermission { set(true); b.isChecked = true }
    }

    private fun refreshNotifyUi() {
        findViewById<Slider>(R.id.threshold).isEnabled = prefs.alertEnabled
    }

    // ---------------------------------------------------------- Помощники

    private fun toggle(groupId: Int, checked: Int, onChange: (Int) -> Unit) {
        val g = findViewById<MaterialButtonToggleGroup>(groupId)
        g.check(checked)
        g.addOnButtonCheckedListener { _, id, isChecked -> if (isChecked) onChange(id) }
    }

    private fun switch(id: Int, value: Boolean, onChange: (Boolean) -> Unit) {
        val s = findViewById<MaterialSwitch>(id)
        s.isChecked = value
        s.setOnCheckedChangeListener { _, on -> onChange(on) }
    }

    private fun dropdown(id: Int, items: List<String>, selected: Int, onSelect: (Int) -> Unit) {
        val v = findViewById<MaterialAutoCompleteTextView>(id)
        v.setAdapter(NoFilterAdapter(items))
        v.setText(items[selected], false)
        v.setOnItemClickListener { _, _, pos, _ -> onSelect(pos) }
    }

    private fun hideKeyboard(v: View) {
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(v.windowToken, 0)
        v.clearFocus()
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

    /** Адаптер без фильтрации: выпадающий список всегда показывает все пункты. */
    private inner class NoFilterAdapter(private val items: List<String>) :
        ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, items) {
        override fun getFilter() = object : Filter() {
            override fun performFiltering(c: CharSequence?) = FilterResults().apply { values = items; count = items.size }
            override fun publishResults(c: CharSequence?, r: FilterResults?) = notifyDataSetChanged()
        }
    }
}
