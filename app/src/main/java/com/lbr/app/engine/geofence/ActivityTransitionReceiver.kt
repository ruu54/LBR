package com.lbr.app.engine.geofence

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class ActivityTransitionReceiver : BroadcastReceiver() {

    @Inject lateinit var anchorStateStore: AnchorStateStore
    @Inject lateinit var geofenceRegistryManager: GeofenceRegistryManager

    override fun onReceive(context: Context, intent: Intent) {
        if (!ActivityTransitionResult.hasResult(intent)) return
        val result = ActivityTransitionResult.extractResult(intent) ?: return
        var changed = false
        for (event in result.transitionEvents) {
            if (event.transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER) {
                val moving = event.activityType != DetectedActivity.STILL
                if (anchorStateStore.isMoving != moving) {
                    anchorStateStore.isMoving = moving
                    changed = true
                }
            }
        }
        if (changed) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    geofenceRegistryManager.evaluateAndGate()
                } finally {
                    pending.finish()
                }
            }
        }
    }
}
