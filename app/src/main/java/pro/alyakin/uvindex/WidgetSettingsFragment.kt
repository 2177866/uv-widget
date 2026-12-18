package pro.alyakin.uvindex

import android.Manifest
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.slider.Slider
import pro.alyakin.uvindex.databinding.FragmentSettingsWidgetBinding
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

/** Вкладка «Виджет»: место, вид, оформление, язык и частота обновления. Сверху — живое превью. */
class WidgetSettingsFragment : SettingsPage<FragmentSettingsWidgetBinding>(FragmentSettingsWidgetBinding::inflate) {

    private val countries: List<Pair<String, String>> by lazy {
        Locale.getISOCountries()
            .map { it to Locale.Builder().setRegion(it).build().getDisplayCountry(Locale.getDefault()) }
            .sortedBy { it.second }
    }

    private val askLocation = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        refreshLocationUi(); vm.refetch()
    }
    private val askBackground = registerForActivityResult(ActivityResultContracts.RequestPermission()) {
        refreshLocationUi()
    }

    override fun setup() {
        val ctx = requireContext()
        toggle(b.locMode, if (prefs.useGps) R.id.loc_gps else R.id.loc_city) { id ->
            prefs.useGps = id == R.id.loc_gps
            refreshLocationUi(); vm.refetch()
        }
        b.btnPermission.setOnClickListener { askLocation.launch(Manifest.permission.ACCESS_COARSE_LOCATION) }
        // На Android 11+ откроются системные настройки, где нужно выбрать «Разрешить всегда».
        b.btnBackground.setOnClickListener { askBackground.launch(Manifest.permission.ACCESS_BACKGROUND_LOCATION) }
        setupCountryAndCity()

        toggle(b.viewMode, if (prefs.showChart) R.id.view_chart else R.id.view_index) { id ->
            prefs.showChart = id == R.id.view_chart; widgetChanged()
        }
        val themes = listOf(R.id.theme_system, R.id.theme_light, R.id.theme_dark)
        toggle(b.theme, themes[prefs.widgetTheme.coerceIn(0, 2)]) { id ->
            prefs.widgetTheme = themes.indexOf(id); widgetChanged()
        }
        b.opacity.apply {
            value = (prefs.bgOpacity / 5 * 5).toFloat().coerceIn(0f, 100f)
            setLabelFormatter { "${it.roundToInt()}%" }
            b.opacityValue.text = "${value.roundToInt()}%"
            addOnChangeListener { _, v, _ ->
                b.opacityValue.text = "${v.roundToInt()}%"; prefs.bgOpacity = v.roundToInt(); updatePreview()
            }
            addOnSliderTouchListener(object : Slider.OnSliderTouchListener {
                override fun onStartTrackingTouch(s: Slider) {}
                override fun onStopTrackingTouch(s: Slider) = WidgetRenderer.renderCached(ctx)
            })
        }

        switch(b.swIcons, prefs.showIcons) { prefs.showIcons = it; widgetChanged() }
        switch(b.swWindow, prefs.showWindow) { prefs.showWindow = it; widgetChanged() }
        switch(b.swBurn, prefs.showBurn) { prefs.showBurn = it; widgetChanged() }
        switch(b.swTemp, prefs.showTemp) { prefs.showTemp = it; widgetChanged(); Notifier.updateStatus(ctx) }
        switch(b.swChartTemp, prefs.chartTemp) { prefs.chartTemp = it; widgetChanged() }
        // Оба ряда значений уже есть в сохранённом ответе — сеть не нужна.
        switch(b.swClearSky, prefs.clearSky) { prefs.clearSky = it; vm.reparse() }
        switch(b.swMax, prefs.showMax) { prefs.showMax = it; widgetChanged() }
        switch(b.swPlace, prefs.showPlace) { prefs.showPlace = it; widgetChanged() }
        switch(b.swTime, prefs.showTime) { prefs.showTime = it; widgetChanged() }

        val appThemes = listOf(R.id.app_theme_system, R.id.app_theme_light, R.id.app_theme_dark)
        toggle(b.appTheme, appThemes[prefs.appTheme.coerceIn(0, 2)]) { id ->
            prefs.appTheme = appThemes.indexOf(id)
            UvApp.applyTheme(prefs.appTheme)
        }
        toggle(b.units, if (prefs.fahrenheit) R.id.unit_f else R.id.unit_c) { id ->
            prefs.fahrenheit = id == R.id.unit_f; vm.refetch()
        }

        // Язык: пустой тег — язык системы.
        val langs = Prefs.LANGUAGES.map { (tag, name) -> tag to (name ?: getString(R.string.lang_system)) }
        // Сравниваем по языку без региона; иврит в старой нотации Java — «iw».
        fun lang(tag: String) = tag.substringBefore('-').substringBefore(',').replace("iw", "he")
        val current = lang(AppCompatDelegate.getApplicationLocales().toLanguageTags())
        dropdown(b.language, langs.map { it.second }, langs.indexOfFirst { lang(it.first) == current }.coerceAtLeast(0)) { pos ->
            val tag = langs[pos].first
            AppCompatDelegate.setApplicationLocales(
                if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag)
            )
        }

        val labels = Prefs.INTERVALS.map {
            if (it < 60) getString(R.string.every_min_fmt, it) else getString(R.string.every_hour_fmt, it / 60)
        }
        dropdown(b.interval, labels, Prefs.INTERVALS.indexOf(prefs.intervalMinutes).coerceAtLeast(0)) { pos ->
            prefs.intervalMinutes = Prefs.INTERVALS[pos]
            UvWorker.schedule(ctx, replace = true)
        }
    }

    override fun onResume() {
        super.onResume()
        // Разрешения могли поменять в системных настройках.
        refreshLocationUi()
    }

    override fun refresh() = updatePreview()

    private fun setupCountryAndCity() {
        val names = countries.map { it.second }
        b.country.setAdapter(ArrayAdapter(requireContext(), android.R.layout.simple_list_item_1, names))
        val code = prefs.countryCode ?: prefs.city?.countryCode?.ifBlank { null } ?: Locale.getDefault().country
        countries.firstOrNull { it.first == code }?.let { b.country.setText(it.second, false) }
        b.country.setOnItemClickListener { parent, _, pos, _ ->
            val name = parent.getItemAtPosition(pos) as String
            prefs.countryCode = countries.first { it.second == name }.first
            hideKeyboard(b.country)
        }

        val search = { vm.searchCity(b.cityQuery.text.toString(), prefs.countryCode) }
        b.cityLayout.setEndIconOnClickListener { search() }
        b.cityQuery.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_SEARCH) { search(); true } else false
        }
        b.cityQuery.setOnItemClickListener { _, _, pos, _ ->
            val c = vm.search.value.results.getOrNull(pos) ?: return@setOnItemClickListener
            prefs.city = c
            b.cityQuery.setText("", false)
            hideKeyboard(b.cityQuery)
            vm.clearSearch()
            refreshLocationUi(); vm.refetch()
        }

        // Результаты поиска живут в ViewModel; выпадающий список открываем только для нового ответа.
        var shownSeq = vm.search.value.seq
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.search.collect { s ->
                    b.cityLayout.helperText = s.helper?.let(::getString)
                    b.cityQuery.setAdapter(NoFilterAdapter(requireContext(), s.results.map { it.label }))
                    if (s.seq != shownSeq) {
                        shownSeq = s.seq
                        if (s.results.isNotEmpty()) b.cityQuery.showDropDown()
                    }
                }
            }
        }
    }

    private fun refreshLocationUi() {
        val ctx = requireContext()
        val gps = prefs.useGps
        val fg = Prefs.hasLocationPermission(ctx)
        val bg = Prefs.hasBackgroundPermission(ctx)
        b.gpsBox.visibility = if (gps) View.VISIBLE else View.GONE
        b.cityBox.visibility = if (gps) View.GONE else View.VISIBLE
        b.btnPermission.visibility = if (fg) View.GONE else View.VISIBLE
        b.btnBackground.visibility = if (fg && !bg) View.VISIBLE else View.GONE
        b.citySelected.text = prefs.city?.let { getString(R.string.city_selected_fmt, it.label) } ?: getString(R.string.city_none)
    }

    /** Превью виджета прямо в настройках — так же, как его нарисует лаунчер. */
    private fun updatePreview() {
        val host = b.preview
        val chart = prefs.showChart
        val (w, h) = if (chart) 260 to 170 else 150 to 150
        host.layoutParams = host.layoutParams.apply { width = dp(w); height = dp(h) }
        host.removeAllViews()
        runCatching {
            val ctx = requireContext()
            host.addView(WidgetRenderer.build(ctx, prefs.lastData(), chart, w, h).apply(ctx.applicationContext, host))
        }
    }

    private fun widgetChanged() {
        updatePreview()
        WidgetRenderer.renderCached(requireContext())
    }
}
