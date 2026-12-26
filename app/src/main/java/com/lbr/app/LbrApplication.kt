package com.lbr.app

import android.app.Application
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import com.lbr.app.engine.delivery.ReminderDeliveryEngine
import com.lbr.app.engine.diagnostics.AppDebugLogStore
import dagger.hilt.android.HiltAndroidApp
import org.osmdroid.config.Configuration as OsmConfiguration
import java.io.File
import javax.inject.Inject

@HiltAndroidApp
class LbrApplication : Application(), Configuration.Provider {

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun onCreate() {
        super.onCreate()
        AppDebugLogStore.init(this)
        AppDebugLogStore.i("App", "LbrApplication started")
        ReminderDeliveryEngine.ensureChannels(this)
        val osmConfig = OsmConfiguration.getInstance()
        osmConfig.userAgentValue = "$packageName/1.0.3"
        val basePath = File(cacheDir, "osmdroid").apply { mkdirs() }
        val tileCache = File(basePath, "tiles").apply { mkdirs() }
        osmConfig.osmdroidBasePath = basePath
        osmConfig.osmdroidTileCache = tileCache
    }
}
