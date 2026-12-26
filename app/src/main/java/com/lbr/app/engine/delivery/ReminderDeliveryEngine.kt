package com.lbr.app.engine.delivery

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.graphics.drawable.IconCompat
import com.lbr.app.MainActivity
import com.lbr.app.data.local.media.AvatarImageStorage
import com.lbr.app.domain.model.CompanionIdentity
import com.lbr.app.domain.model.DeliveryChannel
import com.lbr.app.domain.model.DeliveryOutcome
import com.lbr.app.ui.popup.TaskPopupActivity

/**
 * Android 14+-compliant delivery engine.
 * Actionable notifications are the guaranteed baseline; Full-Screen Intent and Overlays
 * are treated strictly as progressive enhancements when explicitly permitted.
 */
object ReminderDeliveryEngine {

    const val CHANNEL_ACTIONABLE = "lbr_reminders_actionable"
    const val CHANNEL_SILENT = "lbr_reminders_silent"
    const val CHANNEL_CARE = "lbr_companion_care"
    const val CHANNEL_SERVICES = "lbr_services"

    const val ACTION_DONE = "com.lbr.app.ACTION_DONE"
    const val ACTION_NEXT_VISIT = "com.lbr.app.ACTION_NEXT_VISIT"
    const val ACTION_SKIP_TODAY = "com.lbr.app.ACTION_SKIP_TODAY"
    const val ACTION_SNOOZE = "com.lbr.app.ACTION_SNOOZE"
    const val ACTION_REPLAY = "com.lbr.app.ACTION_REPLAY"

    const val EXTRA_LABEL = "extra_label"
    const val EXTRA_NOTIF_ID = "extra_notif_id"
    const val EXTRA_TASK_ID = "extra_task_id"
    const val EXTRA_PLACE_ID = "extra_place_id"
    const val EXTRA_VISIT_ID = "extra_visit_id"
    const val EXTRA_MESSAGE = "extra_message"

    fun ensureChannels(context: Context) {
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channels = listOf(
            NotificationChannel(
                CHANNEL_ACTIONABLE,
                "Location Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Primary actionable arrival and departure reminders"
            },
            NotificationChannel(
                CHANNEL_SILENT,
                "Silent Reminders (Voice Active)",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Visual reminder card without chime when voice is speaking"
                setSound(null, null)
                enableVibration(true)
            },
            NotificationChannel(
                CHANNEL_CARE,
                "Companion Care Nudges",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Gentle non-intrusive routine care notes"
            },
            NotificationChannel(
                CHANNEL_SERVICES,
                "Background Proximity & Voice",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Active while tracking proximity or speaking reminder voice"
                setSound(null, null)
            }
        )
        channels.forEach { manager.createNotificationChannel(it) }
    }

