package ai.etti.clawhark

import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService
import androidx.wear.watchface.complications.datasource.ComplicationRequest

class StressComplicationService : ComplicationDataSourceService() {
    override fun onComplicationRequest(request: ComplicationRequest, listener: ComplicationRequestListener) {
        AppLog.init(this)
        // Health sensing is off: show nothing rather than a stale or placeholder stress value.
        if (!RecorderSettings.isHealthMonitoringEnabled(this)) {
            listener.onComplicationData(NoDataComplicationData())
            return
        }
        val status = readStatus()
        listener.onComplicationData(buildData(request.complicationType, status, System.currentTimeMillis()))
    }

    override fun getPreviewData(type: ComplicationType): ComplicationData {
        return buildData(
            type,
            ClawHarkStatus(
                recording = true,
                pendingChunks = 0,
                stressFields = StatusStressFields(
                    stressScore = 64,
                    stressConfidence = 0.82,
                    stressShortText = "STR 64",
                    stressLabel = "Elevated stress 64",
                    stressDisplayable = true,
                    stressAtMs = System.currentTimeMillis()
                )
            ),
            System.currentTimeMillis()
        )
    }

    private fun buildData(type: ComplicationType, status: ClawHarkStatus, nowMs: Long): ComplicationData {
        if (type != ComplicationType.SHORT_TEXT) return NoDataComplicationData()

        val visibleText = WatchFaceMetricLabels.stress(status, nowMs)
        val movementTitle = MovementStressPolicy.metricTitle(status, nowMs)
        val stressDecision = StressDisplayPolicy.displayDecision(status, nowMs)
        val displayableStressDescription = stressDecision.score
            ?.takeIf { stressDecision.displayable }
            ?.let { "Average ${StressDisplayPolicy.stressLabel(it, status.stressConfidence)}" }
        val latestStressDescription = (stressDecision.score ?: StressDisplayPolicy.latestStressScoreOrNull(status))
            ?.let { "Latest average stress ${StressDisplayPolicy.stressScoreText(it)}" }
        val contentDescription = PlainComplicationText.Builder(
            MovementStressPolicy.contentDescription(status, nowMs)
                ?: displayableStressDescription
                ?: latestStressDescription
                ?: "Average stress unavailable"
        ).build()
        val validTimeRange = ComplicationFreshnessPolicy.validFor(
            nowMs,
            ComplicationFreshnessPolicy.STRESS_VALID_MS
        )

        return ShortTextComplicationData.Builder(
            text = PlainComplicationText.Builder(visibleText).build(),
            contentDescription = contentDescription
        )
            .setTitle(PlainComplicationText.Builder(movementTitle ?: "Avg stress").build())
            .setValidTimeRange(validTimeRange)
            .build()
    }

    private fun readStatus(): ClawHarkStatus {
        val fallbackChunks = ClawHarkStatusReader.countPendingChunks(filesDir)
        return try {
            ClawHarkStatusReader.read(filesDir, fallbackChunks)
        } catch (e: Exception) {
            AppLog.e(TAG, "Failed to read status bridge", e)
            ClawHarkStatus(
                recording = false,
                pendingChunks = fallbackChunks,
                uploadFields = StatusUploadFields(
                    lastUnexpected = "Status read failed"
                )
            )
        }
    }

    companion object {
        private const val TAG = "StressComplication"
    }
}
