package com.lbr.app.engine.delivery

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import com.lbr.app.data.local.media.AvatarImageStorage
import com.lbr.app.domain.model.CompanionIdentity
import com.lbr.app.ui.popup.TaskPopupActivity

/**
 * Lightweight native-View floating overlay card shown over unlocked apps when
 * SYSTEM_ALERT_WINDOW is granted and Overlay is enabled in Settings.
 */
class TaskOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private val handler = Handler(Looper.getMainLooper())
    private val dismissRunnable = Runnable { stopSelf() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        val taskId = intent?.getStringExtra(ReminderDeliveryEngine.EXTRA_TASK_ID)
        val placeId = intent?.getStringExtra(ReminderDeliveryEngine.EXTRA_PLACE_ID)
        val visitId = intent?.getStringExtra(ReminderDeliveryEngine.EXTRA_VISIT_ID)
        val companionName = intent?.getStringExtra(EXTRA_COMPANION_NAME)
            .orEmpty().ifBlank { CompanionIdentity.DEFAULT_COMPANION_NAME }
        val placeName = intent?.getStringExtra(EXTRA_PLACE_NAME).orEmpty().ifBlank { "Nearby" }
        val title = intent?.getStringExtra(EXTRA_TASK_TITLE).orEmpty().ifBlank { "Reminder" }
        val subtitle = intent?.getStringExtra(EXTRA_SUBTITLE).orEmpty()
        val avatarPath = intent?.getStringExtra(EXTRA_AVATAR_PATH)
        val notifId = intent?.getIntExtra(ReminderDeliveryEngine.EXTRA_NOTIF_ID, -1) ?: -1

        removeCurrentOverlay()
        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        windowManager = wm

        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = dp(20).toFloat()
                setColor(Color.parseColor("#EE141418"))
                setStroke(dp(1), Color.parseColor("#668B5CF6"))
            }
            elevation = dp(12).toFloat()
        }

        // Header: Avatar + Companion Name (never app name!)
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val avatarBitmap = AvatarImageStorage.loadAvatarBitmap(avatarPath)
        if (avatarBitmap != null) {
            val iv = ImageView(this).apply {
                setImageBitmap(avatarBitmap)
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = LinearLayout.LayoutParams(dp(38), dp(38)).apply {
                    marginEnd = dp(10)
                }
            }
            header.addView(iv)
        }
        val headerText = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        headerText.addView(TextView(this).apply {
            text = "$companionName · near $placeName"
            setTextColor(Color.parseColor("#C4B5FD"))
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
        })
        headerText.addView(TextView(this).apply {
            text = title
            setTextColor(Color.WHITE)
            textSize = 16f
            setTypeface(typeface, Typeface.BOLD)
        })
        header.addView(headerText)
        card.addView(header)

        if (subtitle.isNotBlank()) {
            card.addView(TextView(this).apply {
                text = subtitle
                setTextColor(Color.parseColor("#D4D4D8"))
                textSize = 13f
                setPadding(0, dp(8), 0, dp(10))
            })
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(6), 0, 0)
        }

        fun makeBtn(label: String, textColor: Int, bgColor: Int, onClick: () -> Unit): Button {
            return Button(this).apply {
                text = label
                textSize = 12f
                isAllCaps = false
                setTextColor(textColor)
                background = GradientDrawable().apply {
                    cornerRadius = dp(12).toFloat()
                    setColor(bgColor)
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    dp(36)
                ).apply { marginStart = dp(8) }
                setPadding(dp(12), 0, dp(12), 0)
                setOnClickListener { onClick() }
            }
        }

        btnRow.addView(makeBtn("Dismiss", Color.parseColor("#A1A1AA"), Color.parseColor("#27272A")) {
            stopSelf()
        })
        if (!taskId.isNullOrBlank()) {
            btnRow.addView(makeBtn("Open", Color.WHITE, Color.parseColor("#4C1D95")) {
                startActivity(Intent(this, TaskPopupActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    putExtra(ReminderDeliveryEngine.EXTRA_TASK_ID, taskId)
                    placeId?.let { putExtra(ReminderDeliveryEngine.EXTRA_PLACE_ID, it) }
                    visitId?.let { putExtra(ReminderDeliveryEngine.EXTRA_VISIT_ID, it) }
                    putExtra(ReminderDeliveryEngine.EXTRA_NOTIF_ID, notifId)
                })
                stopSelf()
            })
            btnRow.addView(makeBtn("Done", Color.WHITE, Color.parseColor("#7C3AED")) {
                sendBroadcast(Intent(this, NotificationActionReceiver::class.java).apply {
                    action = ReminderDeliveryEngine.ACTION_DONE
                    putExtra(ReminderDeliveryEngine.EXTRA_TASK_ID, taskId)
                    placeId?.let { putExtra(ReminderDeliveryEngine.EXTRA_PLACE_ID, it) }
                    visitId?.let { putExtra(ReminderDeliveryEngine.EXTRA_VISIT_ID, it) }
                    putExtra(ReminderDeliveryEngine.EXTRA_NOTIF_ID, notifId)
                    putExtra(ReminderDeliveryEngine.EXTRA_LABEL, placeName)
                })
                stopSelf()
            })
        }
        card.addView(btnRow)

        val params = WindowManager.LayoutParams(
            resources.displayMetrics.widthPixels - dp(28),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(48)
        }

        runCatching {
            wm.addView(card, params)
            overlayView = card
            handler.removeCallbacks(dismissRunnable)
            handler.postDelayed(dismissRunnable, 45_000L)
        }.onFailure {
            stopSelf()
        }

        return START_NOT_STICKY
    }

    private fun removeCurrentOverlay() {
        handler.removeCallbacks(dismissRunnable)
        overlayView?.let { v ->
            runCatching { windowManager?.removeView(v) }
        }
        overlayView = null
    }

    override fun onDestroy() {
        removeCurrentOverlay()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_COMPANION_NAME = "overlay_companion_name"
        private const val EXTRA_PLACE_NAME = "overlay_place_name"
        private const val EXTRA_TASK_TITLE = "overlay_task_title"
        private const val EXTRA_SUBTITLE = "overlay_subtitle"
        private const val EXTRA_AVATAR_PATH = "overlay_avatar_path"

        fun show(
            context: Context,
            companionName: String,
            placeName: String,
            taskTitle: String,
            subtitle: String,
            avatarPath: String?,
            taskId: String?,
            placeId: String?,
            visitId: String?,
            notificationId: Int
        ) {
            if (!Settings.canDrawOverlays(context)) return
            val intent = Intent(context, TaskOverlayService::class.java).apply {
                putExtra(EXTRA_COMPANION_NAME, companionName)
                putExtra(EXTRA_PLACE_NAME, placeName)
                putExtra(EXTRA_TASK_TITLE, taskTitle)
                putExtra(EXTRA_SUBTITLE, subtitle)
                avatarPath?.let { putExtra(EXTRA_AVATAR_PATH, it) }
                taskId?.let { putExtra(ReminderDeliveryEngine.EXTRA_TASK_ID, it) }
                placeId?.let { putExtra(ReminderDeliveryEngine.EXTRA_PLACE_ID, it) }
                visitId?.let { putExtra(ReminderDeliveryEngine.EXTRA_VISIT_ID, it) }
                putExtra(ReminderDeliveryEngine.EXTRA_NOTIF_ID, notificationId)
            }
            runCatching { context.startService(intent) }
        }
    }
}
