package ai.etti.clawhark

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import androidx.core.content.ContextCompat

/** Main-thread observations for automatic capture pauses. */
internal class WatchCaptureMonitor(
    private val context: Context,
    private val onChanged: (String?) -> Unit,
    private val onSleepPreferenceChanged: () -> Unit
) : BroadcastReceiver(), SensorEventListener, SharedPreferences.OnSharedPreferenceChangeListener {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val offBody = sensors?.getDefaultSensor(Sensor.TYPE_LOW_LATENCY_OFFBODY_DETECT)
    private var monitoringWrist = false
    private var docked = false
    private var worn: Boolean? = null
    private var sleeping = false
    private var lastSleepStateAtMs = 0L

    fun onSleepStateChanged(asleep: Boolean, atMs: Long?) {
        if (atMs != null) {
            if (atMs < lastSleepStateAtMs || atMs <= 0L) return
            lastSleepStateAtMs = atMs
        }
        sleeping = asleep
        refresh()
    }

    fun start() {
        val battery = ContextCompat.registerReceiver(
            context, this, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED
        )
        if (battery != null) readBattery(battery)
        RecorderSettings.watchCaptureMode(context, this, register = true)
        refresh()
    }

    fun close() {
        RecorderSettings.watchCaptureMode(context, this, register = false)
        context.unregisterReceiver(this)
        sensors?.unregisterListener(this)
    }

    override fun onReceive(context: Context, intent: Intent) {
        readBattery(intent)
        refresh()
    }

    private fun readBattery(intent: Intent) {
        docked = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0 ||
            intent.getIntExtra(BatteryManager.EXTRA_STATUS, 0) == BatteryManager.BATTERY_STATUS_CHARGING
    }

    override fun onSharedPreferenceChanged(prefs: SharedPreferences, key: String?) {
        if (key == RecorderSettings.KEY_PAUSE_WHILE_ASLEEP) {
            if (!RecorderSettings.pausesWhileAsleep(context)) sleeping = false
            onSleepPreferenceChanged()
            refresh()
        } else if (key == RecorderSettings.KEY_PAUSE_WHEN_NOT_WORN) {
            refresh()
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        val value = event.values.firstOrNull() ?: return
        if (monitoringWrist && (value == 0f || value == 1f)) {
            worn = value == 1f
            refresh()
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun refresh() {
        val enabled = RecorderSettings.pausesWhenNotWorn(context)
        if (enabled && !monitoringWrist && offBody != null) {
            monitoringWrist = runCatching {
                sensors?.registerListener(this, offBody, SensorManager.SENSOR_DELAY_NORMAL) == true
            }.getOrDefault(false)
        } else if (!enabled && monitoringWrist) {
            sensors?.unregisterListener(this)
            monitoringWrist = false
            worn = null
        }
        onChanged(watchCapturePause(
            enabled = enabled,
            docked = docked,
            worn = worn,
            sensorAvailable = monitoringWrist,
            pauseForSleep = sleeping && RecorderSettings.pausesWhileAsleep(context)
        ))
    }
}
