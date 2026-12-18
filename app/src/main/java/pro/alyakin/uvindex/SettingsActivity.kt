package pro.alyakin.uvindex

import android.os.Bundle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.commit
import com.google.android.material.tabs.TabLayout
import pro.alyakin.uvindex.databinding.ActivitySettingsBinding

/**
 * Настройки на трёх вкладках. Каждая вкладка — свой фрагмент; все три создаются сразу и
 * переключаются показом/скрытием, поэтому прокрутка и введённый текст сохраняются.
 */
class SettingsActivity : AppCompatActivity() {

    private lateinit var b: ActivitySettingsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        b = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(b.root)

        ViewCompat.setOnApplyWindowInsetsListener(b.root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, 0)
            insets
        }
        b.toolbar.setNavigationOnClickListener { finish() }

        if (savedInstanceState == null) {
            supportFragmentManager.commit {
                PAGES.forEach { (tag, make) -> add(R.id.pages, make(), tag) }
            }
        }
        listOf(R.string.tab_widget, R.string.tab_personal, R.string.tab_notifications)
            .forEach { b.tabs.addTab(b.tabs.newTab().setText(it)) }
        val start = (savedInstanceState?.getInt("tab") ?: intent.getIntExtra("tab", 0)).coerceIn(0, PAGES.lastIndex)
        b.tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) = show(t.position)
            override fun onTabUnselected(t: TabLayout.Tab) {}
            override fun onTabReselected(t: TabLayout.Tab) {}
        })
        b.tabs.getTabAt(start)?.select()
        show(start)
    }

    private fun page(tag: String): Fragment? = supportFragmentManager.findFragmentByTag(tag)

    private fun show(index: Int) {
        // Транзакция в onCreate ещё не выполнена — выполняем, чтобы фрагменты нашлись по тегам.
        supportFragmentManager.executePendingTransactions()
        supportFragmentManager.commit {
            PAGES.forEachIndexed { i, (tag, _) ->
                val f = page(tag) ?: return@forEachIndexed
                if (i == index) show(f) else hide(f)
            }
        }
    }

    override fun onSaveInstanceState(out: Bundle) {
        super.onSaveInstanceState(out)
        out.putInt("tab", b.tabs.selectedTabPosition)
    }

    companion object {
        private val PAGES: List<Pair<String, () -> Fragment>> = listOf(
            "widget" to ::WidgetSettingsFragment,
            "personal" to ::PersonalSettingsFragment,
            "notify" to ::NotifySettingsFragment,
        )
    }
}
