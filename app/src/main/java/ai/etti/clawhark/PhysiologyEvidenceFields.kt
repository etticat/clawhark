package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject

object PhysiologyEvidenceFields {
    fun putInto(json: JSONObject, status: ClawHarkStatus, nowMs: Long) {
        putInto(json, PersonalPhysiologyEngine.assess(status, nowMs))
    }

    fun putInto(json: JSONObject, latest: HealthMetricsLatest, nowMs: Long) {
        putInto(json, PersonalPhysiologyEngine.assess(latest, nowMs))
    }

    fun putInto(json: JSONObject, physiology: PersonalPhysiologyAssessment) {
        json.put("physiology_state", physiology.state.name)
        json.put("physiology_score", physiology.score)
        json.put("physiology_confidence", physiology.confidence)
        json.put("physiology_mental_stress_eligible", physiology.mentalStressEligible)
        json.put("physiology_primary_driver", physiology.primaryDriver)
        json.put("physiology_fresh_signal_count", physiology.freshSignalCount)
        json.put("physiology_heart_rate_baseline_maturity", physiology.heartRateBaselineMaturity)
        json.put("physiology_hrv_baseline_maturity", physiology.hrvBaselineMaturity)
        physiology.heartRateScore?.let { json.put("physiology_heart_rate_score", it) }
            ?: json.remove("physiology_heart_rate_score")
        physiology.hrvScore?.let { json.put("physiology_hrv_score", it) }
            ?: json.remove("physiology_hrv_score")
        physiology.stressModelScore?.let { json.put("physiology_stress_model_score", it) }
            ?: json.remove("physiology_stress_model_score")
        json.put("physiology_evidence", JSONArray(physiology.evidence))
    }
}
