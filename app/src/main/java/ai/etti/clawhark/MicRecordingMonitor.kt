package ai.etti.clawhark

import android.content.Context
import android.media.AudioManager
import android.media.MediaRecorder

object MicRecordingMonitor {
    data class MicSessionState(
        val present: Boolean,
        val silenced: Boolean,
        val observable: Boolean = true
    ) {
        val active: Boolean
            get() = present && !silenced
    }

    fun micSessionState(context: Context, audioSessionId: Int, tag: String): MicSessionState {
        if (audioSessionId <= 0) return MicSessionState(present = false, silenced = false)
        return try {
            val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
            val session = audioManager.activeRecordingConfigurations.firstOrNull { config ->
                config.clientAudioSessionId == audioSessionId &&
                    config.clientAudioSource == MediaRecorder.AudioSource.MIC
            }
            MicSessionState(
                present = session != null,
                silenced = session?.isClientSilenced == true
            )
        } catch (e: Exception) {
            AppLog.d(tag, "Unable to inspect ClawHark mic session state: ${e.message}")
            MicSessionState(present = false, silenced = false, observable = false)
        }
    }

    fun isMicSessionActive(context: Context, audioSessionId: Int, tag: String): Boolean {
        return micSessionState(context, audioSessionId, tag).active
    }

    fun isMicSessionSilenced(context: Context, audioSessionId: Int, tag: String): Boolean {
        return micSessionState(context, audioSessionId, tag).silenced
    }
}
