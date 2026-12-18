package pro.alyakin.uvindex

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.Filter
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.viewbinding.ViewBinding
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Вкладка настроек: ViewBinding, общий SettingsViewModel и мелкие помощники.
 * Наследник заполняет экран в setup() и обновляет его в refresh() —
 * при возвращении на экран и после изменения данных.
 */
abstract class SettingsPage<B : ViewBinding>(
    private val inflate: (LayoutInflater, ViewGroup?, Boolean) -> B,
) : Fragment() {

    private var _b: B? = null
    /** Доступен между onCreateView и onDestroyView. */
    protected val b: B get() = _b!!
    protected val vm: SettingsViewModel by activityViewModels()
    protected val prefs: Prefs by lazy { Prefs(requireContext()) }

    protected abstract fun setup()
    protected open fun refresh() {}

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, state: Bundle?): View =
        inflate(inflater, container, false).also { _b = it }.root

    override fun onViewCreated(view: View, state: Bundle?) {
        // Низ списка не прячется под панелью навигации и клавиатурой.
        ViewCompat.setOnApplyWindowInsetsListener(view) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.updatePadding(bottom = bars.bottom); insets
        }
        setup()
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.dataVersion.collect { refresh() }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }

    protected fun toggle(g: MaterialButtonToggleGroup, checked: Int, onChange: (Int) -> Unit) {
        g.check(checked)
        g.addOnButtonCheckedListener { _, id, isChecked -> if (isChecked) onChange(id) }
    }

    protected fun switch(s: MaterialSwitch, value: Boolean, onChange: (Boolean) -> Unit) {
        s.isChecked = value
        s.setOnCheckedChangeListener { _, on -> onChange(on) }
    }

    protected fun dropdown(v: MaterialAutoCompleteTextView, items: List<String>, selected: Int, onSelect: (Int) -> Unit) {
        v.setAdapter(NoFilterAdapter(requireContext(), items))
        v.setText(items[selected], false)
        v.setOnItemClickListener { _, _, pos, _ -> onSelect(pos) }
    }

    protected fun hideKeyboard(v: View) {
        requireContext().getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(v.windowToken, 0)
        v.clearFocus()
    }

    protected fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()
}

/** Адаптер без фильтрации: выпадающий список всегда показывает все пункты. */
class NoFilterAdapter(context: Context, private val items: List<String>) :
    ArrayAdapter<String>(context, android.R.layout.simple_list_item_1, items) {
    override fun getFilter() = object : Filter() {
        override fun performFiltering(c: CharSequence?) = FilterResults().apply { values = items; count = items.size }
        override fun publishResults(c: CharSequence?, r: FilterResults?) = notifyDataSetChanged()
    }
}
