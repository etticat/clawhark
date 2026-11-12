package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject

object MovementModeEvidenceFields {
    fun putInto(json: JSONObject, status: ClawHarkStatus, nowMs: Long) {
        putInto(json, MovementModePolicy.classify(status, nowMs))
    }

    fun putInto(json: JSONObject, latest: HealthMetricsLatest, nowMs: Long) {
        putInto(json, latestHealthExecutorStatus(latest), nowMs)
    }

    fun putInto(json: JSONObject, movement: MovementModeDecision) {
        json.put("movement_mode", movement.mode.name)
        json.put("movement_mode_confidence", movement.confidence)
        json.put("movement_mode_source", movement.source)
        json.put("movement_suppresses_mental_stress", movement.suppressesMentalStress)
        json.put("movement_mode_evidence", JSONArray(movement.evidence))
    }
}
