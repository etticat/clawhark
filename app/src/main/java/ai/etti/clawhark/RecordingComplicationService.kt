package ai.etti.clawhark

import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.PhotoImageComplicationData
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService
import androidx.wear.watchface.complications.datasource.ComplicationRequest

class RecordingComplicationService : ComplicationDataSourceService() {
    override fun onComplicationRequest(request: ComplicationRequest, listener: ComplicationRequestListener) {
        AppLog.init(this)
        AppLog.i(TAG, "Complication request id=${request.complicationInstanceId} type=${request.complicationType}")
        val status = readStatus()
        listener.onComplicationData(buildData(request.complicationType, status, readAgentFace()))
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData {
        return buildData(
            type,
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                uploadFields = StatusUploadFields(
                    uploadsSucceeded = 12
                ),
                appFields = StatusAppFields(
                    wordsToday = 8421
                )
            ),
            AgentFacePayload(
                headline = "Agent Drive",
                message = "Live center copy comes from ClawHark/agent_face.json.",
                mode = "agent",
                priority = "high",
                watchFaceLines = listOf(
                    "Agent Drive",
                    "Populate agent_face.json",
                    "Use three or four lines",
                    "Recorder stays live"
                )
            )
        )
    }

    private fun buildData(
        type: ComplicationType,
        status: ClawHarkStatus,
        agentFace: AgentFacePayload
    ): ComplicationData {
        if (type == ComplicationType.PHOTO_IMAGE) {
            return buildPhotoData(agentFace) ?: NoDataComplicationData()
        }

        return buildFaceStatusData(type, status, agentFace)
    }

    private fun buildFaceStatusData(
        type: ComplicationType,
        status: ClawHarkStatus,
        payload: AgentFacePayload
    ): ComplicationData {
        val nowMs = System.currentTimeMillis()
        val validTimeRange = ComplicationFreshnessPolicy.validFor(
            nowMs,
            ComplicationFreshnessPolicy.CENTER_STATUS_VALID_MS
        )
        val decision = WatchFaceDecisionSelector.select(status, payload, nowMs)
        val presentation = decision.presentation
        val title = WatchFaceCenterText.title(presentation)
        val text = WatchFaceCenterText.body(presentation)
        val wffText = WatchFaceCenterText.wffBody(presentation)
        val complicationText = WatchFaceCenterText.complicationText(presentation)
        val detail = complicationText
        val content = PlainComplicationText.Builder(detail).build()

        return when (type) {
            ComplicationType.LONG_TEXT -> LongTextComplicationData.Builder(
                text = PlainComplicationText.Builder(wffText.ifBlank { title }.take(MAX_LONG_TEXT_CHARS)).build(),
                contentDescription = content
            )
                .setTitle(PlainComplicationText.Builder(title.take(MAX_TITLE_CHARS)).build())
                .setValidTimeRange(validTimeRange)
                .build()

            ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(
                value = presentation.rangeValue,
                min = 0f,
                max = 100f,
                contentDescription = content
            )
                .setText(PlainComplicationText.Builder(title.take(MAX_SHORT_TEXT_CHARS)).build())
                .setTitle(PlainComplicationText.Builder(text.take(MAX_LONG_TEXT_CHARS)).build())
                .setValidTimeRange(validTimeRange)
                .build()

            else -> ShortTextComplicationData.Builder(
                text = PlainComplicationText.Builder(title.take(MAX_SHORT_TEXT_CHARS)).build(),
                contentDescription = content
            )
                .setTitle(PlainComplicationText.Builder(text.take(MAX_LONG_TEXT_CHARS)).build())
                .setValidTimeRange(validTimeRange)
                .build()
        }
    }

    private fun buildPhotoData(payload: AgentFacePayload): ComplicationData? {
        if (!payload.driveBacked) return null
        if (AgentFaceBackgroundImage.normalizedDriveFileName(payload.backgroundImage) == null) return null
        val bitmap = AgentFaceBackgroundImage.decodeForDisplay(filesDir, PHOTO_TARGET_PX, PHOTO_TARGET_PX)
            ?: return null
        val description = PlainComplicationText.Builder(payload.headline.ifBlank { "Agent Face background" }).build()
        return PhotoImageComplicationData.Builder(Icon.createWithBitmap(bitmap), description)
            .setValidTimeRange(
                ComplicationFreshnessPolicy.validFor(
                    System.currentTimeMillis(),
                    ComplicationFreshnessPolicy.CENTER_STATUS_VALID_MS
                )
            )
            .build()
    }

    private fun readStatus(): ClawHarkStatus {
        val fallbackChunks = ClawHarkStatusReader.countPendingChunks(filesDir)
        return try {
            ClawHarkStatusReader.read(filesDir, fallbackChunks)
        } catch (e: Exception) {
            AppLog.init(this)
            AppLog.e("Complication", "Failed to read status bridge", e)
            ClawHarkStatus(
                recording = false,
                pendingChunks = fallbackChunks,
                uploadFields = StatusUploadFields(
                    lastUnexpected = "Status read failed"
                )
            )
        }
    }

    private fun readAgentFace(): AgentFacePayload {
        return try {
            AgentFaceStore(this).read()
        } catch (e: Exception) {
            AppLog.init(this)
            AppLog.e("Complication", "Failed to read agent face payload", e)
            AgentFacePayload.EMPTY
        }
    }

    companion object {
        private const val TAG = "Complication"
        private const val MAX_TITLE_CHARS = 40
        private const val MAX_SHORT_TEXT_CHARS = 24
        private const val MAX_LONG_TEXT_CHARS = 180
        private const val PHOTO_TARGET_PX = 450
    }
}
