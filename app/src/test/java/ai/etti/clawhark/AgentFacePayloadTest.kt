package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AgentFacePayloadTest {
    @Test
    fun parsesPayloadWithItems() {
        val payload = AgentFacePayload.fromJson(
            """
            {
              "updated_at_ms": 1000,
              "expires_at_ms": 5000,
              "headline": "Slow down",
              "message": "Say the standard first.",
              "mode": "mindful",
              "priority": "high",
              "priority_reason": "Morning planning prompt",
              "feedback_key": "morning-plan-2026-05-22",
              "priority_fresh_for_ms": 1800000,
              "priority_decay_per_hour": 8,
              "theme": "blueprint",
              "background_color": "#020A12",
              "accent_color": "#9FD6FF",
              "background_image": "agent_face_background.png",
              "items": [
                {"kind": "reminder", "text": "Reply before lunch", "due_at_ms": 3000},
                {"text": "One clear next step"}
              ]
            }
            """.trimIndent()
        )

        assertEquals("Slow down", payload.headline)
        assertEquals("Say the standard first.", payload.message)
        assertEquals("mindful", payload.mode)
        assertEquals("high", payload.priority)
        assertEquals("Morning planning prompt", payload.priorityReason)
        assertEquals("morning-plan-2026-05-22", payload.feedbackKey)
        assertEquals(1_800_000L, payload.priorityFreshForMs)
        assertEquals(8.0, payload.priorityDecayPerHour!!, 0.001)
        assertEquals("blueprint", payload.theme)
        assertEquals("#020A12", payload.backgroundColor)
        assertEquals("#9FD6FF", payload.accentColor)
        assertEquals("agent_face_background.png", payload.backgroundImage)
        assertEquals(AgentFacePayload.UPDATED_AT_SOURCE_PAYLOAD, payload.updatedAtSource)
        assertTrue(payload.driveBacked)
        assertEquals(2, payload.items.size)
        assertEquals("reminder: Reply before lunch", payload.displayItems().first())
        assertFalse(payload.isExpired(4000))
        assertTrue(payload.isExpired(6000))
    }

    @Test
    fun parsesVerifiedAgentControlPlaneEnvelope() {
        val base = JSONObject()
            .put("decision_authority", "Agent")
            .put("watch_role", "executor_only")
            .put("control_plane", "Drive")
            .put("executor_boundary", "execute_agent_with_jit_overlay_and_safety_feedback")
            .put("payload_schema_version", 1)
            .put("decision_id", "agent-1000-focus")
            .put("decision_epoch_ms", 1000)
            .put("updated_at_ms", 1000)
            .put("expires_at_ms", 2000)
            .put("headline", "Focus")
            .put("message", "Next concrete action.")
            .put("priority", "normal")
            .put("priority_reason", "Agent selected the next prompt")
            .put("feedback_key", "focus-next")
            .put("watchface_lines", JSONArray(listOf("Focus", "Next action", "Start now")))
        val fingerprint = AgentFacePayload.payloadFingerprintForJson(base.toString())
        val payload = AgentFacePayload.fromJson(base.put("payload_fingerprint", fingerprint).toString())

        assertTrue(payload.controlPlaneVerified())
        assertEquals(1, payload.payloadSchemaVersion)
        assertEquals("agent-1000-focus", payload.decisionId)
        assertEquals(1000L, payload.decisionEpochMs)
        assertEquals(fingerprint, payload.payloadFingerprint)
        assertEquals(fingerprint, payload.computedPayloadFingerprint)
        assertTrue(payload.payloadFingerprintVerified)
    }

    @Test
    fun parsesAgentPayloadFromMarkdownJsonFence() {
        val raw = signedControlPayload()

        val payload = AgentFacePayload.fromJson(
            """
            Agent decision:
            ```json
            $raw
            ```
            """.trimIndent()
        )

        assertTrue(payload.controlPlaneVerified())
        assertEquals("agent-1000-focus", payload.decisionId)
        assertEquals(raw, AgentFacePayload.normalizedJsonObjectText("```json\n$raw\n```"))
    }

    @Test
    fun parsesAgentPayloadFromDoubleEncodedJsonString() {
        val raw = signedControlPayload()

        val payload = AgentFacePayload.fromJson(JSONObject.quote(raw))

        assertTrue(payload.controlPlaneVerified())
        assertEquals("agent-1000-focus", payload.decisionId)
    }

    @Test
    fun rejectsBareInvalidTextWithoutTreatingItAsJsonString() {
        assertInvalidPayload(
            "agent_face.json must be a JSON object",
            "Invalid json"
        )
    }

    @Test
    fun rejectsContradictoryControlPlaneOrFingerprint() {
        val base = JSONObject()
            .put("decision_authority", "Agent")
            .put("watch_role", "executor_only")
            .put("control_plane", "Drive")
            .put("executor_boundary", "execute_agent_with_jit_overlay_and_safety_feedback")
            .put("payload_schema_version", 1)
            .put("decision_id", "agent-1000-focus")
            .put("decision_epoch_ms", 1000)
            .put("updated_at_ms", 1000)
            .put("expires_at_ms", 2000)
            .put("watchface_lines", JSONArray(listOf("Focus", "Next action", "Start now")))

        assertInvalidPayload(
            "payload.decision_authority must be Agent",
            JSONObject(base.toString()).put("decision_authority", "local_app").toString()
        )
        assertInvalidPayload(
            "payload.payload_fingerprint must match the canonical payload fingerprint",
            JSONObject(base.toString())
                .put("payload_fingerprint", "0".repeat(64))
                .toString()
        )
    }

    @Test
    fun verifiedAgentPayloadRequiresExactWatchfaceLinesForVisibleCenter() {
        val base = JSONObject()
            .put("decision_authority", "Agent")
            .put("watch_role", "executor_only")
            .put("control_plane", "Drive")
            .put("executor_boundary", "execute_agent_with_jit_overlay_and_safety_feedback")
            .put("payload_schema_version", 1)
            .put("decision_id", "agent-1000-derived")
            .put("decision_epoch_ms", 1000)
            .put("updated_at_ms", 1000)
            .put("expires_at_ms", 2000)
            .put("headline", "Focus")
            .put("message", "Derived copy should not become an exact Agent center.")
            .put("items", JSONArray().put("Start now"))
        val verified = AgentFacePayload.fromJson(
            base.put("payload_fingerprint", AgentFacePayload.payloadFingerprintForJson(base.toString()))
                .toString()
        )
        val legacy = AgentFacePayload.fromJson(
            """
            {
              "headline": "Focus",
              "message": "Derived copy can support old payloads.",
              "items": ["Start now"]
            }
            """.trimIndent()
        )

        assertTrue(verified.controlPlaneVerified())
        assertTrue(AgentFaceVisibleLines.driveContentLines(verified).isEmpty())
        assertTrue(AgentFaceVisibleLines.driveContentLines(legacy).size >= AgentFaceVisibleLines.MIN_LINES)
    }

    @Test
    fun lastKnownDriveLinesKeepExpiredAgentCopyAvailableForWatchface() {
        val payload = AgentFacePayload(
            headline = "Expired root",
            message = "Audit should report expiration without replacing the face.",
            updatedAtMs = 1_000L,
            expiresAtMs = 2_000L,
            watchFaceLines = listOf("Expired root", "Still Agent", "No ops copy"),
            driveBacked = true
        )

        assertTrue(AgentFaceVisibleLines.normalDriveLines(payload, nowMs = 3_000L).isEmpty())
        assertEquals(
            listOf("Expired root", "Still Agent", "No ops copy"),
            AgentFaceVisibleLines.lastKnownDriveLines(payload)
        )
    }

    @Test
    fun lastKnownDriveLinesCanUseDynamicContextLinesWhenRootLinesAreEmpty() {
        val payload = AgentFacePayload(
            headline = "Hidden root",
            message = "The dynamic context owns this face.",
            decisionAuthority = AgentFacePayload.DECISION_AUTHORITY_AGENT,
            watchRole = AgentFacePayload.WATCH_ROLE_EXECUTOR_ONLY,
            controlPlane = AgentFacePayload.CONTROL_PLANE_DRIVE,
            executorBoundary = AgentFacePayload.EXECUTOR_BOUNDARY_AGENT_WITH_JIT_OVERLAY,
            dynamicContext = AgentFaceDynamicContext(
                mode = "focus",
                watchFaceLines = listOf("FOCUS", "Do the next thing", "Report back")
            ),
            driveBacked = true
        )

        assertEquals(
            listOf("FOCUS", "Do the next thing", "Report back"),
            AgentFaceVisibleLines.lastKnownDriveLines(payload)
        )
    }

    @Test
    fun parsesRootPriorityFreshnessAliases() {
        val payload = AgentFacePayload.fromJson(
            """
            {
              "priorityFreshForMs": 60000,
              "priorityDecayPerHour": 30
            }
            """.trimIndent()
        )

        assertEquals(60_000L, payload.priorityFreshForMs)
        assertEquals(30.0, payload.priorityDecayPerHour!!, 0.001)
    }

    @Test
    fun parsesCyclingZoneTwoTargetAliases() {
        val payload = AgentFacePayload.fromJson(
            """
            {
              "cycling_zone_2_low_bpm": 125,
              "cyclingZone2HighBpm": 145,
              "standing_directives": [
                {
                  "name": "cycling_zone_2",
                  "objective": "Coach Zone 2 only when cycling evidence is fresh.",
                  "priority": "urgent",
                  "cadence_minutes": 30,
                  "required_signals": [
                    "accepted_heart_rate",
                    "trusted_cycling_context",
                    "zone2_overlay_feedback"
                  ],
                  "feedback_key": "directive-cycling-zone-2"
                }
              ]
            }
            """.trimIndent()
        )

        assertEquals(CyclingZoneTarget(lowBpm = 125, highBpm = 145), payload.cyclingZoneTarget)
        assertEquals(1, payload.standingDirectives.size)
        val directive = payload.standingDirectives.single()
        assertEquals("cycling_zone_2", directive.name)
        assertEquals("Coach Zone 2 only when cycling evidence is fresh.", directive.objective)
        assertEquals(90, directive.priority)
        assertEquals(30, directive.cadenceMinutes)
        assertEquals(
            listOf("accepted_heart_rate", "trusted_cycling_context", "zone2_overlay_feedback"),
            directive.requiredSignals
        )
        assertEquals("directive-cycling-zone-2", directive.feedbackKey)
    }

    @Test
    fun missingCyclingZoneTwoTargetUsesDefaultOutsidePayload() {
        val payload = AgentFacePayload.fromJson("""{"headline":"Focus"}""")

        assertNull(payload.cyclingZoneTarget)
    }

    @Test
    fun rejectsIncompleteOrInvalidCyclingZoneTwoTarget() {
        assertInvalidPayload(
            "payload cycling Zone 2 target requires both cycling_zone_2_low_bpm and cycling_zone_2_high_bpm",
            """{"cycling_zone_2_low_bpm": 125}"""
        )
        assertInvalidPayload(
            "payload cycling Zone 2 target must use BPM in 80..220 with high at least 5 bpm above low",
            """
            {
              "cycling_zone_2_low_bpm": 125,
              "cycling_zone_2_high_bpm": 128
            }
            """.trimIndent()
        )
    }

    @Test
    fun rejectsMalformedStandingDirectives() {
        assertInvalidPayload(
            "payload must use only one of standing_directives, standingDirectives",
            """
            {
              "standing_directives": [],
              "standingDirectives": []
            }
            """.trimIndent()
        )
        assertInvalidPayload(
            "standing_directives[0].name must not be blank",
            """
            {
              "standing_directives": [
                {"objective": "Collect signals.", "priority": 80}
              ]
            }
            """.trimIndent()
        )
        assertInvalidPayload(
            "standing_directives[0].required_signals[1] must be a non-blank string",
            """
            {
              "standing_directives": [
                {
                  "name": "sensor_quality",
                  "objective": "Collect signals.",
                  "required_signals": ["heart_rate", ""]
                }
              ]
            }
            """.trimIndent()
        )
        assertInvalidPayload(
            "standing_directives[0] must use only one of feedback_key, feedbackKey, priority_feedback_key, priorityFeedbackKey",
            """
            {
              "standing_directives": [
                {
                  "name": "drive_control",
                  "objective": "Keep Agent payload integrity proven.",
                  "feedbackKey": "one",
                  "priorityFeedbackKey": "two"
                }
              ]
            }
            """.trimIndent()
        )
    }

    @Test
    fun rejectsMalformedRootPriorityFreshnessOverrides() {
        assertInvalidPayload(
            "payload.priority_fresh_for_ms must be a non-negative integer",
            """
            {
              "priority_fresh_for_ms": -1,
              "priority_decay_per_hour": -5
            }
            """.trimIndent()
        )
    }

    @Test
    fun parsesRootPriorityFeedbackKeyAliases() {
        listOf("feedbackKey", "priority_feedback_key", "priorityFeedbackKey").forEach { field ->
            val payload = AgentFacePayload.fromJson(
                """
                {
                  "priorityReason": "Agent ranked this root prompt",
                  "$field": "root-feedback"
                }
                """.trimIndent()
            )

            assertEquals("Agent ranked this root prompt", payload.priorityReason)
            assertEquals("feedback alias $field", "root-feedback", payload.feedbackKey)
        }
    }

    @Test
    fun rejectsMalformedRootPrioritiesInsteadOfFallingBackToNormal() {
        listOf(
            """{"priority":"later"}""",
            """{"priority":89.9}""",
            """{"priority":false}"""
        ).forEach { raw ->
            assertInvalidPayload("payload.priority must be integer 1-100 or one of", raw)
        }
    }

    @Test
    fun parsesStringItemsAsDriveContent() {
        val payload = AgentFacePayload.fromJson(
            """
            {
              "headline": "Leave in ten",
              "items": [
                "Take umbrella",
                "Next train 07:42"
              ]
            }
            """.trimIndent()
        )

        assertEquals(2, payload.items.size)
        assertEquals(listOf("Take umbrella", "Next train 07:42"), payload.displayItems())
    }

    @Test
    fun parsesExplicitWatchFaceLinesForAgentSurface() {
        val payload = AgentFacePayload.fromJson(
            """
            {
              "headline": "Focus",
              "message": "Use the explicit watchface copy.",
              "watchface_lines": [
                "Leave in ten",
                {"text": "Rain starts near departure"},
                "Take umbrella",
                "Next train 07:42",
                ""
              ]
            }
            """.trimIndent()
        )

        assertEquals(
            listOf(
                "Leave in ten",
                "Rain starts near departure",
                "Take umbrella",
                "Next train 07:42"
            ),
            payload.watchFaceLines
        )
    }

    @Test
    fun supportsWatchFaceLinesAlias() {
        val payload = AgentFacePayload.fromJson(
            """{"headline":"Focus","message":"One thing.","watchFaceLines":["A","B","C"]}"""
        )

        assertEquals(listOf("A", "B", "C"), payload.watchFaceLines)
    }

    @Test
    fun rejectsAmbiguousRootAliases() {
        assertInvalidPayload(
            "payload must use only one of watchface_lines, watch_face_lines, watchFaceLines",
            """
            {
              "watchface_lines": [],
              "watchFaceLines": [
                "Leave in ten",
                "Rain near departure",
                "Take umbrella"
              ]
            }
            """.trimIndent()
        )

        assertInvalidPayload(
            "payload must use only one of priority_fresh_for_ms, priorityFreshForMs",
            """
            {
              "priority_fresh_for_ms": 60000,
              "priorityFreshForMs": 120000
            }
            """.trimIndent()
        )

        assertInvalidPayload(
            "payload must use only one of dynamic_face, dynamicFace",
            """
            {
              "dynamic_face": {"mode": "weather"},
              "dynamicFace": {"mode": "commute"}
            }
            """.trimIndent()
        )
    }

    @Test
    fun supportsNewlineSeparatedWatchFaceLines() {
        val payload = AgentFacePayload.fromJson(
            """
            {
              "watchface_lines": "Leave in ten\nRain near departure\nTake umbrella\nNext train 07:42"
            }
            """.trimIndent()
        )

        assertEquals(
            listOf(
                "Leave in ten",
                "Rain near departure",
                "Take umbrella",
                "Next train 07:42"
            ),
            payload.watchFaceLines
        )
    }

    @Test
    fun supportsNestedWatchFaceLinesForAgentPayloads() {
        val payload = AgentFacePayload.fromJson(
            """
            {
              "headline": "Hidden fallback",
              "message": "Hidden fallback body.",
              "watchface": {
                "lines": [
                  "Leave in ten",
                  {"text": "Rain near departure"},
                  "Take umbrella",
                  "Next train 07:42"
                ]
              }
            }
            """.trimIndent()
        )

        assertEquals(
            listOf("Leave in ten", "Rain near departure", "Take umbrella", "Next train 07:42"),
            payload.watchFaceLines
        )
    }

    @Test
    fun supportsNestedWatchFaceTextForAgentPayloads() {
        val payload = AgentFacePayload.fromJson(
            """
            {
              "watchface": "Leave in ten\nRain near departure\nTake umbrella"
            }
            """.trimIndent()
        )

        assertEquals(
            listOf("Leave in ten", "Rain near departure", "Take umbrella"),
            payload.watchFaceLines
        )
    }

    @Test
    fun missingDriveHeadlineDoesNotInjectLocalPlaceholder() {
        val payload = AgentFacePayload.fromJson("""{"mode":"weather"}""")

        assertEquals("", payload.headline)
        assertEquals("", payload.message)
        assertTrue(payload.driveBacked)
    }

    @Test
    fun supportsTitleAndBodyAliases() {
        val payload = AgentFacePayload.fromJson("""{"title":"Focus","body":"One thing."}""")

        assertEquals("Focus", payload.headline)
        assertEquals("One thing.", payload.message)
        assertEquals("mindful", payload.mode)
        assertEquals("night", payload.theme)
    }

    @Test
    fun supportsCamelCaseColorAliasesAndBackgroundThemeAlias() {
        val payload = AgentFacePayload.fromJson(
            """{"headline":"Focus","message":"One thing.","background":"forest","backgroundColor":"#04100B","accentColor":"#9AE6B4","backgroundImage":"background.jpg"}"""
        )

        assertEquals("forest", payload.theme)
        assertEquals("#04100B", payload.backgroundColor)
        assertEquals("#9AE6B4", payload.accentColor)
        assertEquals("background.jpg", payload.backgroundImage)
    }

    @Test
    fun parsesExplicitDynamicFaceContext() {
        val payload = AgentFacePayload.fromJson(
            """
            {
              "headline": "Bring umbrella",
              "message": "Rain starts near the commute.",
              "dynamic_face": {
                "mode": "weather",
                "large_text": "RAIN",
                "headline": "Rain soon",
                "message": "Take the umbrella before leaving.",
                "priority": 70,
                "priority_fresh_for_ms": 1800000,
                "priority_decay_per_hour": 8,
                "priority_reason": "Rain overlaps commute",
                "feedback_key": "rain-commute-2026-05-22",
                "metric_scale": 1.1,
                "accent_color": "#7EC8FF",
                "background_color": "#03111C",
                "starts_at_ms": 1000,
                "expires_at_ms": 5000,
                "watchface_lines": [
                  "RAIN",
                  "Rain soon",
                  "Take umbrella",
                  "Leave by 07:40"
                ],
                "evidence": [
                  "Rain starts at 08:20",
                  {"text": "Umbrella by door"}
                ]
              }
            }
            """.trimIndent()
        )

        val dynamic = payload.dynamicContext!!
        assertEquals("weather", dynamic.mode)
        assertEquals("RAIN", dynamic.largeText)
        assertEquals("Rain soon", dynamic.headline)
        assertEquals("Take the umbrella before leaving.", dynamic.message)
        assertEquals(70, dynamic.priority)
        assertEquals(1_800_000L, dynamic.priorityFreshForMs)
        assertEquals(8.0, dynamic.priorityDecayPerHour!!, 0.001)
        assertEquals("Rain overlaps commute", dynamic.priorityReason)
        assertEquals("rain-commute-2026-05-22", dynamic.feedbackKey)
        assertEquals(1.1f, dynamic.metricScale!!, 0.001f)
        assertEquals("#7EC8FF", dynamic.accentColor)
        assertEquals("#03111C", dynamic.backgroundColor)
        assertFalse(dynamic.isActive(999L))
        assertTrue(dynamic.isActive(3_000L))
        assertFalse(dynamic.isActive(5_001L))
        assertEquals(listOf("Rain starts at 08:20", "Umbrella by door"), dynamic.evidence)
        assertEquals(
            listOf("RAIN", "Rain soon", "Take umbrella", "Leave by 07:40"),
            dynamic.watchFaceLines
        )
    }

    @Test
    fun clampsExplicitDynamicFacePriorityToOneHundred() {
        val payload = AgentFacePayload.fromJson(
            """
            {
              "headline": "Bring umbrella",
              "dynamic_face": {
                "mode": "weather",
                "large_text": "RAIN",
                "priority": 123
              }
            }
            """.trimIndent()
        )

        assertEquals(AgentFaceDynamicContext.MAX_PRIORITY, payload.dynamicContext!!.priority)
    }

    @Test
    fun parsesDynamicFacePriorityAliases() {
        val aliases = mapOf(
            "debug" to 1,
            "audit" to 1,
            "background" to 10,
            "info" to 10,
            "nice_to_know" to 10,
            "fyi" to 10,
            "low" to 25,
            "soft" to 25,
            "normal" to 50,
            "medium" to 50,
            "high" to 70,
            "important" to 80,
            "urgent" to 90,
            "critical" to 100,
            "emergency" to 100,
            " 80 " to 80
        )

        aliases.forEach { (alias, expected) ->
            val payload = AgentFacePayload.fromJson(
                """
                {
                  "dynamic_face": {
                    "mode": "attention",
                    "priority": "$alias"
                  }
                }
                """.trimIndent()
            )

            assertEquals("priority alias $alias", expected, payload.dynamicContext!!.priority)
        }
    }

    @Test
    fun missingDynamicFacePriorityDefaultsToNormalAgentDefault() {
        val payload = AgentFacePayload.fromJson(
            """
            {
              "dynamic_face": {
                "mode": "attention"
              }
            }
            """.trimIndent()
        )

        assertEquals(50, payload.dynamicContext!!.priority)
        assertEquals(DynamicFacePriority.DEFAULT_AGENT_PRIORITY, payload.dynamicContext!!.priority)
    }

    @Test
    fun rejectsMalformedDynamicFacePrioritiesInsteadOfFallingBackToNormal() {
        listOf(
            """
            {
              "dynamic_face": {
                "mode": "attention",
                "priority": "later"
              }
            }
            """.trimIndent(),
            """
            {
              "dynamic_face": {
                "mode": "attention",
                "priority": 89.9
              }
            }
            """.trimIndent(),
            """
            {
              "dynamic_face": {
                "mode": "attention",
                "priority": true
              }
            }
            """.trimIndent()
        ).forEach { raw ->
            assertInvalidPayload("dynamic_face.priority must be integer 1-100 or one of", raw)
        }
    }

    @Test
    fun parsesDynamicFaceCamelCasePriorityAndFeedbackFields() {
        val payload = AgentFacePayload.fromJson(
            """
            {
              "updatedAtMs": 1000,
              "dynamicFace": {
                "mode": "commute",
                "largeText": "LEAVE",
                "priority": "critical",
                "priorityFreshForMs": 60000,
                "priorityDecayPerHour": 30,
                "priorityReason": "Train delay crossed leave-now threshold",
                "priorityFeedbackKey": "commute-delay-2026-05-22",
                "metricScale": 1.25,
                "accentColor": "#FFFFFF",
                "backgroundColor": "#000000",
                "startsAtMs": 900,
                "expiresAtMs": 2000
              }
            }
            """.trimIndent()
        )

        val dynamic = payload.dynamicContext!!
        assertEquals(100, dynamic.priority)
        assertEquals(60_000L, dynamic.priorityFreshForMs)
        assertEquals(30.0, dynamic.priorityDecayPerHour!!, 0.001)
        assertEquals("Train delay crossed leave-now threshold", dynamic.priorityReason)
        assertEquals("commute-delay-2026-05-22", dynamic.feedbackKey)
        assertEquals(1.25f, dynamic.metricScale!!, 0.001f)
        assertEquals("#FFFFFF", dynamic.accentColor)
        assertEquals("#000000", dynamic.backgroundColor)
        assertEquals(900L, dynamic.startsAtMs)
        assertEquals(2000L, dynamic.expiresAtMs)
    }

    @Test
    fun parsesDynamicFaceFeedbackKeyAliases() {
        listOf("feedbackKey", "priority_feedback_key", "priorityFeedbackKey").forEach { field ->
            val payload = AgentFacePayload.fromJson(
                """
                {
                  "dynamic_face": {
                    "mode": "weather",
                    "$field": "weather-alert"
                  }
                }
                """.trimIndent()
            )

            assertEquals("feedback alias $field", "weather-alert", payload.dynamicContext!!.feedbackKey)
        }
    }

    @Test
    fun parsesDynamicFaceBooleanStringsLikePayloadHelper() {
        val payload = AgentFacePayload.fromJson(
            """
            {
              "dynamic_face": {
                "mode": "weather",
                "takeover": "off",
                "minimal": "yes"
              }
            }
            """.trimIndent()
        )

        assertFalse(payload.dynamicContext!!.takeover)
        assertTrue(payload.dynamicContext!!.minimal)
    }

    @Test
    fun parsesStringDynamicEvidenceLikePayloadHelper() {
        val payload = AgentFacePayload.fromJson(
            """
            {
              "dynamic_face": {
                "mode": "weather",
                "evidence": "Rain starts near departure\nUmbrella by door"
              }
            }
            """.trimIndent()
        )

        assertEquals(
            listOf("Rain starts near departure", "Umbrella by door"),
            payload.dynamicContext!!.evidence
        )
    }

    @Test
    fun rejectsMalformedDynamicFaceBooleanHints() {
        assertInvalidPayload(
            "dynamic_face.takeover must be a boolean or one of true/false/1/0/yes/no/on/off",
            """
            {
              "dynamic_face": {
                "mode": "weather",
                "takeover": "maybe"
              }
            }
            """.trimIndent()
        )
        assertInvalidPayload(
            "dynamic_face.minimal must be a boolean or one of true/false/1/0/yes/no/on/off",
            """
            {
              "dynamic_face": {
                "mode": "weather",
                "minimal": 1
              }
            }
            """.trimIndent()
        )
    }

    @Test
    fun rejectsAmbiguousDynamicContextAliases() {
        assertInvalidPayload(
            "dynamic_face must use only one of starts_at_ms, startsAtMs",
            """
            {
              "dynamicFace": {
                "mode": "commute",
                "largeText": "LEAVE",
                "starts_at_ms": 1000,
                "startsAtMs": 2000
              }
            }
            """.trimIndent()
        )

        assertInvalidPayload(
            "dynamic_face must use only one of feedback_key, feedbackKey, priority_feedback_key, priorityFeedbackKey",
            """
            {
              "dynamic_face": {
                "mode": "weather",
                "feedbackKey": "weather-one",
                "priorityFeedbackKey": "weather-two"
              }
            }
            """.trimIndent()
        )

        assertInvalidPayload(
            "dynamic_face must use only one of watchface_lines, watch_face_lines, watchFaceLines",
            """
            {
              "dynamic_face": {
                "mode": "weather",
                "watchface_lines": ["RAIN", "Rain soon", "Take umbrella"],
                "watchFaceLines": ["LEAVE", "Leave now", "Take shell"]
              }
            }
            """.trimIndent()
        )
    }

    @Test
    fun rejectsAmbiguousItemAliases() {
        assertInvalidPayload(
            "items[0] must use only one of due_at_ms, dueAtMs",
            """
            {
              "items": [
                {"text": "Review next step", "due_at_ms": 1000, "dueAtMs": 2000}
              ]
            }
            """.trimIndent()
        )
    }

    @Test
    fun rejectsMalformedPayloadStructureThatHelperRejects() {
        assertInvalidPayload(
            "payload.dynamic_face must be a JSON object",
            """{"dynamic_face": "rain soon"}"""
        )
        assertInvalidPayload(
            "payload.dynamicFace must be a JSON object",
            """{"dynamicFace": ["rain soon"]}"""
        )
        assertInvalidPayload(
            "payload.items must be a JSON array",
            """{"items": {"text": "Take umbrella"}}"""
        )
        assertInvalidPayload(
            "items[0] string must not be blank",
            """{"items": ["   "]}"""
        )
        assertInvalidPayload(
            "items[0] must be a string or JSON object",
            """{"items": [123]}"""
        )
        assertInvalidPayload(
            "items[0].text must not be blank",
            """{"items": [{"kind": "reminder"}]}"""
        )
    }

    @Test
    fun rejectsMalformedWatchFaceLineStructuresThatHelperRejects() {
        listOf(
            "payload.watchface_lines must be a string or JSON array" to
                """{"watchface_lines": {"text": "Focus"}}""",
            "payload.watchface_lines[0] must be a string or JSON object" to
                """{"watchface_lines": [123]}""",
            "payload.watchface_lines[0].text must not be blank" to
                """{"watchface_lines": [{"kind": "note"}]}""",
            "payload.watchface must be a string, JSON array, or JSON object" to
                """{"watchface": 123}""",
            "payload.watchface.lines must be a string or JSON array" to
                """{"watchface": {"lines": {"text": "Focus"}}}""",
            "payload.watchface.lines[0] must be a string or JSON object" to
                """{"watchface": {"lines": [false]}}""",
            "dynamic_face.watchface_lines[0] must be a string or JSON object" to
                """{"dynamic_face": {"mode": "weather", "watchface_lines": [123]}}""",
            "dynamic_face.watchface.lines[0].text must not be blank" to
                """{"dynamic_face": {"mode": "weather", "watchface": {"lines": [{"kind": "note"}]}}}"""
        ).forEach { (message, raw) ->
            assertInvalidPayload(message, raw)
        }
    }

    @Test
    fun rejectsMalformedDynamicEvidenceThatHelperRejects() {
        listOf(
            "dynamic_face.evidence must be a string or JSON array" to
                """{"dynamic_face": {"mode": "weather", "evidence": 123}}""",
            "dynamic_face.evidence[0] must be a string or JSON object" to
                """{"dynamic_face": {"mode": "weather", "evidence": [123]}}""",
            "dynamic_face.evidence[0].text must not be blank" to
                """{"dynamic_face": {"mode": "weather", "evidence": [{"kind": "weather"}]}}"""
        ).forEach { (message, raw) ->
            assertInvalidPayload(message, raw)
        }
    }

    @Test
    fun rejectsMalformedDynamicFaceMetricScale() {
        assertInvalidPayload(
            "dynamic_face.metric_scale must be a finite number",
            """
            {
              "headline": "Bring umbrella",
              "dynamic_face": {
                "mode": "weather",
                "large_text": "RAIN",
                "metric_scale": "NaN"
              }
            }
            """.trimIndent()
        )
    }

    @Test
    fun rejectsMalformedTimestampsInsteadOfCoercingToZero() {
        assertInvalidPayload(
            "payload.updated_at_ms must be a non-negative integer",
            """
            {
              "updated_at_ms": "bad",
              "expires_at_ms": "bad",
              "headline": "Bring umbrella",
              "items": [
                {"text": "One clear next step", "due_at_ms": "bad"}
              ],
              "dynamic_face": {
                "mode": "weather",
                "large_text": "RAIN",
                "starts_at_ms": "bad",
                "expires_at_ms": "bad"
              }
            }
            """.trimIndent()
        )
    }

    @Test
    fun rejectsFractionalAndNegativeTimestamps() {
        assertInvalidPayload(
            "payload.updated_at_ms must be a non-negative integer",
            """
            {
              "updated_at_ms": 123.4,
              "expires_at_ms": -1,
              "headline": "Bring umbrella",
              "items": [
                {"text": "One clear next step", "due_at_ms": -10}
              ],
              "dynamic_face": {
                "mode": "weather",
                "large_text": "RAIN",
                "starts_at_ms": 200.5,
                "expires_at_ms": -20
              }
            }
            """.trimIndent()
        )
    }

    @Test
    fun rejectsMalformedCompanionNumericFieldsThatPayloadHelperRejects() {
        listOf(
            "payload.priority_decay_per_hour must be a non-negative finite number" to
                """{"priority_decay_per_hour": -0.5}""",
            "items[0].due_at_ms must be a non-negative integer" to
                """{"items": [{"text": "Review next step", "due_at_ms": 123.4}]}""",
            "dynamic_face.starts_at_ms must be a non-negative integer" to
                """{"dynamic_face": {"mode": "weather", "starts_at_ms": -1}}""",
            "dynamic_face.priority_fresh_for_ms must be a non-negative integer" to
                """{"dynamic_face": {"mode": "weather", "priority_fresh_for_ms": 12.5}}""",
            "dynamic_face.priority_decay_per_hour must be a non-negative finite number" to
                """{"dynamic_face": {"mode": "weather", "priority_decay_per_hour": "NaN"}}"""
        ).forEach { (message, raw) ->
            assertInvalidPayload(message, raw)
        }
    }

    private fun assertInvalidPayload(message: String, raw: String) {
        try {
            AgentFacePayload.fromJson(raw)
            fail("Expected invalid Agent Face payload")
        } catch (e: IllegalArgumentException) {
            assertTrue(e.message ?: "", e.message?.contains(message) == true)
        }
    }

    private fun signedControlPayload(): String {
        val base = JSONObject()
            .put("decision_authority", "Agent")
            .put("watch_role", "executor_only")
            .put("control_plane", "Drive")
            .put("executor_boundary", "execute_agent_with_jit_overlay_and_safety_feedback")
            .put("payload_schema_version", 1)
            .put("decision_id", "agent-1000-focus")
            .put("decision_epoch_ms", 1000)
            .put("updated_at_ms", 1000)
            .put("expires_at_ms", 2000)
            .put("headline", "Focus")
            .put("message", "Next concrete action.")
            .put("priority", "normal")
            .put("priority_reason", "Agent selected the next prompt")
            .put("feedback_key", "focus-next")
            .put("watchface_lines", JSONArray(listOf("Focus", "Next action", "Start now")))
        return base.put("payload_fingerprint", AgentFacePayload.payloadFingerprintForJson(base.toString())).toString()
    }
}
