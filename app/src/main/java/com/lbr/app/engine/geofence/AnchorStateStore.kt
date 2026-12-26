package com.lbr.app.engine.geofence

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Lightweight persisted state tracking Home/Work anchor occupancy, motion state
 * from Activity Recognition, and care nudge deduplication windows.
 */
@Singleton
class AnchorStateStore @Inject constructor(
    @ApplicationContext context: Context
) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    var insideHome: Boolean
        get() = prefs.getBoolean(KEY_INSIDE_HOME, false)
        set(value) = prefs.edit().putBoolean(KEY_INSIDE_HOME, value).apply()

    var insideWork: Boolean
        get() = prefs.getBoolean(KEY_INSIDE_WORK, false)
        set(value) = prefs.edit().putBoolean(KEY_INSIDE_WORK, value).apply()

    var isMoving: Boolean
        get() = prefs.getBoolean(KEY_IS_MOVING, true)
        set(value) {
            prefs.edit()
                .putBoolean(KEY_IS_MOVING, value)
                .putLong(KEY_LAST_MOTION_CHANGE_MS, System.currentTimeMillis())
                .apply()
        }

    val lastMotionChangedMs: Long
        get() = prefs.getLong(KEY_LAST_MOTION_CHANGE_MS, 0L)

    val insideAnyAnchor: Boolean
        get() = insideHome || insideWork

    var lastCareNudgeKey: String?
        get() = prefs.getString(KEY_LAST_CARE_KEY, null)
        set(value) = prefs.edit().putString(KEY_LAST_CARE_KEY, value).apply()

    companion object {
        private const val PREFS_NAME = "lbr_anchor_state"
        private const val KEY_INSIDE_HOME = "inside_home"
        private const val KEY_INSIDE_WORK = "inside_work"
        private const val KEY_IS_MOVING = "is_moving"
        private const val KEY_LAST_MOTION_CHANGE_MS = "last_motion_change_ms"
        private const val KEY_LAST_CARE_KEY = "last_care_key"
    }
}
