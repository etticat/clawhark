package ai.etti.clawhark

import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationDataSourceService
import androidx.wear.watchface.complications.datasource.ComplicationRequest

class HeartRateComplicationService : ComplicationDataSourceService() {
    override fun onComplicationRequest(request: ComplicationRequest, listener: ComplicationRequestListener) {
        AppLog.init(this)
        // Health sensing is off: show nothing rather than a stale or placeholder heart rate value.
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
                heartRateFields = StatusHeartRateFields(
                    heartRateAvailable = true,
                    heartRateBpm = 72.0,
                    heartRateAtMs = System.currentTimeMillis()
                )
            ),
            System.currentTimeMillis()
        )
    }

    private fun buildData(type: ComplicationType, status: ClawHarkStatus, nowMs: Long): ComplicationData {
        if (type != ComplicationType.SHORT_TEXT) return NoDataComplicationData()

        val presentation = HeartRatePresentation.select(status, nowMs)
        val validTimeRange = ComplicationFreshnessPolicy.validFor(
            nowMs,
            ComplicationFreshnessPolicy.HEART_RATE_VALID_MS
        )
        val content = PlainComplicationText.Builder(presentation.contentDescription).build()
        return ShortTextComplicationData.Builder(
            text = PlainComplicationText.Builder(presentation.visibleText).build(),
            contentDescription = content
        )
            .setTitle(PlainComplicationText.Builder(presentation.title).build())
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
        private const val TAG = "HeartRateComplication"
    }
}
