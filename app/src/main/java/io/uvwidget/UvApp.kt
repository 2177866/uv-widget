package io.uvwidget

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate

class UvApp : Application() {
    override fun onCreate() {
        super.onCreate()
        applyTheme(Prefs(this).appTheme)
        Notifier.createChannels(this)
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
