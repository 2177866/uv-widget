package pro.alyakin.uvindex

import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.MaterialColors
import pro.alyakin.uvindex.databinding.FragmentSettingsPersonalBinding

/** Вкладка «Персональные»: тип кожи и SPF — от них зависят время до ожога и напоминания. */
class PersonalSettingsFragment : SettingsPage<FragmentSettingsPersonalBinding>(FragmentSettingsPersonalBinding::inflate) {

    override fun setup() {
        val ctx = requireContext()
        val names = resources.getStringArray(R.array.skin_types)
        for (type in 1..6) {
            val card = MaterialCardView(ctx, null, com.google.android.material.R.attr.materialCardViewOutlinedStyle).apply {
                isCheckable = true
                radius = dp(14).toFloat()
                tag = type
                setOnClickListener {
                    prefs.skinType = if (prefs.skinType == type) 0 else type
                    changed()
                }
            }
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPaddingRelative(dp(14), dp(12), dp(40), dp(12))
            }
            row.addView(View(ctx).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL; setColor(Infographics.SKIN_COLORS[type - 1])
                    setStroke(dp(1), 0x33000000)
                }
            }, LinearLayout.LayoutParams(dp(28), dp(28)))
            row.addView(TextView(ctx).apply {
                text = names[type]
                setTextAppearance(com.google.android.material.R.style.TextAppearance_Material3_BodyLarge)
                setPaddingRelative(dp(14), 0, 0, 0)
            })
            card.addView(row)
            b.skinList.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(8) })
        }

        val spfIds = listOf(R.id.spf_0, R.id.spf_15, R.id.spf_30, R.id.spf_50)
        toggle(b.spf, spfIds[Prefs.SPFS.indexOf(prefs.spf).coerceAtLeast(0)]) { id ->
            prefs.spf = Prefs.SPFS[spfIds.indexOf(id)]; changed()
        }

        // То же значение UV, что в круге на главном экране.
        Infographics.expandable(b.infoSkin, R.string.info_skin_title) {
            Infographics.skinGuide(it, prefs.lastData()?.uvNow() ?: 8.0, prefs.skinType)
        }
        Infographics.expandable(b.infoSpf, R.string.info_spf_title) {
            Infographics.spfGuide(it, prefs.spf)
        }
    }

    private fun changed() {
        refresh()
        WidgetRenderer.renderCached(requireContext())
        Notifier.updateStatus(requireContext())
    }

    override fun refresh() {
        for (i in 0 until b.skinList.childCount) {
            val card = b.skinList.getChildAt(i) as MaterialCardView
            card.isChecked = card.tag == prefs.skinType
            card.strokeColor = MaterialColors.getColor(card,
                if (card.isChecked) androidx.appcompat.R.attr.colorPrimary
                else com.google.android.material.R.attr.colorOutlineVariant)
            card.strokeWidth = dp(if (card.isChecked) 2 else 1)
        }
        val ctx = requireContext()
        val uv = prefs.lastData()?.uvNow()
        val burn = uv?.let { Sun.burnMinutes(it, prefs.skinType) }
        b.burnInfo.text = when {
            prefs.skinType == 0 -> getString(R.string.burn_need_skin)
            uv == null -> ""
            burn == null -> getString(R.string.burn_low)
            else -> getString(R.string.burn_now_fmt, Sun.formatMinutes(ctx, burn)) +
                (if (prefs.spf > 0) " " + getString(R.string.burn_reapply_fmt, prefs.spf,
                    Sun.formatMinutes(ctx, Sun.reapplyMinutes(uv, prefs.skinType, prefs.spf))) else "")
        }
    }
}
