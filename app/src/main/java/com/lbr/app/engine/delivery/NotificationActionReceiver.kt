package com.lbr.app.engine.delivery

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.lbr.app.domain.model.DeliveryChannel
import com.lbr.app.domain.model.DeliveryOutcome

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val notifId = intent.getIntExtra(ReminderDeliveryEngine.EXTRA_NOTIF_ID, -1)
        val label = intent.getStringExtra(ReminderDeliveryEngine.EXTRA_LABEL).orEmpty().ifBlank { "Reminder" }
        val actionLabel = when (intent.action) {
            ReminderDeliveryEngine.ACTION_DONE -> "Done tapped"
            ReminderDeliveryEngine.ACTION_NEXT_VISIT -> "Next Visit tapped"
            ReminderDeliveryEngine.ACTION_SKIP_TODAY -> "Skip Today tapped"
            ReminderDeliveryEngine.ACTION_SNOOZE -> "Snooze +15m tapped"
            else -> return
        }
        if (notifId > 0) {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.cancel(notifId)
        }
        DeliveryLogStore.record(
            label = label,
            channel = DeliveryChannel.NOTIFICATION,
            outcome = DeliveryOutcome.DELIVERED,
            detail = "Action: $actionLabel"
        )
    }
}
