package com.lbr.app.engine.geofence

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import com.lbr.app.data.local.db.MemoryAndSyncDao
import com.lbr.app.data.local.db.RoutineEventEntity
import com.lbr.app.data.local.prefs.SettingsStore
import com.lbr.app.domain.model.DeliveryChannel
import com.lbr.app.domain.model.DeliveryOutcome
import com.lbr.app.engine.care.CareNudgeEngine
import com.lbr.app.engine.delivery.DeliveryLogStore
import com.lbr.app.engine.orchestrator.ReminderTriggerOrchestrator
import com.lbr.app.engine.orchestrator.RingTriggerEvent
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.time.LocalDateTime
import java.util.UUID
import javax.inject.Inject

@AndroidEntryPoint
class ProductionGeofenceReceiver : BroadcastReceiver() {

    @Inject lateinit var orchestrator: ReminderTriggerOrchestrator
    @Inject lateinit var anchorStateStore: AnchorStateStore
    @Inject lateinit var geofenceRegistryManager: GeofenceRegistryManager
    @Inject lateinit var careNudgeEngine: CareNudgeEngine
    @Inject lateinit var memoryDao: MemoryAndSyncDao
    @Inject lateinit var settingsStore: SettingsStore

    override fun onReceive(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError()) {
            DeliveryLogStore.record(
                label = "Geofence Error",
                channel = DeliveryChannel.NOTIFICATION,
                outcome = DeliveryOutcome.FAILED,
                detail = "Code ${event.errorCode}"
            )
            return
        }
        val transition = event.geofenceTransition
        val triggering = event.triggeringGeofences.orEmpty()
        if (triggering.isEmpty()) return

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val settings = settingsStore.settings.first()
                for (fence in triggering) {
                    val id = fence.requestId
                    when {
                        id.startsWith(GeofenceRegistryManager.PREFIX_ANCHOR_HOME) -> {
                            val isEnter = transition == Geofence.GEOFENCE_TRANSITION_ENTER
                            val isExit = transition == Geofence.GEOFENCE_TRANSITION_EXIT
                            if (isEnter || isExit) {
                                anchorStateStore.insideHome = isEnter
                                if (settings.routineLearningEnabled) {
                                    recordRoutineEvent("HOME", if (isEnter) "ENTER" else "EXIT")
                                }
                                careNudgeEngine.onAnchorTransition("HOME", isEnter)
                                geofenceRegistryManager.evaluateAndGate(event.triggeringLocation)
                            }
                        }

                        id.startsWith(GeofenceRegistryManager.PREFIX_ANCHOR_WORK) -> {
                            val isEnter = transition == Geofence.GEOFENCE_TRANSITION_ENTER
                            val isExit = transition == Geofence.GEOFENCE_TRANSITION_EXIT
                            if (isEnter || isExit) {
                                anchorStateStore.insideWork = isEnter
                                if (settings.routineLearningEnabled) {
                                    recordRoutineEvent("WORK", if (isEnter) "ENTER" else "EXIT")
                                }
                                careNudgeEngine.onAnchorTransition("WORK", isEnter)
                                geofenceRegistryManager.evaluateAndGate(event.triggeringLocation)
                            }
                        }

                        id.startsWith(GeofenceRegistryManager.PREFIX_OUTER) -> {
                            val placeId = id.removePrefix(GeofenceRegistryManager.PREFIX_OUTER)
                            when (transition) {
                                Geofence.GEOFENCE_TRANSITION_ENTER ->
                                    orchestrator.onGeofenceEvent(placeId, RingTriggerEvent.OUTER_ENTER)
                                Geofence.GEOFENCE_TRANSITION_EXIT ->
                                    orchestrator.onGeofenceEvent(placeId, RingTriggerEvent.OUTER_EXIT)
                                Geofence.GEOFENCE_TRANSITION_DWELL ->
                                    orchestrator.onGeofenceEvent(placeId, RingTriggerEvent.DWELL)
                            }
                        }

                        id.startsWith(GeofenceRegistryManager.PREFIX_INNER) -> {
                            val placeId = id.removePrefix(GeofenceRegistryManager.PREFIX_INNER)
                            if (transition == Geofence.GEOFENCE_TRANSITION_ENTER) {
                                orchestrator.onGeofenceEvent(placeId, RingTriggerEvent.INNER_ENTER)
                            }
                        }
                    }
                }
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun recordRoutineEvent(anchorType: String, transition: String) {
        val now = LocalDateTime.now()
        memoryDao.insertRoutineEvent(
            RoutineEventEntity(
                id = UUID.randomUUID().toString(),
                anchorType = anchorType,
                transition = transition,
                dayOfWeek = now.dayOfWeek.value,
                minuteOfDay = now.hour * 60 + now.minute,
                recordedAt = System.currentTimeMillis()
            )
        )
    }
}
