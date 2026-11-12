package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject

object CapabilityEvidenceFields {
    fun putInto(json: JSONObject, status: ClawHarkStatus) {
        putInto(json, WatchCapabilityLayer.profile(status))
    }

    fun putInto(json: JSONObject, latest: HealthMetricsLatest) {
        val profile = WatchCapabilityLayer.profile(latestHealthExecutorStatus(latest))
        putInto(
            json = json,
            profile = profile.copy(
                microphone = CapabilityState.Unknown,
                blockers = profile.blockers.filterNot(::statusOnlyCapabilityBlocker)
            )
        )
    }

    fun putInto(json: JSONObject, profile: WatchCapabilityProfile) {
        json.put("watch_family", profile.family.name)
        json.put("capability_microphone", profile.microphone.name)
        json.put("capability_drive_sync", profile.driveSync.name)
        json.put("capability_live_heart_rate", profile.liveHeartRate.name)
        json.put("capability_live_hrv", profile.liveHrv.name)
        json.put("capability_movement", profile.movement.name)
        json.put("capability_drive_background_images", profile.driveBackgroundImages.name)
        json.put("capability_blockers", JSONArray(profile.blockers))
    }

    private fun statusOnlyCapabilityBlocker(blocker: String): Boolean {
        return blocker.startsWith("mic_contract_") ||
            blocker == "watchface_missing" ||
            blocker == "watchface_version_mismatch"
    }
}
