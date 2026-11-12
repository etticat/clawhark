package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.security.MessageDigest
import kotlin.math.max

data class AgentFaceItem(
    val text: String,
    val kind: String = "note",
    val dueAtMs: Long? = null
)

data class AgentFaceDynamicContext(
    val mode: String = "context",
    val largeText: String? = null,
    val headline: String? = null,
    val message: String? = null,
    val priority: Int = DynamicFacePriority.DEFAULT_AGENT_PRIORITY,
    val takeover: Boolean = true,
    val minimal: Boolean = false,
    val metricScale: Float? = null,
    val accentColor: String? = null,
    val backgroundColor: String? = null,
    val startsAtMs: Long? = null,
    val expiresAtMs: Long? = null,
    val priorityFreshForMs: Long? = null,
    val priorityDecayPerHour: Double? = null,
    val priorityReason: String? = null,
    val feedbackKey: String? = null,
    val evidence: List<String> = emptyList(),
    val watchFaceLines: List<String> = emptyList()
) {
    fun isActive(nowMs: Long): Boolean {
        if (!takeover) return false
        startsAtMs?.let { if (nowMs < it) return false }
        expiresAtMs?.let { if (nowMs > it) return false }
        return true
    }

    fun priorityAgeMs(payloadUpdatedAtMs: Long?, nowMs: Long): Long? =
        DynamicFacePriority.companionAgeMs(payloadUpdatedAtMs, nowMs, priorityFreshForMs)

    fun priorityFutureSkewMs(payloadUpdatedAtMs: Long?, nowMs: Long): Long? =
        DynamicFacePriority.futureSkewMs(payloadUpdatedAtMs, nowMs)

    fun hasPriorityTimestampFault(payloadUpdatedAtMs: Long?, nowMs: Long): Boolean =
        DynamicFacePriority.hasFutureTimestampFault(payloadUpdatedAtMs, nowMs)

    fun effectivePriority(payloadUpdatedAtMs: Long?, nowMs: Long): Int =
        DynamicFacePriority.effectiveCompanionPriority(
            basePriority = priority,
            updatedAtMs = payloadUpdatedAtMs,
            nowMs = nowMs,
            freshForMs = priorityFreshForMs,
            decayPerHour = priorityDecayPerHour
        )

    companion object {
        const val MAX_PRIORITY = DynamicFacePriority.MAX_PRIORITY
    }
}

data class AgentStandingDirective(
    val name: String,
    val objective: String,
    val priority: Int = DynamicFacePriority.DEFAULT_AGENT_PRIORITY,
    val cadenceMinutes: Int? = null,
    val expiresAtMs: Long? = null,
    val requiredSignals: List<String> = emptyList(),
    val feedbackKey: String? = null
)