    fun canUseFullScreenIntentCompat(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            manager.canUseFullScreenIntent()
        } else {
            true
        }
    }

    fun postActionableReminder(
        context: Context,
        notificationId: Int = 1001,
        companionName: String = CompanionIdentity.DEFAULT_COMPANION_NAME,
        placeName: String = "Superindo",
        message: String = "Sabun mandi & sikat gigi baru",
        silentBecauseVoicePlaying: Boolean = false,
        redactOnLockScreen: Boolean = true,
        avatarPath: String? = null,
        taskId: String? = null,
        placeId: String? = null,
        visitId: String? = null,
        enableFullScreenPopup: Boolean = false
    ) {
        ensureChannels(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        val targetIntent = if (!taskId.isNullOrBlank()) {
            Intent(context, TaskPopupActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_TASK_ID, taskId)
                placeId?.let { putExtra(EXTRA_PLACE_ID, it) }
                visitId?.let { putExtra(EXTRA_VISIT_ID, it) }
                putExtra(EXTRA_MESSAGE, message)
                putExtra(EXTRA_NOTIF_ID, notificationId)
            }
        } else {
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        }

        val openIntent = PendingIntent.getActivity(
            context,
            notificationId,
            targetIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val avatarBitmap = AvatarImageStorage.loadAvatarBitmap(avatarPath)
        val personBuilder = Person.Builder().setName(companionName)
        if (avatarBitmap != null) {
            personBuilder.setIcon(IconCompat.createWithAdaptiveBitmap(avatarBitmap))
        }
        val person = personBuilder.build()

        val messagingStyle = NotificationCompat.MessagingStyle(person)
            .setConversationTitle("$companionName · near $placeName")
            .addMessage(message, System.currentTimeMillis(), person)

        val publicFallback: Notification = NotificationCompat.Builder(context, CHANNEL_ACTIONABLE)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("$companionName · near $placeName")
            .setContentText("Reminder waiting — unlock to view items")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .build()

        val channelId = if (silentBecauseVoicePlaying) CHANNEL_SILENT else CHANNEL_ACTIONABLE

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("$companionName · near $placeName")
            .setContentText(message)
            .setStyle(messagingStyle)
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(
                if (redactOnLockScreen) NotificationCompat.VISIBILITY_PRIVATE
                else NotificationCompat.VISIBILITY_PUBLIC
            )
            .setPublicVersion(publicFallback)
            .addAction(0, "Done", actionPendingIntent(context, notificationId, 1, ACTION_DONE, placeName, taskId, placeId, visitId, message))
            .addAction(0, "Next Visit", actionPendingIntent(context, notificationId, 2, ACTION_NEXT_VISIT, placeName, taskId, placeId, visitId, message))
            .addAction(0, "Skip Today", actionPendingIntent(context, notificationId, 3, ACTION_SKIP_TODAY, placeName, taskId, placeId, visitId, message))
            .addAction(0, "Snooze", actionPendingIntent(context, notificationId, 4, ACTION_SNOOZE, placeName, taskId, placeId, visitId, message))
        if (!taskId.isNullOrBlank()) {
            builder.addAction(0, "Replay", actionPendingIntent(context, notificationId, 5, ACTION_REPLAY, placeName, taskId, placeId, visitId, message))
        }

        if (enableFullScreenPopup && canUseFullScreenIntentCompat(context)) {
            builder.setFullScreenIntent(openIntent, true)
        } else if (canUseFullScreenIntentCompat(context)) {
            builder.setFullScreenIntent(openIntent, false)
        }

        try {
            manager.notify(notificationId, builder.build())
            DeliveryLogStore.record(
                label = "$companionName · $placeName",
                channel = DeliveryChannel.NOTIFICATION,
                outcome = DeliveryOutcome.DELIVERED,
                detail = if (redactOnLockScreen) "Posted (lock-screen redacted)" else "Posted (public)"
            )
        } catch (se: SecurityException) {
            DeliveryLogStore.record(
                label = "$companionName · $placeName",
                channel = DeliveryChannel.NOTIFICATION,
                outcome = DeliveryOutcome.FAILED,
                detail = "POST_NOTIFICATIONS denied: ${se.message}"
            )
        }
    }

    fun postCareNudge(
        context: Context,
        companionName: String,
        message: String,
        avatarPath: String? = null,
        notificationId: Int = 1800
    ) {
        ensureChannels(context)
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val openIntent = PendingIntent.getActivity(
            context,
            notificationId,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val avatarBitmap = AvatarImageStorage.loadAvatarBitmap(avatarPath)
        val personBuilder = Person.Builder().setName(companionName)
        if (avatarBitmap != null) {
            personBuilder.setIcon(IconCompat.createWithAdaptiveBitmap(avatarBitmap))
        }
        val person = personBuilder.build()
        val style = NotificationCompat.MessagingStyle(person)
            .setConversationTitle(companionName)
            .addMessage(message, System.currentTimeMillis(), person)

        val notif = NotificationCompat.Builder(context, CHANNEL_CARE)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(companionName)
            .setContentText(message)
            .setStyle(style)
            .setContentIntent(openIntent)
            .setAutoCancel(true)
            .build()

        runCatching { manager.notify(notificationId, notif) }
    }

    private fun actionPendingIntent(
        context: Context,
        notifId: Int,
        codeOffset: Int,
        action: String,
        label: String,
        taskId: String?,
        placeId: String?,
        visitId: String?,
        message: String
    ): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            this.action = action
            putExtra(EXTRA_NOTIF_ID, notifId)
            putExtra(EXTRA_LABEL, label)
            putExtra(EXTRA_MESSAGE, message)
            taskId?.let { putExtra(EXTRA_TASK_ID, it) }
            placeId?.let { putExtra(EXTRA_PLACE_ID, it) }
            visitId?.let { putExtra(EXTRA_VISIT_ID, it) }
        }
        return PendingIntent.getBroadcast(
            context,
            notifId * 10 + codeOffset,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }
}
