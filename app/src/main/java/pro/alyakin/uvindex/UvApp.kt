package pro.alyakin.uvindex

import android.app.Application
import android.content.pm.ApplicationInfo
import android.os.StrictMode
import android.os.strictmode.Violation
import android.util.Log
import androidx.appcompat.app.AppCompatDelegate

class UvApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // В отладочной сборке ловим диск и сеть в главном потоке и незакрытые ресурсы. Утечки Activity ищет
        // LeakCanary: detectActivityLeaks на каждый onDestroy делает сборку мусора в главном потоке,
        // и под Monkey на медленном эмуляторе CI это приводило к ANR.
        // Каждое нарушение пишется в лог с тегом UvStrictMode и пометкой APP, если в стеке есть код приложения,
        // или LIB, если только библиотеки и система. По этим строкам считает scripts/device-tests.sh.
        if ((applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            StrictMode.setThreadPolicy(StrictMode.ThreadPolicy.Builder().detectDiskReads().detectDiskWrites()
                .detectNetwork().penaltyListener(mainExecutor, ::report).build())
            StrictMode.setVmPolicy(StrictMode.VmPolicy.Builder().detectLeakedClosableObjects()
                .detectLeakedRegistrationObjects().penaltyListener(mainExecutor, ::report).build())
        }
        applyTheme(Prefs(this).appTheme)
        Notifier.createChannels(this)
    }

    private fun report(v: Violation) {
        val own = v.stackTrace.any { it.className.startsWith("pro.alyakin.uvindex") && !it.className.startsWith("pro.alyakin.uvindex.UvApp") }
        Log.w("UvStrictMode", "${if (own) "APP" else "LIB"} ${v.javaClass.simpleName}", v)
    }

    companion object {
        fun applyTheme(theme: Int) = AppCompatDelegate.setDefaultNightMode(
            when (theme) {
                1 -> AppCompatDelegate.MODE_NIGHT_NO
                2 -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        )
    }
}
