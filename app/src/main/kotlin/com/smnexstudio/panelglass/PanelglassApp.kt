package com.smnexstudio.panelglass

import android.app.Activity
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Bundle
import com.smnexstudio.panelglass.core.ui.AppLocale
import com.smnexstudio.panelglass.core.engine.mt.LanguagePackStore
import com.smnexstudio.panelglass.core.data.prefs.SettingsRepository
import com.smnexstudio.panelglass.core.data.download.DownloadNetwork
import com.smnexstudio.panelglass.core.data.download.SystemDownloads
import com.smnexstudio.panelglass.core.render.StudioFonts
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class PanelglassApp : Application() {
    @Inject lateinit var packs: LanguagePackStore
    @Inject lateinit var settingsRepo: SettingsRepository
    @Inject lateinit var systemDownloads: SystemDownloads

    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppLocale.wrap(base))

    override fun onCreate() {
        super.onCreate()
        AppLocale.init(this)
        StudioFonts.init(this)
        followDownloadNetwork()
        startupDownloads()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityStarted(activity: Activity) = Unit
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    private val startupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun startupDownloads() {
        startupScope.launch {
            packs.retryPending()
        }
    }

    private fun followDownloadNetwork() {
        startupScope.launch {
            var first = true
            settingsRepo.settings.map { it.downloadWifiOnly }.distinctUntilChanged().collect { wifiOnly ->
                DownloadNetwork.wifiOnly = wifiOnly
                if (first) { first = false; return@collect }
                systemDownloads.dropWaiting(MLKIT_PACKS_URL)
                packs.retryPending()
            }
        }
    }

    private val MLKIT_PACKS_URL = "/edgedl/translate/"

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
    }
}
