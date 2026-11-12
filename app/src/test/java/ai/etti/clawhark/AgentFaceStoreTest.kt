package ai.etti.clawhark

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class AgentFaceStoreTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun localPayloadWithoutDriveMarkerDoesNotFeedNormalWatchfaceCenter() {
        val statusDir = temp.newFolder("status")
        val store = AgentFaceStore(statusDir)
        File(statusDir, AgentFaceStore.FILE_NAME).writeText(DRIVE_PAYLOAD)

        val payload = store.read()

        assertFalse(payload.driveBacked)
        assertTrue(AgentFaceVisibleLines.normalDriveLines(payload, nowMs = 100_000L).isEmpty())
    }

    @Test
    fun driveSaveMarksPayloadAsDriveBackedForAgentCenter() {
        val syncAtMs = 100_000L
        val store = AgentFaceStore(temp.newFolder("status"), nowMs = { syncAtMs })

        val saved = store.save(DRIVE_PAYLOAD)
        val reread = store.read()

        assertTrue(saved.driveBacked)
        assertTrue(reread.driveBacked)
        assertEquals(syncAtMs, saved.updatedAtMs)
        assertEquals(syncAtMs, reread.updatedAtMs)
        assertEquals(AgentFacePayload.UPDATED_AT_SOURCE_DRIVE_SYNC_MARKER, saved.updatedAtSource)
        assertEquals(AgentFacePayload.UPDATED_AT_SOURCE_DRIVE_SYNC_MARKER, reread.updatedAtSource)
        assertEquals(
            listOf("Leave in ten", "Rain near departure", "Take umbrella", "Next train 07:42"),
            AgentFaceVisibleLines.normalDriveLines(reread, nowMs = 100_000L)
        )
    }

    @Test
    fun driveSaveNormalizesMarkdownFencedJsonBeforeCachingPayload() {
        val syncAtMs = 100_000L
        val statusDir = temp.newFolder("status")
        val store = AgentFaceStore(statusDir, nowMs = { syncAtMs })
        val fenced = "```json\n$DRIVE_PAYLOAD\n```"

        val saved = store.save(fenced)
        val cached = File(statusDir, AgentFaceStore.FILE_NAME).readText()
        val marker = JSONObject(File(statusDir, AgentFaceStore.MARKER_FILE_NAME).readText())

        assertTrue(saved.driveBacked)
        assertEquals(DRIVE_PAYLOAD, cached)
        assertEquals(saved.drivePayloadSha256, marker.getString("payload_sha256"))
        assertEquals(cached.toByteArray(Charsets.UTF_8).size.toLong(), marker.getLong("payload_bytes"))
    }

    @Test
    fun driveSavePreservesExplicitPayloadUpdatedAtOverSyncTime() {
        val store = AgentFaceStore(temp.newFolder("status"), nowMs = { 100_000L })

        val saved = store.save(
            drivePayload(
                lines = listOf("Line one", "Line two", "Line three"),
                updatedAtMs = 42L
            )
        )
        val reread = store.read()

        assertEquals(42L, saved.updatedAtMs)
        assertEquals(42L, reread.updatedAtMs)
        assertEquals(AgentFacePayload.UPDATED_AT_SOURCE_PAYLOAD, saved.updatedAtSource)
        assertEquals(AgentFacePayload.UPDATED_AT_SOURCE_PAYLOAD, reread.updatedAtSource)
    }

    @Test
    fun driveMarkerCarriesControlPlaneProvenanceForAgentAudit() {
        val statusDir = temp.newFolder("status")
        val store = AgentFaceStore(statusDir, nowMs = { 100_000L })
        val raw = drivePayload(
            headline = "Focus",
            lines = listOf("Focus", "Next action", "Start now"),
            updatedAtMs = 90_000L
        )

        val saved = store.save(raw)
        val reread = store.read()
        val marker = JSONObject(File(statusDir, AgentFaceStore.MARKER_FILE_NAME).readText())

        assertTrue(saved.controlPlaneVerified())
        assertTrue(reread.controlPlaneVerified())
        assertEquals("agent-test-decision", marker.getString("decision_id"))
        assertTrue(marker.getBoolean("payload_fingerprint_verified"))
        assertTrue(marker.getBoolean("control_plane_verified"))
        assertEquals(marker.getString("payload_sha256"), reread.drivePayloadSha256)
        assertEquals(marker.getLong("payload_bytes"), reread.drivePayloadBytes)
        assertEquals(100_000L, reread.driveSyncedAtMs)
    }

    @Test
    fun invalidDriveSavePreservesPreviousDriveBackedCenter() {
        val statusDir = temp.newFolder("status")
        val store = AgentFaceStore(statusDir, nowMs = { 100_000L })

        store.save(DRIVE_PAYLOAD)
        val invalid = runCatching {
            store.save(
                """
                {
                  "watchface_lines": [
                    "Old-looking line one",
                    "Old-looking line two",
                    "Old-looking line three"
                  ],
                  "watchFaceLines": [
                    "Conflicting line one",
                    "Conflicting line two",
                    "Conflicting line three"
                  ]
                }
                """.trimIndent()
            )
        }
        val reread = store.read()

        assertTrue(invalid.isFailure)
        assertTrue(invalid.exceptionOrNull()?.message.orEmpty().contains("payload must use only one of watchface_lines"))
        assertEquals("Hidden fallback", reread.headline)
        assertTrue(reread.driveBacked)
        assertEquals(
            listOf("Leave in ten", "Rain near departure", "Take umbrella", "Next train 07:42"),
            AgentFaceVisibleLines.normalDriveLines(reread, nowMs = 100_000L)
        )
        assertTrue(store.readLastRejection()!!.reason.contains("payload must use only one of watchface_lines"))
    }

    @Test
    fun invalidPriorityTimingPreservesPreviousDriveBackedCenter() {
        val statusDir = temp.newFolder("status")
        val store = AgentFaceStore(statusDir, nowMs = { 100_000L })

        store.save(DRIVE_PAYLOAD)
        val invalid = runCatching {
            store.save(
                """
                {
                  "priority": "urgent",
                  "priority_fresh_for_ms": -1,
                  "watchface_lines": [
                    "Old-looking urgent line",
                    "This must not stay live",
                    "Fix Agent payload"
                  ]
                }
                """.trimIndent()
            )
        }
        val reread = store.read()

        assertTrue(invalid.isFailure)
        assertTrue(invalid.exceptionOrNull()?.message.orEmpty().contains("payload.priority_fresh_for_ms"))
        assertEquals("Hidden fallback", reread.headline)
        assertTrue(reread.driveBacked)
        assertEquals(
            listOf("Leave in ten", "Rain near departure", "Take umbrella", "Next train 07:42"),
            AgentFaceVisibleLines.normalDriveLines(reread, nowMs = 100_000L)
        )
        assertTrue(store.readLastRejection()!!.reason.contains("payload.priority_fresh_for_ms"))
    }

    @Test
    fun invalidPriorityValuePreservesPreviousDriveBackedCenter() {
        val statusDir = temp.newFolder("status")
        val store = AgentFaceStore(statusDir, nowMs = { 100_000L })

        store.save(DRIVE_PAYLOAD)
        val invalid = runCatching {
            store.save(
                """
                {
                  "priority": "later",
                  "watchface_lines": [
                    "Old-looking line one",
                    "Old-looking line two",
                    "Old-looking line three"
                  ]
                }
                """.trimIndent()
            )
        }
        val reread = store.read()

        assertTrue(invalid.isFailure)
        assertTrue(invalid.exceptionOrNull()?.message.orEmpty().contains("payload.priority"))
        assertEquals("Hidden fallback", reread.headline)
        assertTrue(reread.driveBacked)
        assertEquals(
            listOf("Leave in ten", "Rain near departure", "Take umbrella", "Next train 07:42"),
            AgentFaceVisibleLines.normalDriveLines(reread, nowMs = 100_000L)
        )
        assertTrue(store.readLastRejection()!!.reason.contains("payload.priority"))
    }

    @Test
    fun driveSyncedPayloadWithoutUpdatedAtDecaysPriorityFromSyncTime() {
        val syncAtMs = 100_000L
        val store = AgentFaceStore(temp.newFolder("status"), nowMs = { syncAtMs })
        val payload = store.save(
            drivePayload(
                priority = "urgent",
                lines = listOf("Deep work", "Draft outline", "Send notes")
            )
        )
        val fresh = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = payload,
            nowMs = syncAtMs
        )
        val aged = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(recording = true, pendingChunks = 0),
            payload = store.read(),
            nowMs = syncAtMs + DynamicFacePriority.DEFAULT_AGENT_FRESH_FOR_MS + 2 * 60 * 60 * 1000L
        )

        assertEquals("agent_drive", fresh.mode)
        assertEquals(90f, fresh.rangeValue, 0.001f)
        assertTrue(fresh.warning)
        assertEquals("agent_drive", aged.mode)
        assertEquals(66f, aged.rangeValue, 0.001f)
        assertFalse(aged.warning)
    }

    @Test
    fun driveSyncedPayloadFeedsThreeToFourLineWatchfaceCenter() {
        val store = AgentFaceStore(temp.newFolder("status"))

        val payload = store.save(DRIVE_PAYLOAD)
        val presentation = WatchFaceStatusPresentation.select(
            status = ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                batteryFields = StatusBatteryFields(
                    batteryLevel = 83
                ),
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 72.0,
                    heartRateAtMs = 99_000L
                )
            ),
            payload = payload,
            nowMs = 100_000L
        )

        assertEquals("agent_drive", presentation.mode)
        assertEquals(
            "Leave in ten\nRain near departure\nTake umbrella\nNext train 07:42",
            WatchFaceCenterText.complicationText(presentation)
        )
        assertEquals(
            "\u2022\u00a0Rain near departure \u2022\u00a0Take umbrella \u2022\u00a0Next train 07:42",
            WatchFaceCenterText.wffBody(presentation)
        )
        assertTrue(WatchFaceCenterText.wffBody(presentation).contains("\u2022\u00a0"))
        assertFalse(WatchFaceCenterText.wffBody(presentation).contains("\u2028"))
        assertEquals(4, WatchFaceCenterText.lines(presentation).size)
        assertTrue(WatchFaceCenterText.lines(presentation).size in 3..4)
        assertFalse(WatchFaceCenterText.complicationText(presentation).contains("HR 72"))
        assertFalse(WatchFaceCenterText.complicationText(presentation).contains("BAT 83"))
    }

    @Test
    fun localOverwriteAfterDriveSaveClearsDriveBackedStatus() {
        val statusDir = temp.newFolder("status")
        val store = AgentFaceStore(statusDir)

        store.save(DRIVE_PAYLOAD)
        File(statusDir, AgentFaceStore.FILE_NAME).writeText(LOCAL_OVERWRITE_PAYLOAD)

        val payload = store.read()

        assertFalse(payload.driveBacked)
        assertTrue(AgentFaceVisibleLines.normalDriveLines(payload, nowMs = 100_000L).isEmpty())
    }

    @Test
    fun driveSaveRejectsLegacyUnsignedPayloadBeforeWritingToWatchFile() {
        val statusDir = temp.newFolder("status")
        val store = AgentFaceStore(statusDir, nowMs = { 100_000L })

        store.save(DRIVE_PAYLOAD)
        val legacyRaw = """
            {
              "watchface_lines": ["Legacy one", "Legacy two", "Legacy three"]
            }
        """.trimIndent()
        val legacy = runCatching {
            store.save(legacyRaw)
        }
        val reread = store.read()
        val rejection = store.readLastRejection()!!
        val marker = JSONObject(File(statusDir, AgentFaceStore.REJECTION_FILE_NAME).readText())

        assertTrue(legacy.isFailure)
        assertTrue(legacy.exceptionOrNull()?.message.orEmpty().contains("control plane fields"))
        assertEquals("Hidden fallback", reread.headline)
        assertTrue(reread.driveBacked)
        assertEquals(
            listOf("Leave in ten", "Rain near departure", "Take umbrella", "Next train 07:42"),
            AgentFaceVisibleLines.normalDriveLines(reread, nowMs = 100_000L)
        )
        assertTrue(File(statusDir, AgentFaceStore.FILE_NAME).exists())
        assertTrue(File(statusDir, AgentFaceStore.MARKER_FILE_NAME).exists())
        assertEquals(100_000L, rejection.rejectedAtMs)
        assertEquals(legacyRaw.toByteArray(Charsets.UTF_8).size.toLong(), rejection.payloadBytes)
        assertEquals(64, rejection.payloadSha256.length)
        assertTrue(rejection.reason.contains("control plane fields"))
        assertTrue(rejection.jsonObjectValid)
        assertEquals(listOf("watchface_lines"), rejection.topLevelKeys)
        assertEquals("publish_valid_agent_drive_payload", rejection.actionRequired)
        assertEquals(rejection.payloadSha256, marker.getString("payload_sha256"))
        assertEquals(rejection.payloadBytes, marker.getLong("payload_bytes"))
    }

    @Test
    fun rejectedWrappedJsonObjectStillRecordsTopLevelKeys() {
        val statusDir = temp.newFolder("status")
        val store = AgentFaceStore(statusDir, nowMs = { 100_000L })
        val legacyRaw = """{"watchface_lines":["Legacy one","Legacy two","Legacy three"]}"""

        val rejected = runCatching {
            store.save("```json\n$legacyRaw\n```")
        }
        val rejection = store.readLastRejection()!!

        assertTrue(rejected.isFailure)
        assertTrue(rejection.jsonObjectValid)
        assertEquals(listOf("watchface_lines"), rejection.topLevelKeys)
    }

    @Test
    fun driveSaveClearsLastRejectionAfterValidAgentPayload() {
        val statusDir = temp.newFolder("status")
        val store = AgentFaceStore(statusDir, nowMs = { 100_000L })

        runCatching {
            store.save("""{"watchface_lines":["Legacy one","Legacy two","Legacy three"]}""")
        }
        assertTrue(File(statusDir, AgentFaceStore.REJECTION_FILE_NAME).exists())

        store.save(DRIVE_PAYLOAD)

        assertFalse(File(statusDir, AgentFaceStore.REJECTION_FILE_NAME).exists())
        assertEquals(null, store.readLastRejection())
    }

    @Test
    fun rejectionFieldsExposeActionableAgentRepairEvidence() {
        val rejection = AgentFaceDrivePayloadRejection(
            rejectedAtMs = 100_000L,
            payloadSha256 = "a".repeat(64),
            payloadBytes = 321L,
            reason = "control plane fields must identify Agent Drive executor authority",
            jsonObjectValid = true,
            topLevelKeys = listOf("watchface_lines"),
            actionRequired = "publish_valid_agent_drive_payload"
        )
        val json = JSONObject()

        AgentFaceDrivePayloadRejectionFields.putInto(json, rejection, nowMs = 130_000L)

        assertTrue(json.getBoolean("agent_face_last_payload_rejected"))
        assertEquals(100_000L, json.getLong("agent_face_last_rejection_at_ms"))
        assertEquals(30_000L, json.getLong("agent_face_last_rejection_age_ms"))
        assertEquals("a".repeat(64), json.getString("agent_face_last_rejection_payload_sha256"))
        assertEquals(321L, json.getLong("agent_face_last_rejection_payload_bytes"))
        assertTrue(json.getString("agent_face_last_rejection_reason").contains("control plane fields"))
        assertTrue(json.getBoolean("agent_face_last_rejection_json_object_valid"))
        assertEquals("watchface_lines", json.getJSONArray("agent_face_last_rejection_top_level_keys").getString(0))
        assertEquals(
            "publish_valid_agent_drive_payload",
            json.getString("agent_face_last_rejection_action_required")
        )
    }

    @Test
    fun driveSaveRejectsUnsafeBackgroundImageReferenceBeforeWritingToWatchFile() {
        val statusDir = temp.newFolder("status")
        val store = AgentFaceStore(statusDir, nowMs = { 100_000L })

        val unsafe = runCatching {
            store.save(
                drivePayload(
                    lines = listOf("Image one", "Image two", "Image three"),
                    backgroundImage = "../pineapple.png"
                )
            )
        }

        assertTrue(unsafe.isFailure)
        assertTrue(unsafe.exceptionOrNull()?.message.orEmpty().contains("background_image"))
        assertFalse(File(statusDir, AgentFaceStore.FILE_NAME).exists())
        assertFalse(File(statusDir, AgentFaceStore.MARKER_FILE_NAME).exists())
    }

    @Test
    fun driveContractAcceptsOnlyPublishableAgentPayloads() {
        assertEquals(
            DRIVE_PAYLOAD,
            AgentFacePayloadDriveContract.normalizedPublishableJson(DRIVE_PAYLOAD, nowMs = 100_000L)
        )

        val legacy = runCatching {
            AgentFacePayloadDriveContract.normalizedPublishableJson(
                """{"watchface_lines":["Legacy one","Legacy two","Legacy three"]}""",
                nowMs = 100_000L
            )
        }
        val unsafeBackground = runCatching {
            AgentFacePayloadDriveContract.normalizedPublishableJson(
                drivePayload(
                    lines = listOf("Image one", "Image two", "Image three"),
                    backgroundImage = "../pineapple.png"
                ),
                nowMs = 100_000L
            )
        }

        assertTrue(legacy.isFailure)
        assertTrue(legacy.exceptionOrNull()?.message.orEmpty().contains("control plane fields"))
        assertTrue(unsafeBackground.isFailure)
        assertTrue(unsafeBackground.exceptionOrNull()?.message.orEmpty().contains("background_image"))
    }

    private companion object {
        private val REQUIRED_DIRECTIVES = listOf(
            "always_on_microphone",
            "sensor_quality_and_stress",
            "cycling_zone_2",
            "multi_watch_data_completeness",
            "battery_16h",
            "drive_control_plane_integrity"
        )

        private val DRIVE_PAYLOAD = drivePayload(
            headline = "Hidden fallback",
            message = "Hidden fallback body.",
            lines = listOf("Leave in ten", "Rain near departure", "Take umbrella", "Next train 07:42")
        )

        private val LOCAL_OVERWRITE_PAYLOAD = """
            {
              "watchface_lines": [
                "Local line one",
                "Local line two",
                "Local line three",
                "Local line four"
              ]
            }
        """.trimIndent()

        private fun drivePayload(
            headline: String = "Hidden fallback",
            message: String = "Hidden fallback body.",
            lines: List<String> = listOf("Leave in ten", "Rain near departure", "Take umbrella", "Next train 07:42"),
            updatedAtMs: Long? = null,
            priority: String = "medium",
            backgroundImage: String? = null
        ): String {
            val base = JSONObject()
                .put("decision_authority", "Agent")
                .put("watch_role", "executor_only")
                .put("control_plane", "Drive")
                .put("executor_boundary", "execute_agent_with_jit_overlay_and_safety_feedback")
                .put("payload_schema_version", 1)
                .put("decision_id", "agent-test-decision")
                .put("decision_epoch_ms", 90_000L)
                .put("headline", headline)
                .put("message", message)
                .put("priority", priority)
                .put("priority_reason", "unit test Agent command")
                .put("feedback_key", "feedback-unit-test")
                .put("watchface_lines", JSONArray(lines))
                .put("standing_directives", JSONArray(REQUIRED_DIRECTIVES.map { name ->
                    JSONObject()
                        .put("name", name)
                        .put("objective", "Keep $name under Agent control.")
                        .put("priority", "medium")
                        .put("required_signals", JSONArray(listOf("health", "drive")))
                        .put("feedback_key", "feedback-$name")
                }))
            updatedAtMs?.let { base.put("updated_at_ms", it) }
            backgroundImage?.let { base.put("background_image", it) }
            return base
                .put("payload_fingerprint", AgentFacePayload.payloadFingerprintForJson(base.toString()))
                .toString()
        }

    }
}
