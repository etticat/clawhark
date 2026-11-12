package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject

object MicContractEvidenceFields {
    fun putInto(json: JSONObject, status: ClawHarkStatus) {
        putInto(json, MicExecutionContract.evaluate(status))
    }

    fun putInto(json: JSONObject, decision: MicContractDecision) {
        json.put("mic_contract_state", decision.state.name)
        json.put("mic_contract_action", decision.action.name)
        json.put("mic_contract_blocks_agent", decision.blocksAgent)
        json.put("mic_contract_capturing", decision.capturing)
        json.put("mic_contract_reason", decision.reason)
        json.put("mic_contract_evidence", JSONArray(decision.evidence))
    }
}
