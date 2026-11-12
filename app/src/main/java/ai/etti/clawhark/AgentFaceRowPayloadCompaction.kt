package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject

object AgentFaceRowPayloadCompaction {
    const val VERSION = 1

    fun compact(event: JSONObject, markerPrefix: String) {
        val omittedSources = linkedSetOf<String>()
        event.removeArrayPayload(
            field = "agent_face_standing_directives",
            countField = "agent_face_standing_directive_detail_count",
            omittedSource = "agent_face_standing_directives",
            omittedSources = omittedSources
        )
        event.removeArrayPayload(
            field = "agent_face_items",
            countField = "agent_face_item_count",
            omittedSource = "agent_face_items",
            omittedSources = omittedSources
        )
        event.removeArrayPayload(
            field = "agent_face_dynamic_context_evidence",
            countField = "agent_face_dynamic_context_evidence_count",
            omittedSource = "agent_face_dynamic_context_evidence",
            omittedSources = omittedSources
        )
        event.removeArrayPayload(
            field = "agent_face_dynamic_context_watchface_lines",
            countField = "agent_face_dynamic_context_watchface_line_count",
            omittedSource = "agent_face_dynamic_context_watchface_lines",
            omittedSources = omittedSources
        )
        event.removeArrayPayload(
            field = "watchface_decision_trace_evidence",
            countField = "watchface_decision_trace_evidence_count",
            omittedSource = "watchface_decision_trace_evidence",
            omittedSources = omittedSources
        )
        if (omittedSources.isNotEmpty()) {
            event.put("${markerPrefix}_compacted", true)
            event.put("${markerPrefix}_compaction_version", VERSION)
            event.put("${markerPrefix}_omitted_sources", JSONArray(omittedSources.toList()))
        }
    }

    private fun JSONObject.removeArrayPayload(
        field: String,
        countField: String,
        omittedSource: String,
        omittedSources: MutableSet<String>
    ) {
        if (!has(field)) return
        optJSONArray(field)?.let { array ->
            if (!has(countField)) {
                put(countField, array.length())
            }
        }
        remove(field)
        omittedSources += omittedSource
    }
}
