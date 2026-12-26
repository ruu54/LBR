package com.lbr.app.engine.geofence

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Re-registers geofences and activity transitions after device reboot,
 * app update, or timezone change.
 */
@AndroidEntryPoint
class BootAndPackageReceiver : BroadcastReceiver() {

    @Inject lateinit var geofenceRegistryManager: GeofenceRegistryManager
    @Inject lateinit var activityRecognitionManager: ActivityRecognitionManager

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED &&
            action != Intent.ACTION_TIMEZONE_CHANGED
        ) {
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                geofenceRegistryManager.syncGeofences()
                activityRecognitionManager.syncTransitions()
            } finally {
                pending.finish()
            }
        }
    }
}
