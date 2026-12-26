package com.lbr.app.engine.delivery

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.lbr.app.data.repository.LbrRepository
import com.lbr.app.domain.model.DeliveryChannel
import com.lbr.app.domain.model.DeliveryOutcome
import com.lbr.app.engine.orchestrator.ReminderTriggerOrchestrator
import com.lbr.app.ui.popup.TaskPopupActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class NotificationActionReceiver : BroadcastReceiver() {

    @Inject lateinit var repository: LbrRepository
    @Inject lateinit var orchestrator: ReminderTriggerOrchestrator

    override fun onReceive(context: Context, intent: Intent) {
        val notifId = intent.getIntExtra(ReminderDeliveryEngine.EXTRA_NOTIF_ID, -1)
        val label = intent.getStringExtra(ReminderDeliveryEngine.EXTRA_LABEL).orEmpty().ifBlank { "Reminder" }
        val taskId = intent.getStringExtra(ReminderDeliveryEngine.EXTRA_TASK_ID)
        val placeId = intent.getStringExtra(ReminderDeliveryEngine.EXTRA_PLACE_ID)
        val visitId = intent.getStringExtra(ReminderDeliveryEngine.EXTRA_VISIT_ID)
        val action = intent.action ?: return

        val actionLabel = when (action) {
            ReminderDeliveryEngine.ACTION_DONE -> "Done tapped"
            ReminderDeliveryEngine.ACTION_NEXT_VISIT -> "Next Visit tapped"
            ReminderDeliveryEngine.ACTION_SKIP_TODAY -> "Skip Today tapped"
            ReminderDeliveryEngine.ACTION_SNOOZE -> "Snooze +15m tapped"
            ReminderDeliveryEngine.ACTION_REPLAY -> "Replay voice tapped"
            else -> return
        }

        if (notifId > 0 && action != ReminderDeliveryEngine.ACTION_REPLAY) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(notifId)
        }

        DeliveryLogStore.record(
            label = label,
            channel = DeliveryChannel.NOTIFICATION,
            outcome = DeliveryOutcome.DELIVERED,
            detail = "Action: $actionLabel"
        )

        if (taskId.isNullOrBlank()) return

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (action) {
                    ReminderDeliveryEngine.ACTION_DONE -> {
                        val details = repository.getTaskWithDetailsOnce(taskId)
                        if (details != null && details.uncheckedItems.isNotEmpty()) {
                            // Open popup directly on carry-over prompt so user can pick place/date
                            context.startActivity(
                                Intent(context, TaskPopupActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                                    putExtra(ReminderDeliveryEngine.EXTRA_TASK_ID, taskId)
                                    placeId?.let { putExtra(ReminderDeliveryEngine.EXTRA_PLACE_ID, it) }
                                    visitId?.let { putExtra(ReminderDeliveryEngine.EXTRA_VISIT_ID, it) }
                                    putExtra(TaskPopupActivity.EXTRA_OPEN_CARRYOVER, true)
                                }
                            )
                        } else {
                            repository.completeTask(taskId, placeId, createCarryover = false)
                        }
                    }
                    ReminderDeliveryEngine.ACTION_NEXT_VISIT -> repository.markNextVisit(taskId, placeId)
                    ReminderDeliveryEngine.ACTION_SKIP_TODAY -> repository.skipToday(taskId, placeId)
                    ReminderDeliveryEngine.ACTION_SNOOZE -> repository.snoozeTask(taskId, placeId, minutes = 15)
                    ReminderDeliveryEngine.ACTION_REPLAY -> orchestrator.replayTaskVoice(taskId, placeId)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
