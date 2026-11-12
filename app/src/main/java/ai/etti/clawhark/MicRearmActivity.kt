package ai.etti.clawhark

import android.app.Activity
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.WindowManager
import android.widget.TextView
import androidx.core.content.ContextCompat

class MicRearmActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private var service: RecordingService? = null
    private var bound = false
    private var bindRequested = false
    private var rearmRequested = false
    private var fallbackRearmRequested = false
    private var finishScheduled = false
    private var rearmReason = "mic-rearm-activity"
    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = (binder as RecordingService.LocalBinder).getService()
            bound = true
            requestForegroundMicRearm()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null
            bound = false
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AppLog.init(this)
        if (!RecorderSettings.isRecorderEnabled(this)) {
            AppLog.i(TAG, "Recorder disabled; mic rearm ignored")
            finish()
            return
        }

        setShowWhenLocked(true)
        setTurnScreenOn(true)
        window.addFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
        )
        getSystemService(KeyguardManager::class.java)?.requestDismissKeyguard(this, null)

        rearmReason = intent.getStringExtra(RecordingService.EXTRA_REASON) ?: "mic-rearm-activity"
        setContentView(
            TextView(this).apply {
                text = "Restoring mic"
                textSize = 18f
                setTextColor(0xFFFFFFFF.toInt())
                setBackgroundColor(0xFF000000.toInt())
                gravity = android.view.Gravity.CENTER
            }
        )
    }

    override fun onResume() {
        super.onResume()
        if (!RecorderSettings.isRecorderEnabled(this)) {
            finish()
            return
        }
        requestForegroundServiceMicRearm("visible-activity-resume")
        if (!bindRequested) {
            bindRequested = bindService(Intent(this, RecordingService::class.java), connection, Context.BIND_AUTO_CREATE)
        }
        handler.postDelayed(::requestForegroundMicRearm, DIRECT_REARM_AFTER_FALLBACK_DELAY_MS)
        if (!finishScheduled) {
            finishScheduled = true
            handler.postDelayed({
                moveTaskToBack(true)
                finish()
            }, REARM_VISIBLE_MS)
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        if (bound) {
            unbindService(connection)
            bound = false
        }
        bindRequested = false
        super.onDestroy()
    }

    private fun requestForegroundMicRearm() {
        if (isFinishing || isDestroyed) return
        if (!RecorderSettings.isRecorderEnabled(this)) {
            finish()
            return
        }
        if (!visibleRearmStillNeeded()) {
            AppLog.i(TAG, "Visible mic rearm no longer needed: $rearmReason")
            return
        }
        val boundService = service
        if (boundService != null) {
            if (rearmRequested) return
            rearmRequested = true
            AppLog.i(TAG, "Rearming microphone from visible foreground activity: $rearmReason")
            boundService.rearmMicFromVisibleActivity(rearmReason)
            return
        }
        requestForegroundServiceMicRearm("visible-activity-unbound")
    }

    private fun requestForegroundServiceMicRearm(trigger: String) {
        if (fallbackRearmRequested || isFinishing || isDestroyed) return
        fallbackRearmRequested = true
        AppLog.i(TAG, "Requesting microphone rearm through foreground service fallback: $rearmReason ($trigger)")
        try {
            ContextCompat.startForegroundService(
                this,
                Intent(this, RecordingService::class.java).apply {
                    action = RecordingService.ACTION_REARM_MIC
                    putExtra(RecordingService.EXTRA_REASON, rearmReason)
                }
            )
        } catch (e: Exception) {
            fallbackRearmRequested = false
            AppLog.e(TAG, "Foreground service mic rearm fallback failed: $rearmReason", e)
        }
    }

    private fun visibleRearmStillNeeded(): Boolean {
        return try {
            MicRearmVisibleRecoveryPolicy.needsVisibleRearm(ClawHarkStatusReader.read(filesDir))
        } catch (_: Exception) {
            true
        }
    }

    companion object {
        private const val TAG = "MicRearm"
        private const val REARM_SERVICE_START_DELAY_MS = 1_500L
        private const val DIRECT_REARM_AFTER_FALLBACK_DELAY_MS = REARM_SERVICE_START_DELAY_MS + 500L
        private const val REARM_VISIBLE_MS = 30_000L
    }
}
