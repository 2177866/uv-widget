package pro.alyakin.uvindex

import android.Manifest
import android.widget.CompoundButton
import androidx.activity.result.contract.ActivityResultContracts
import pro.alyakin.uvindex.databinding.FragmentSettingsNotifyBinding
import kotlin.math.roundToInt

/** Вкладка «Уведомления»: порог UV, утренняя сводка, строка на экране блокировки. */
class NotifySettingsFragment : SettingsPage<FragmentSettingsNotifyBinding>(FragmentSettingsNotifyBinding::inflate) {

    /** После запроса разрешения на уведомления — выполнить отложенное действие. */
    private var afterNotify: (() -> Unit)? = null
    private val askNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) afterNotify?.invoke()
        afterNotify = null
        refresh()
    }

    override fun setup() {
        val ctx = requireContext()
        val can = Notifier.canNotify(ctx)
        b.swAlert.isChecked = prefs.alertEnabled && can
        b.swAlert.setOnCheckedChangeListener { s, on ->
            guarded(s, on) { prefs.alertEnabled = it; prefs.lastAlertDay = null; refresh() }
        }

        b.threshold.apply {
            value = prefs.alertThreshold.toFloat().coerceIn(1f, 11f)
            b.alertValue.text = getString(R.string.alert_value_fmt, prefs.alertThreshold)
            addOnChangeListener { _, v, _ ->
                prefs.alertThreshold = v.roundToInt(); prefs.lastAlertDay = null
                b.alertValue.text = getString(R.string.alert_value_fmt, prefs.alertThreshold)
            }
        }

        b.swSummary.isChecked = prefs.summaryEnabled && can
        b.swSummary.setOnCheckedChangeListener { s, on -> guarded(s, on) { prefs.summaryEnabled = it } }

        b.swLock.isChecked = prefs.lockScreen && can
        b.swLock.setOnCheckedChangeListener { s, on ->
            guarded(s, on) { prefs.lockScreen = it; Notifier.updateStatus(ctx) }
        }

        Infographics.expandable(b.infoUv, R.string.info_uv_title) {
            Infographics.uvScale(it, prefs.lastData()?.uvNow())
        }
    }

    override fun refresh() {
        b.threshold.isEnabled = prefs.alertEnabled
    }

    /** Включение требует разрешения на уведомления; выключение — сразу. */
    private fun guarded(s: CompoundButton, on: Boolean, set: (Boolean) -> Unit) {
        if (!on) { set(false); return }
        if (Notifier.canNotify(requireContext())) { set(true); return }
        s.isChecked = false
        afterNotify = { set(true); s.isChecked = true }
        askNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
