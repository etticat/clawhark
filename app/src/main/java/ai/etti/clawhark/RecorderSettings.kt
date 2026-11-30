package ai.etti.clawhark

import android.content.Context
import android.content.SharedPreferences

/**
 * User-configurable recorder settings, persisted in plain SharedPreferences.
 *
 * Capture parameters that the battery/health contract depends on (sample rate,
 * chunk length, bitrate, upload cadence) are intentionally NOT exposed here so the
 * 16-hour mic-always-on profile stays verifiable. Only safe, user-meaningful
 * options live here.
 */
object RecorderSettings {
    private const val PREFS = "recorder_settings"
    internal const val KEY_PAUSE_WHILE_ASLEEP = "pause_while_asleep"
    internal const val KEY_PAUSE_WHEN_NOT_WORN = "pause_when_not_worn"
    private const val KEY_RECORDER_ENABLED = "recorder_enabled"
    private const val KEY_UPLOAD_WIFI_ONLY = "upload_wifi_only"
    private const val KEY_DISCLOSURE_ACCEPTED = "disclosure_accepted"
    private const val KEY_HEALTH_MONITORING_ENABLED = "health_monitoring_enabled"

    private const val KEY_PHONE_RELAY_ENABLED = "phone_relay_enabled"
    private const val KEY_DIAGNOSTICS_UPLOAD_ENABLED = "diagnostics_upload_enabled"

    // Default ON preserves existing behaviour for installed users.
    const val DEFAULT_DIAGNOSTICS_UPLOAD_ENABLED = true

    const val DEFAULT_RECORDER_ENABLED = true

    // When the phone companion is nearby, hand finished recordings to it over Bluetooth and
    // let the phone compress and upload. Saves the watch the two most expensive jobs it has
    // besides recording. With no phone in range the watch uploads by itself as before.
    const val DEFAULT_PHONE_RELAY_ENABLED = true

    // Default OFF preserves the existing "upload over any network" behaviour for
    // already-installed users; the toggle lets data/battery-conscious users opt in.
    const val DEFAULT_UPLOAD_WIFI_ONLY = false

    // Heart rate, HRV, stress and movement sensing. Turning it off leaves the
    // microphone untouched; it only stops the non-mic health sensors to save battery.
    const val DEFAULT_HEALTH_MONITORING_ENABLED = true

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isRecorderEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_RECORDER_ENABLED, DEFAULT_RECORDER_ENABLED)
    }

    fun setRecorderEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_RECORDER_ENABLED, enabled).apply()
    }

    fun pausesWhileAsleep(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PAUSE_WHILE_ASLEEP, true)

    fun setPauseWhileAsleep(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_PAUSE_WHILE_ASLEEP, enabled).apply()
    }

    fun pausesWhenNotWorn(context: Context): Boolean =
        prefs(context).getBoolean(KEY_PAUSE_WHEN_NOT_WORN, false)

    fun setPauseWhenNotWorn(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_PAUSE_WHEN_NOT_WORN, enabled).apply()
    }

    internal fun watchCaptureMode(context: Context, listener: SharedPreferences.OnSharedPreferenceChangeListener, register: Boolean) {
        if (register) prefs(context).registerOnSharedPreferenceChangeListener(listener)
        else prefs(context).unregisterOnSharedPreferenceChangeListener(listener)
    }

    fun isPhoneRelayEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_PHONE_RELAY_ENABLED, DEFAULT_PHONE_RELAY_ENABLED)
    }

    fun setPhoneRelayEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_PHONE_RELAY_ENABLED, enabled).apply()
    }

    /**
     * Health/status JSONL and investigation logs to Drive. Off means recordings are the
     * only thing that leaves the watch; diagnostics stay on the watch for local inspection.
     */
    fun isDiagnosticsUploadEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_DIAGNOSTICS_UPLOAD_ENABLED, DEFAULT_DIAGNOSTICS_UPLOAD_ENABLED)
    }

    fun setDiagnosticsUploadEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_DIAGNOSTICS_UPLOAD_ENABLED, enabled).apply()
    }

    fun isUploadWifiOnly(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_UPLOAD_WIFI_ONLY, DEFAULT_UPLOAD_WIFI_ONLY)
    }

    fun setUploadWifiOnly(context: Context, wifiOnly: Boolean) {
        prefs(context).edit().putBoolean(KEY_UPLOAD_WIFI_ONLY, wifiOnly).apply()
    }

    fun isHealthMonitoringEnabled(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_HEALTH_MONITORING_ENABLED, DEFAULT_HEALTH_MONITORING_ENABLED)
    }

    fun setHealthMonitoringEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_HEALTH_MONITORING_ENABLED, enabled).apply()
    }

    /** True once the user has accepted the prominent mic/health recording disclosure. */
    fun isDisclosureAccepted(context: Context): Boolean {
        return prefs(context).getBoolean(KEY_DISCLOSURE_ACCEPTED, false)
    }

    fun setDisclosureAccepted(context: Context, accepted: Boolean) {
        prefs(context).edit().putBoolean(KEY_DISCLOSURE_ACCEPTED, accepted).apply()
    }
}