data class AgentFacePayload(
    val headline: String,
    val message: String,
    val decisionAuthority: String? = null,
    val watchRole: String? = null,
    val controlPlane: String? = null,
    val executorBoundary: String? = null,
    val payloadSchemaVersion: Int? = null,
    val decisionId: String? = null,
    val decisionEpochMs: Long? = null,
    val payloadFingerprint: String? = null,
    val computedPayloadFingerprint: String? = null,
    val payloadFingerprintVerified: Boolean = false,
    val mode: String = "mindful",
    val priority: String = "normal",
    val priorityReason: String? = null,
    val feedbackKey: String? = null,
    val priorityFreshForMs: Long? = null,
    val priorityDecayPerHour: Double? = null,
    val theme: String = "night",
    val backgroundColor: String? = null,
    val accentColor: String? = null,
    val backgroundImage: String? = null,
    val updatedAtMs: Long? = null,
    val updatedAtSource: String? = null,
    val expiresAtMs: Long? = null,
    val watchFaceLines: List<String> = emptyList(),
    val items: List<AgentFaceItem> = emptyList(),
    val dynamicContext: AgentFaceDynamicContext? = null,
    val cyclingZoneTarget: CyclingZoneTarget? = null,
    val standingDirectives: List<AgentStandingDirective> = emptyList(),
    val driveSyncedAtMs: Long? = null,
    val drivePayloadSha256: String? = null,
    val drivePayloadBytes: Long? = null,
    val driveBacked: Boolean = true
) {
    fun isExpired(nowMs: Long): Boolean = expiresAtMs?.let { nowMs > it } ?: false

    fun controlPlaneVerified(): Boolean =
        decisionAuthority == DECISION_AUTHORITY_AGENT &&
            watchRole == WATCH_ROLE_EXECUTOR_ONLY &&
            controlPlane == CONTROL_PLANE_DRIVE &&
            executorBoundary == EXECUTOR_BOUNDARY_AGENT_WITH_JIT_OVERLAY

    fun ageLabel(nowMs: Long): String {
        val updated = updatedAtMs ?: return "local"
        val minutes = max(0L, (nowMs - updated) / 60_000L)
        return when {
            minutes < 1 -> "just now"
            minutes < 60 -> "${minutes}m ago"
            minutes < 24 * 60 -> "${minutes / 60}h ago"
            else -> "${minutes / (24 * 60)}d ago"
        }
    }

    fun displayItems(limit: Int = 3): List<String> =
        items.take(limit).map { item ->
            when {
                item.kind.isBlank() || item.kind == "note" -> item.text
                else -> "${item.kind}: ${item.text}"
            }
        }

    fun rootPriorityBase(): Int =
        DynamicFacePriority.parseCompanionPriority(priority)
            ?: DynamicFacePriority.DEFAULT_AGENT_PRIORITY

    fun rootPriorityAgeMs(nowMs: Long): Long? =
        DynamicFacePriority.companionAgeMs(updatedAtMs, nowMs, priorityFreshForMs)

    fun rootPriorityFutureSkewMs(nowMs: Long): Long? =
        DynamicFacePriority.futureSkewMs(updatedAtMs, nowMs)

    fun hasRootPriorityTimestampFault(nowMs: Long): Boolean =
        DynamicFacePriority.hasFutureTimestampFault(updatedAtMs, nowMs)

    fun rootEffectivePriority(nowMs: Long): Int =
        DynamicFacePriority.effectiveCompanionPriority(
            basePriority = rootPriorityBase(),
            updatedAtMs = updatedAtMs,
            nowMs = nowMs,
            freshForMs = priorityFreshForMs,
            decayPerHour = priorityDecayPerHour
        )

    companion object {
        val EMPTY = AgentFacePayload(
            headline = "Waiting for Agent",
            message = "Sync agent_face.json from Drive to show reminders and mindful prompts.",
            mode = "idle",
            priority = "normal",
            driveBacked = false
        )

        fun fromJson(raw: String): AgentFacePayload {
            val json = JSONObject(normalizedJsonObjectText(raw))
            json.validatePayloadStructure()
            json.validateAliasConflicts("payload", ROOT_ALIAS_GROUPS)
            json.validateWatchFaceAliasConflicts("payload")
            json.validateItemAliasConflicts()
            json.validateRootNumericFields()
            json.validateItemNumericFields()
            json.validatePriorityField("payload", "priority")
            json.validateControlPlaneFields()
            val payloadFingerprint = json.optCleanString("payload_fingerprint")
                ?: json.optCleanString("payloadFingerprint")
            val computedPayloadFingerprint = payloadFingerprintFor(json)
            payloadFingerprint?.let { declared ->
                require(PAYLOAD_FINGERPRINT.matches(declared)) {
                    "payload.payload_fingerprint must be a 64-character lowercase SHA-256 hex digest"
                }
                require(declared == computedPayloadFingerprint) {
                    "payload.payload_fingerprint must match the canonical payload fingerprint " +
                        "(declared=$declared computed=$computedPayloadFingerprint)"
                }
            }
            val headline = json.optCleanString("headline")
                ?: json.optCleanString("title")
                ?: ""
            val message = json.optCleanString("message")
                ?: json.optCleanString("body")
                ?: ""
            val updatedAtMs = json.optNullableLong("updated_at_ms")
                ?: json.optNullableLong("updatedAtMs")

            return AgentFacePayload(
                headline = headline,
                message = message,
                decisionAuthority = json.optCleanString("decision_authority")
                    ?: json.optCleanString("decisionAuthority"),
                watchRole = json.optCleanString("watch_role") ?: json.optCleanString("watchRole"),
                controlPlane = json.optCleanString("control_plane") ?: json.optCleanString("controlPlane"),
                executorBoundary = json.optCleanString("executor_boundary")
                    ?: json.optCleanString("executorBoundary"),
                payloadSchemaVersion = json.optNullableInt("payload_schema_version")
                    ?: json.optNullableInt("payloadSchemaVersion"),
                decisionId = json.optCleanString("decision_id") ?: json.optCleanString("decisionId"),
                decisionEpochMs = json.optNullableLong("decision_epoch_ms")
                    ?: json.optNullableLong("decisionEpochMs"),
                payloadFingerprint = payloadFingerprint,
                computedPayloadFingerprint = computedPayloadFingerprint,
                payloadFingerprintVerified = payloadFingerprint != null,
                mode = json.optCleanString("mode") ?: "mindful",
                priority = json.optCleanString("priority") ?: "normal",
                priorityReason = json.optCleanString("priority_reason") ?: json.optCleanString("priorityReason"),
                feedbackKey = json.optCleanString("feedback_key")
                    ?: json.optCleanString("feedbackKey")
                    ?: json.optCleanString("priority_feedback_key")
                    ?: json.optCleanString("priorityFeedbackKey"),
                priorityFreshForMs = json.optNullableLong("priority_fresh_for_ms")
                    ?: json.optNullableLong("priorityFreshForMs"),
                priorityDecayPerHour = json.optNullableDouble("priority_decay_per_hour")
                    ?.takeIf { it >= 0.0 }
                    ?: json.optNullableDouble("priorityDecayPerHour")?.takeIf { it >= 0.0 },
                theme = json.optCleanString("theme")
                    ?: json.optCleanString("background")
                    ?: "night",
                backgroundColor = json.optCleanString("background_color")
                    ?: json.optCleanString("backgroundColor"),
                accentColor = json.optCleanString("accent_color")
                    ?: json.optCleanString("accentColor"),
                backgroundImage = json.optCleanString("background_image")
                    ?: json.optCleanString("backgroundImage")
                    ?: json.optCleanString("background_image_file")
                    ?: json.optCleanString("backgroundImageFile"),
                updatedAtMs = updatedAtMs,
                updatedAtSource = updatedAtMs?.let { UPDATED_AT_SOURCE_PAYLOAD },
                expiresAtMs = json.optNullableLong("expires_at_ms")
                    ?: json.optNullableLong("expiresAtMs"),
                watchFaceLines = json.optWatchFaceLines(),
                items = json.optJSONArray("items").toItems(),
                dynamicContext = json.optJSONObject("dynamic_face").toDynamicContext()
                    ?: json.optJSONObject("dynamicFace").toDynamicContext(),
                cyclingZoneTarget = json.optCyclingZoneTarget(),
                standingDirectives = json.optJSONArray("standing_directives").toStandingDirectives()
                    .ifEmpty { json.optJSONArray("standingDirectives").toStandingDirectives() }
            )
        }

        const val UPDATED_AT_SOURCE_PAYLOAD = "payload"
        const val UPDATED_AT_SOURCE_DRIVE_SYNC_MARKER = "drive_sync_marker"
        const val DECISION_AUTHORITY_AGENT = "Agent"
        const val WATCH_ROLE_EXECUTOR_ONLY = "executor_only"
        const val CONTROL_PLANE_DRIVE = "Drive"
        const val EXECUTOR_BOUNDARY_AGENT_WITH_JIT_OVERLAY =
            "execute_agent_with_jit_overlay_and_safety_feedback"

        fun payloadFingerprintForJson(raw: String): String =
            payloadFingerprintFor(JSONObject(normalizedJsonObjectText(raw)))

        fun normalizedJsonObjectText(raw: String): String =
            normalizedJsonObjectText(raw.removePrefix(UTF8_BOM).trim(), depth = 0)

        private fun normalizedJsonObjectText(raw: String, depth: Int): String {
            if (raw.isBlank()) {
                throw IllegalArgumentException("agent_face.json must be a JSON object; content is empty")
            }
            parseStrictJsonValue(raw)?.let { value ->
                return when (value) {
                    is JSONObject -> raw
                    is String -> {
                        require(depth < MAX_NORMALIZATION_DEPTH) {
                            "agent_face.json is a nested JSON string too many times"
                        }
                        normalizedJsonObjectText(value.removePrefix(UTF8_BOM).trim(), depth + 1)
                    }
                    else -> throw notJsonObjectError(raw)
                }
            }
            markdownFencedJsonBlock(raw)?.let { fenced ->
                require(depth < MAX_NORMALIZATION_DEPTH) {
                    "agent_face.json is nested in too many wrappers"
                }
                return normalizedJsonObjectText(fenced.removePrefix(UTF8_BOM).trim(), depth + 1)
            }
            throw notJsonObjectError(raw)
        }

        private fun parseStrictJsonValue(raw: String): Any? {
            return runCatching {
                val tokener = JSONTokener(raw)
                val value = tokener.nextValue()
                if (tokener.nextClean() != '\u0000') return@runCatching null
                if (value is String && raw.firstOrNull() != '"') return@runCatching null
                value
            }.getOrNull()
        }

        private fun markdownFencedJsonBlock(raw: String): String? {
            val start = raw.indexOf(MARKDOWN_FENCE)
            if (start < 0) return null
            val headerStart = start + MARKDOWN_FENCE.length
            val contentStart = raw.indexOf('\n', headerStart).takeIf { it >= 0 } ?: return null
            val info = raw.substring(headerStart, contentStart).trim().lowercase(java.util.Locale.US)
            if (info.isNotEmpty() && info != "json" && info != "application/json") return null
            val end = raw.indexOf(MARKDOWN_FENCE, contentStart + 1).takeIf { it >= 0 } ?: return null
            if (raw.indexOf(MARKDOWN_FENCE, end + MARKDOWN_FENCE.length) >= 0) return null
            return raw.substring(contentStart + 1, end)
        }

        private fun notJsonObjectError(raw: String): IllegalArgumentException {
            val preview = raw
                .lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() }
                ?.take(MAX_INVALID_JSON_PREVIEW_CHARS)
                ?: "blank"
            return IllegalArgumentException(
                "agent_face.json must be a JSON object or one fenced json block; first content: $preview"
            )
        }

        private val ROOT_ALIAS_GROUPS = listOf(
            arrayOf("dynamic_face", "dynamicFace"),
            arrayOf("headline", "title"),
            arrayOf("message", "body"),
            arrayOf("decision_authority", "decisionAuthority"),
            arrayOf("watch_role", "watchRole"),
            arrayOf("control_plane", "controlPlane"),
            arrayOf("executor_boundary", "executorBoundary"),
            arrayOf("payload_schema_version", "payloadSchemaVersion"),
            arrayOf("decision_id", "decisionId"),
            arrayOf("decision_epoch_ms", "decisionEpochMs"),
            arrayOf("payload_fingerprint", "payloadFingerprint"),
            arrayOf("theme", "background"),
            arrayOf("updated_at_ms", "updatedAtMs"),
            arrayOf("expires_at_ms", "expiresAtMs"),
            arrayOf("priority_fresh_for_ms", "priorityFreshForMs"),
            arrayOf("priority_decay_per_hour", "priorityDecayPerHour"),
            arrayOf("priority_reason", "priorityReason"),
            arrayOf("feedback_key", "feedbackKey", "priority_feedback_key", "priorityFeedbackKey"),
            arrayOf("background_color", "backgroundColor"),
            arrayOf("accent_color", "accentColor"),
            arrayOf("background_image", "backgroundImage", "background_image_file", "backgroundImageFile"),
            arrayOf("cycling_zone_2_low_bpm", "cyclingZone2LowBpm"),
            arrayOf("cycling_zone_2_high_bpm", "cyclingZone2HighBpm"),
            arrayOf("watchface_lines", "watch_face_lines", "watchFaceLines"),
            arrayOf("standing_directives", "standingDirectives")
        )
        private val DYNAMIC_ALIAS_GROUPS = listOf(
            arrayOf("headline", "title"),
            arrayOf("message", "body"),
            arrayOf("large_text", "largeText"),
            arrayOf("starts_at_ms", "startsAtMs"),
            arrayOf("expires_at_ms", "expiresAtMs"),
            arrayOf("priority_fresh_for_ms", "priorityFreshForMs"),
            arrayOf("priority_decay_per_hour", "priorityDecayPerHour"),
            arrayOf("priority_reason", "priorityReason"),
            arrayOf("feedback_key", "feedbackKey", "priority_feedback_key", "priorityFeedbackKey"),
            arrayOf("metric_scale", "metricScale"),
            arrayOf("accent_color", "accentColor"),
            arrayOf("background_color", "backgroundColor"),
            arrayOf("watchface_lines", "watch_face_lines", "watchFaceLines")
        )
        private val WATCHFACE_CONTAINER_ALIAS_GROUP = arrayOf("watchface", "watch_face", "watchFace")
        private val WATCHFACE_LINE_ALIAS_GROUP = arrayOf(
            "watchface_lines",
            "watch_face_lines",
            "watchFaceLines"
        )
        private val WATCHFACE_NESTED_LINE_ALIAS_GROUP = arrayOf(
            "lines",
            "watchface_lines",
            "watch_face_lines",
            "watchFaceLines"
        )
        private val ITEM_ALIAS_GROUPS = listOf(arrayOf("due_at_ms", "dueAtMs"))
        private val DIRECTIVE_ALIAS_GROUPS = listOf(
            arrayOf("cadence_minutes", "cadenceMinutes"),
            arrayOf("expires_at_ms", "expiresAtMs"),
            arrayOf("required_signals", "requiredSignals"),
            arrayOf("feedback_key", "feedbackKey", "priority_feedback_key", "priorityFeedbackKey")
        )

        private fun JSONObject.validateAliasConflicts(label: String, aliasGroups: List<Array<String>>) {
            aliasGroups.forEach { aliases -> requireSingleAlias(label, aliases) }
        }

        private fun JSONObject.validateWatchFaceAliasConflicts(label: String) {
            requireSingleAlias(label, WATCHFACE_CONTAINER_ALIAS_GROUP)
            WATCHFACE_CONTAINER_ALIAS_GROUP.forEach { name ->
                (opt(name) as? JSONObject)
                    ?.requireSingleAlias("$label.$name", WATCHFACE_NESTED_LINE_ALIAS_GROUP)
            }
        }

        private fun JSONObject.validateItemAliasConflicts() {
            val items = optJSONArray("items")
            if (items != null) {
                for (i in 0 until items.length()) {
                    val item = items.opt(i) as? JSONObject ?: continue
                    ITEM_ALIAS_GROUPS.forEach { aliases ->
                        item.requireSingleAlias("items[$i]", aliases)
                    }
                }
            }
            val directives = optJSONArray("standing_directives") ?: optJSONArray("standingDirectives")
            if (directives != null) {
                for (index in 0 until directives.length()) {
                    val directive = directives.opt(index) as? JSONObject ?: continue
                    DIRECTIVE_ALIAS_GROUPS.forEach { aliases ->
                        directive.requireSingleAlias("standing_directives[$index]", aliases)
                    }
                }
            }
        }

        private fun JSONObject.validatePayloadStructure() {
            requireObjectIfPresent("dynamic_face", "payload.dynamic_face")
            requireObjectIfPresent("dynamicFace", "payload.dynamicFace")
            requireArrayIfPresent("items", "payload.items")
            requireArrayIfPresent("standing_directives", "payload.standing_directives")
            requireArrayIfPresent("standingDirectives", "payload.standingDirectives")
            validateItemsStructure()
            validateStandingDirectivesStructure()
            validateWatchFaceLineStructure("payload")
            optJSONObject("dynamic_face")?.validateDynamicPayloadStructure()
            optJSONObject("dynamicFace")?.validateDynamicPayloadStructure()
        }

        private fun JSONObject.requireObjectIfPresent(name: String, label: String) {
            if (!has(name) || isNull(name)) return
            require(opt(name) is JSONObject) { "$label must be a JSON object" }
        }

        private fun JSONObject.requireArrayIfPresent(name: String, label: String) {
            if (!has(name) || isNull(name)) return
            require(opt(name) is JSONArray) { "$label must be a JSON array" }
        }

        private fun JSONObject.validateItemsStructure() {
            val items = optJSONArray("items") ?: return
            for (index in 0 until items.length()) {
                when (val item = items.opt(index)) {
                    is String -> require(item.trim().isNotEmpty()) {
                        "items[$index] string must not be blank"
                    }
                    is JSONObject -> require(item.optCleanString("text") != null) {
                        "items[$index].text must not be blank"
                    }
                    else -> require(false) {
                        "items[$index] must be a string or JSON object"
                    }
                }
            }
        }

        private fun JSONObject.validateStandingDirectivesStructure() {
            val directives = optJSONArray("standing_directives") ?: optJSONArray("standingDirectives") ?: return
            for (index in 0 until directives.length()) {
                val directive = directives.opt(index)
                require(directive is JSONObject) {
                    "standing_directives[$index] must be a JSON object"
                }
                require(directive.optCleanString("name") != null) {
                    "standing_directives[$index].name must not be blank"
                }
                require(directive.optCleanString("objective") != null) {
                    "standing_directives[$index].objective must not be blank"
                }
                directive.validatePriorityField("standing_directives[$index]", "priority")
                directive.validateNonNegativeIntegerAlias(
                    label = "standing_directives[$index]",
                    aliases = arrayOf("cadence_minutes", "cadenceMinutes")
                )
                directive.validateNonNegativeIntegerAlias(
                    label = "standing_directives[$index]",
                    aliases = arrayOf("expires_at_ms", "expiresAtMs")
                )
                directive.validateRequiredSignalsStructure(index)
            }
        }

        private fun JSONObject.validateRequiredSignalsStructure(index: Int) {
            val name = firstPresentName("required_signals", "requiredSignals") ?: return
            require(opt(name) is JSONArray) {
                "standing_directives[$index].$name must be a JSON array"
            }
            val signals = optJSONArray(name) ?: return
            for (signalIndex in 0 until signals.length()) {
                require(signals.opt(signalIndex) is String && signals.optString(signalIndex).trim().isNotEmpty()) {
                    "standing_directives[$index].$name[$signalIndex] must be a non-blank string"
                }
            }
        }

        private fun JSONObject.validateDynamicPayloadStructure() {
            validateWatchFaceLineStructure("dynamic_face")
            validateEvidenceStructure("dynamic_face")
        }

        private fun JSONObject.validateWatchFaceLineStructure(label: String) {
            WATCHFACE_LINE_ALIAS_GROUP.forEach { name ->
                if (has(name) && !isNull(name)) {
                    validateLineValue(opt(name), "$label.$name")
                }
            }
            WATCHFACE_CONTAINER_ALIAS_GROUP.forEach { name ->
                if (!has(name) || isNull(name)) return@forEach
                when (val value = opt(name)) {
                    is String -> Unit
                    is JSONArray -> value.validateLineEntries("$label.$name")
                    is JSONObject -> {
                        WATCHFACE_NESTED_LINE_ALIAS_GROUP.forEach { nestedName ->
                            if (value.has(nestedName) && !value.isNull(nestedName)) {
                                validateLineValue(value.opt(nestedName), "$label.$name.$nestedName")
                            }
                        }
                    }
                    else -> require(false) {
                        "$label.$name must be a string, JSON array, or JSON object"
                    }
                }
            }
        }

        private fun JSONObject.validateEvidenceStructure(label: String) {
            if (!has("evidence") || isNull("evidence")) return
            when (val value = opt("evidence")) {
                is String -> Unit
                is JSONArray -> value.validateLineEntries("$label.evidence")
                else -> require(false) { "$label.evidence must be a string or JSON array" }
            }
        }

        private fun validateLineValue(value: Any?, label: String) {
            when (value) {
                is String -> Unit
                is JSONArray -> value.validateLineEntries(label)
                else -> require(false) { "$label must be a string or JSON array" }
            }
        }

        private fun JSONArray.validateLineEntries(label: String) {
            for (index in 0 until length()) {
                when (val entry = opt(index)) {
                    is String -> Unit
                    is JSONObject -> require(entry.optCleanString("text") != null) {
                        "$label[$index].text must not be blank"
                    }
                    else -> require(false) {
                        "$label[$index] must be a string or JSON object"
                    }
                }
            }
        }

        private fun JSONObject.validateRootNumericFields() {
            validateNonNegativeIntegerAlias("payload", arrayOf("updated_at_ms", "updatedAtMs"))
            validateNonNegativeIntegerAlias("payload", arrayOf("expires_at_ms", "expiresAtMs"))
            validateNonNegativeIntegerAlias("payload", arrayOf("payload_schema_version", "payloadSchemaVersion"))
            validateNonNegativeIntegerAlias("payload", arrayOf("decision_epoch_ms", "decisionEpochMs"))
            validateNonNegativeIntegerAlias("payload", arrayOf("priority_fresh_for_ms", "priorityFreshForMs"))
            validateFiniteNumberAlias(
                label = "payload",
                aliases = arrayOf("priority_decay_per_hour", "priorityDecayPerHour"),
                nonNegative = true
            )
            validateNonNegativeIntegerAlias("payload", arrayOf("cycling_zone_2_low_bpm", "cyclingZone2LowBpm"))
            validateNonNegativeIntegerAlias("payload", arrayOf("cycling_zone_2_high_bpm", "cyclingZone2HighBpm"))
            validateCyclingZoneTarget()
        }

        private fun JSONObject.validateControlPlaneFields() {
            validateExpectedStringAlias(
                aliases = arrayOf("decision_authority", "decisionAuthority"),
                expected = DECISION_AUTHORITY_AGENT
            )
            validateExpectedStringAlias(
                aliases = arrayOf("watch_role", "watchRole"),
                expected = WATCH_ROLE_EXECUTOR_ONLY
            )
            validateExpectedStringAlias(
                aliases = arrayOf("control_plane", "controlPlane"),
                expected = CONTROL_PLANE_DRIVE
            )
            validateExpectedStringAlias(
                aliases = arrayOf("executor_boundary", "executorBoundary"),
                expected = EXECUTOR_BOUNDARY_AGENT_WITH_JIT_OVERLAY
            )
        }

        private fun JSONObject.validateExpectedStringAlias(aliases: Array<String>, expected: String) {
            val name = aliases.firstOrNull { has(it) && !isNull(it) } ?: return
            require(optCleanString(name) == expected) {
                "payload.$name must be $expected"
            }
        }

        private fun JSONObject.validateItemNumericFields() {
            val items = optJSONArray("items") ?: return
            for (index in 0 until items.length()) {
                val item = items.opt(index) as? JSONObject ?: continue
                item.validateNonNegativeIntegerAlias(
                    label = "items[$index]",
                    aliases = arrayOf("due_at_ms", "dueAtMs")
                )
            }
        }

        private fun JSONObject.validateDynamicNumericFields() {
            validatePriorityField("dynamic_face", "priority")
            validateNonNegativeIntegerAlias("dynamic_face", arrayOf("starts_at_ms", "startsAtMs"))
            validateNonNegativeIntegerAlias("dynamic_face", arrayOf("expires_at_ms", "expiresAtMs"))
            validateNonNegativeIntegerAlias("dynamic_face", arrayOf("priority_fresh_for_ms", "priorityFreshForMs"))
            validateFiniteNumberAlias(
                label = "dynamic_face",
                aliases = arrayOf("priority_decay_per_hour", "priorityDecayPerHour"),
                nonNegative = true
            )
            validateFiniteNumberAlias(
                label = "dynamic_face",
                aliases = arrayOf("metric_scale", "metricScale"),
                nonNegative = false
            )
        }

        private fun JSONObject.requireSingleAlias(label: String, aliases: Array<String>) {
            val present = aliases.filter { has(it) && !isNull(it) }
            require(present.size <= 1) {
                "$label must use only one of ${aliases.joinToString(", ")}; " +
                    "found ${present.joinToString(", ")}"
            }
        }

        private fun JSONObject.validatePriorityField(label: String, name: String) {
            if (!has(name) || isNull(name)) return
            val value = opt(name)
            require(DynamicFacePriority.isValidCompanionPriorityValue(value)) {
                "$label.$name must be ${DynamicFacePriority.priorityHelp()}; got ${value.toJsonDebugValue()}"
            }
        }

        private fun JSONObject.validateNonNegativeIntegerAlias(label: String, aliases: Array<String>) {
            val name = aliases.firstOrNull { has(it) && !isNull(it) } ?: return
            require(parseNonNegativeLongValue(opt(name)) != null) {
                "$label.$name must be a non-negative integer"
            }
        }

        private fun JSONObject.validateFiniteNumberAlias(
            label: String,
            aliases: Array<String>,
            nonNegative: Boolean
        ) {
            val name = aliases.firstOrNull { has(it) && !isNull(it) } ?: return
            val value = parseFiniteDoubleValue(opt(name))
            val valid = value != null && (!nonNegative || value >= 0.0)
            require(valid) {
                if (nonNegative) {
                    "$label.$name must be a non-negative finite number"
                } else {
                    "$label.$name must be a finite number"
                }
            }
        }

        private fun JSONObject.optCleanString(name: String): String? =
            optString(name, "").trim().ifEmpty { null }

        private fun JSONObject.optNullableLong(name: String): Long? {
            if (!has(name) || isNull(name)) return null
            val value = optDouble(name, Double.NaN).takeIf { it.isFinite() && it >= 0.0 } ?: return null
            val longValue = value.toLong()
            return longValue.takeIf { value == it.toDouble() }
        }

        private fun JSONObject.optNullableDouble(name: String): Double? =
            if (has(name) && !isNull(name)) optDouble(name, Double.NaN).takeIf { it.isFinite() } else null

        private fun JSONObject.optNullableInt(name: String): Int? =
            optNullableLong(name)
                ?.takeIf { it <= Int.MAX_VALUE }
                ?.toInt()

        private fun JSONObject.optCyclingZoneTarget(): CyclingZoneTarget? {
            val lowName = firstPresentName("cycling_zone_2_low_bpm", "cyclingZone2LowBpm")
            val highName = firstPresentName("cycling_zone_2_high_bpm", "cyclingZone2HighBpm")
            if (lowName == null && highName == null) return null
            return CyclingZoneTarget.fromBpm(
                lowBpm = lowName?.let { name -> optNullableInt(name) },
                highBpm = highName?.let { name -> optNullableInt(name) }
            )
        }

        private fun JSONObject.validateCyclingZoneTarget() {
            val lowName = firstPresentName("cycling_zone_2_low_bpm", "cyclingZone2LowBpm")
            val highName = firstPresentName("cycling_zone_2_high_bpm", "cyclingZone2HighBpm")
            if (lowName == null && highName == null) return
            require(lowName != null && highName != null) {
                "payload cycling Zone 2 target requires both cycling_zone_2_low_bpm and cycling_zone_2_high_bpm"
            }
            val lowBpm = optNullableInt(lowName)
            val highBpm = optNullableInt(highName)
            require(lowBpm != null && highBpm != null && CyclingZoneTarget.isValid(lowBpm, highBpm)) {
                "payload cycling Zone 2 target must use BPM in ${CyclingZoneTarget.MIN_BPM}.." +
                    "${CyclingZoneTarget.MAX_BPM} with high at least ${CyclingZoneTarget.MIN_WIDTH_BPM} bpm above low"
            }
        }

        private fun JSONObject.firstPresentName(vararg names: String): String? =
            names.firstOrNull { has(it) && !isNull(it) }

        private fun parseNonNegativeLongValue(value: Any?): Long? {
            return when (value) {
                is Byte, is Short, is Int, is Long -> (value as Number).toLong().takeIf { it >= 0L }
                is Number -> {
                    val number = value.toDouble()
                    number
                        .takeIf { it.isFinite() && it >= 0.0 && it <= Long.MAX_VALUE.toDouble() }
                        ?.takeIf { it % 1.0 == 0.0 }
                        ?.toLong()
                }
                is String -> value.trim()
                    .takeIf { NON_NEGATIVE_INTEGER.matches(it) }
                    ?.toLongOrNull()
                else -> null
            }
        }

        private fun parseFiniteDoubleValue(value: Any?): Double? {
            return when (value) {
                is Number -> value.toDouble().takeIf { it.isFinite() }
                is String -> value.trim().toDoubleOrNull()?.takeIf { it.isFinite() }
                else -> null
            }
        }

        private fun Any?.toJsonDebugValue(): String {
            return when (this) {
                is String -> "\"$this\""
                else -> toString()
            }
        }

        private fun JSONArray?.toItems(): List<AgentFaceItem> {
            if (this == null) return emptyList()
            val result = mutableListOf<AgentFaceItem>()
            for (i in 0 until length()) {
                when (val entry = opt(i)) {
                    is String -> entry.trim().takeIf { it.isNotEmpty() }?.let { text ->
                        result += AgentFaceItem(text = text)
                    }
                    is JSONObject -> {
                        val text = entry.optCleanString("text") ?: continue
                        result += AgentFaceItem(
                            text = text,
                            kind = entry.optCleanString("kind") ?: "note",
                            dueAtMs = entry.optNullableLong("due_at_ms") ?: entry.optNullableLong("dueAtMs")
                        )
                    }
                }
            }
            return result
        }

        private fun JSONArray?.toStandingDirectives(): List<AgentStandingDirective> {
            if (this == null) return emptyList()
            val result = mutableListOf<AgentStandingDirective>()
            for (index in 0 until length()) {
                val entry = opt(index) as? JSONObject ?: continue
                val name = entry.optCleanString("name") ?: continue
                val objective = entry.optCleanString("objective") ?: continue
                result += AgentStandingDirective(
                    name = name,
                    objective = objective,
                    priority = entry.optPriority("priority") ?: DynamicFacePriority.DEFAULT_AGENT_PRIORITY,
                    cadenceMinutes = entry.optNullableInt("cadence_minutes")
                        ?: entry.optNullableInt("cadenceMinutes"),
                    expiresAtMs = entry.optNullableLong("expires_at_ms")
                        ?: entry.optNullableLong("expiresAtMs"),
                    requiredSignals = entry.optRequiredSignals(),
                    feedbackKey = entry.optCleanString("feedback_key")
                        ?: entry.optCleanString("feedbackKey")
                        ?: entry.optCleanString("priority_feedback_key")
                        ?: entry.optCleanString("priorityFeedbackKey")
                )
            }
            return result
        }

        private fun JSONObject.optRequiredSignals(): List<String> {
            val name = firstPresentName("required_signals", "requiredSignals") ?: return emptyList()
            val values = optJSONArray(name) ?: return emptyList()
            return buildList {
                for (index in 0 until values.length()) {
                    values.optString(index, "").trim().takeIf { it.isNotEmpty() }?.let(::add)
                }
            }
        }

        private fun JSONObject.optTextLines(vararg names: String): List<String> {
            for (name in names) {
                if (!has(name) || isNull(name)) continue
                val lines = when (val value = opt(name)) {
                    is JSONArray -> value.toTextLines()
                    is JSONObject -> value.optCleanString("text").toTextLines()
                    is String -> value.toTextLines()
                    else -> emptyList()
                }
                if (lines.isNotEmpty()) return lines
            }
            return emptyList()
        }

        private fun JSONObject.optWatchFaceLines(): List<String> {
            val direct = optTextLines("watchface_lines", "watch_face_lines", "watchFaceLines")
            if (direct.isNotEmpty()) return direct

            for (name in listOf("watchface", "watch_face", "watchFace")) {
                if (!has(name) || isNull(name)) continue
                when (val value = opt(name)) {
                    is JSONArray -> return value.toTextLines()
                    is JSONObject -> {
                        val explicit = value.optTextLines(
                            "lines",
                            "watchface_lines",
                            "watch_face_lines",
                            "watchFaceLines"
                        )
                        if (explicit.isNotEmpty()) return explicit

                        val derived = buildList {
                            (value.optCleanString("headline") ?: value.optCleanString("title"))
                                ?.let(::add)
                            addAll(value.optTextLines("message", "body", "text"))
                        }
                        if (derived.isNotEmpty()) return derived
                    }
                    is String -> return value.toTextLines()
                }
            }
            return emptyList()
        }

        private fun JSONArray.toTextLines(): List<String> {
            val result = mutableListOf<String>()
            for (i in 0 until length()) {
                when (val value = opt(i)) {
                    is String -> result += value.toTextLines()
                    is JSONObject -> result += value.optCleanString("text").toTextLines()
                }
            }
            return result
        }

        private fun String?.toTextLines(): List<String> =
            this
                ?.lineSequence()
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.toList()
                ?: emptyList()

        private fun JSONObject?.toDynamicContext(): AgentFaceDynamicContext? {
            if (this == null) return null
            validateAliasConflicts("dynamic_face", DYNAMIC_ALIAS_GROUPS)
            validateWatchFaceAliasConflicts("dynamic_face")
            validateDynamicNumericFields()
            val mode = optCleanString("mode")
                ?: optCleanString("scenario")
                ?: optCleanString("type")
                ?: "context"
            val largeText = optCleanString("large_text") ?: optCleanString("largeText")
            val headline = optCleanString("headline") ?: optCleanString("title")
            val message = optCleanString("message") ?: optCleanString("body")
            return AgentFaceDynamicContext(
                mode = mode,
                largeText = largeText,
                headline = headline,
                message = message,
                priority = optPriority("priority") ?: DynamicFacePriority.DEFAULT_AGENT_PRIORITY,
                takeover = optCompanionBoolean("takeover", true),
                minimal = optCompanionBoolean("minimal", false),
                metricScale = optNullableDouble("metric_scale")?.toFloat()
                    ?: optNullableDouble("metricScale")?.toFloat(),
                accentColor = optCleanString("accent_color") ?: optCleanString("accentColor"),
                backgroundColor = optCleanString("background_color") ?: optCleanString("backgroundColor"),
                startsAtMs = optNullableLong("starts_at_ms") ?: optNullableLong("startsAtMs"),
                expiresAtMs = optNullableLong("expires_at_ms") ?: optNullableLong("expiresAtMs"),
                priorityFreshForMs = optNullableLong("priority_fresh_for_ms")
                    ?: optNullableLong("priorityFreshForMs"),
                priorityDecayPerHour = optNullableDouble("priority_decay_per_hour")
                    ?.takeIf { it >= 0.0 }
                    ?: optNullableDouble("priorityDecayPerHour")?.takeIf { it >= 0.0 },
                priorityReason = optCleanString("priority_reason") ?: optCleanString("priorityReason"),
                feedbackKey = optCleanString("feedback_key")
                    ?: optCleanString("feedbackKey")
                    ?: optCleanString("priority_feedback_key")
                    ?: optCleanString("priorityFeedbackKey"),
                evidence = optEvidenceLines(),
                watchFaceLines = optWatchFaceLines()
            )
        }

        private fun JSONObject.optPriority(name: String): Int? {
            if (!has(name) || isNull(name)) return null
            return when (val value = opt(name)) {
                is Number -> DynamicFacePriority.parseCompanionPriority(value)
                is String -> DynamicFacePriority.parseCompanionPriority(value)
                else -> null
            }
        }

        private fun JSONObject.optCompanionBoolean(name: String, defaultValue: Boolean): Boolean {
            if (!has(name) || isNull(name)) return defaultValue
            return when (val value = opt(name)) {
                is Boolean -> value
                is String -> when (value.trim().lowercase()) {
                    "true", "1", "yes", "on" -> true
                    "false", "0", "no", "off" -> false
                    else -> throw IllegalArgumentException(
                        "dynamic_face.$name must be a boolean or one of true/false/1/0/yes/no/on/off"
                    )
                }
                else -> throw IllegalArgumentException(
                    "dynamic_face.$name must be a boolean or one of true/false/1/0/yes/no/on/off"
                )
            }
        }

        private fun JSONObject.optEvidenceLines(): List<String> =
            when (val value = opt("evidence")) {
                is JSONArray -> value.toEvidence()
                is String -> value.toTextLines()
                else -> emptyList()
            }

        private fun JSONArray?.toEvidence(): List<String> {
            if (this == null) return emptyList()
            val result = mutableListOf<String>()
            for (i in 0 until length()) {
                when (val value = opt(i)) {
                    is String -> value.trim().takeIf { it.isNotEmpty() }?.let { result += it }
                    is JSONObject -> value.optCleanString("text")?.let { result += it }
                }
            }
            return result
        }

        private val NON_NEGATIVE_INTEGER = Regex("\\d+")
        private val PAYLOAD_FINGERPRINT = Regex("[0-9a-f]{64}")
        private val FINGERPRINT_KEYS = setOf("payload_fingerprint", "payloadFingerprint")
        private const val UTF8_BOM = "\uFEFF"
        private const val MARKDOWN_FENCE = "```"
        private const val MAX_NORMALIZATION_DEPTH = 2
        private const val MAX_INVALID_JSON_PREVIEW_CHARS = 80

        private fun payloadFingerprintFor(json: JSONObject): String =
            sha256Hex(canonicalJson(json))

        private fun canonicalJson(value: Any?): String {
            return when (value) {
                null, JSONObject.NULL -> "null"
                is JSONObject -> {
                    val keys = mutableListOf<String>()
                    val iterator = value.keys()
                    while (iterator.hasNext()) {
                        val key = iterator.next()
                        if (key !in FINGERPRINT_KEYS) keys += key
                    }
                    keys
                        .sorted()
                        .joinToString(prefix = "{", postfix = "}", separator = ",") { key ->
                            quoteCanonicalString(key) + ":" + canonicalJson(value.opt(key))
                        }
                }
                is JSONArray -> {
                    val entries = (0 until value.length()).map { index -> canonicalJson(value.opt(index)) }
                    entries.joinToString(prefix = "[", postfix = "]", separator = ",")
                }
                is String -> quoteCanonicalString(value)
                is Boolean -> value.toString()
                is Number -> value.toString()
                else -> quoteCanonicalString(value.toString())
            }
        }

        private fun quoteCanonicalString(value: String): String {
            val builder = StringBuilder(value.length + 2)
            builder.append('"')
            value.forEach { char ->
                when (char) {
                    '"' -> builder.append("\\\"")
                    '\\' -> builder.append("\\\\")
                    '/' -> builder.append("\\/")
                    '\b' -> builder.append("\\b")
                    '\t' -> builder.append("\\t")
                    '\n' -> builder.append("\\n")
                    '\u000C' -> builder.append("\\f")
                    '\r' -> builder.append("\\r")
                    else -> {
                        val code = char.code
                        if (code < 0x20 || code in 0x80 until 0xA0 || code in 0x2000 until 0x2100) {
                            builder.append("\\u").append(code.toString(16).padStart(4, '0'))
                        } else {
                            builder.append(char)
                        }
                    }
                }
            }
            builder.append('"')
            return builder.toString()
        }

        private fun sha256Hex(value: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { byte -> "%02x".format(byte.toInt() and 0xff) }
        }
    }
}
