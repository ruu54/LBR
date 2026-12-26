package com.lbr.app.engine.audio

import android.content.Context
import android.media.AudioManager

/**
 * Detects active cellular or VoIP calls (WhatsApp/Discord) so LBR never speaks over a call.
 */
class CallStateGuard(context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    fun isInActiveCall(): Boolean {
        return when (audioManager.mode) {
            AudioManager.MODE_IN_CALL,
            AudioManager.MODE_IN_COMMUNICATION,
            AudioManager.MODE_RINGTONE -> true
            else -> false
        }
    }
}
