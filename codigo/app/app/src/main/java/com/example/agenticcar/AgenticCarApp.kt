package com.example.agenticcar

import com.example.agenticcar.text.AppLanguage
import android.app.Application
import android.content.Context
import android.content.res.Configuration
import com.example.agenticcar.data.LiveHistory
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class AgenticCarApp : Application() {
    /** Before anything is injected, so that no text is built in the wrong language. */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        AppLanguage.apply(base)
    }

    /** Android puts its own locale back when the phone's settings change. */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        AppLanguage.apply(this)
    }

    /** Injected only to start recording trend history with the process. */
    @Inject lateinit var liveHistory: LiveHistory
}
