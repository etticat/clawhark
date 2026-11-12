package ai.etti.clawhark

import org.json.JSONObject

object RecordingUploadBatchEvidence {
    const val NO_BATCH_ATTEMPTED_REASON = "no_batch_attempted_yet"

    fun putInto(
        json: JSONObject,
        strategy: String?,
        batchLimit: Int?,
        pendingAtDecision: Int?,
        expectedRemainingAfterBatch: Int?,
        lastBatchLimit: Int?,
        lastBatchPendingAtStart: Int?,
        lastBatchAttempted: Int?,
        lastBatchSucceeded: Int?,
        lastBatchFailed: Int?,
        lastBatchRemaining: Int?,
        lastBatchReason: String?
    ) {
        val budgetPresent = !strategy.isNullOrBlank() ||
            batchLimit != null ||
            pendingAtDecision != null ||
            expectedRemainingAfterBatch != null
        val effectiveLimit = lastBatchLimit ?: batchLimit
        val effectivePendingAtStart = lastBatchPendingAtStart ?: pendingAtDecision
        val effectiveAttempted = lastBatchAttempted ?: if (budgetPresent) 0 else null
        val effectiveSucceeded = lastBatchSucceeded ?: if (budgetPresent) 0 else null
        val effectiveFailed = lastBatchFailed ?: if (budgetPresent) 0 else null
        val effectiveRemaining = lastBatchRemaining ?: effectivePendingAtStart ?: expectedRemainingAfterBatch
        val effectiveReason = lastBatchReason
            ?.takeIf { it.isNotBlank() }
            ?: if (budgetPresent) NO_BATCH_ATTEMPTED_REASON else null

        effectiveLimit?.takeIf { it >= 0 }?.let { json.put("recording_upload_last_batch_limit", it) }
        effectivePendingAtStart?.takeIf { it >= 0 }
            ?.let { json.put("recording_upload_last_batch_pending_at_start", it) }
        effectiveAttempted?.takeIf { it >= 0 }
            ?.let { json.put("recording_upload_last_batch_attempted", it) }
        effectiveSucceeded?.takeIf { it >= 0 }
            ?.let { json.put("recording_upload_last_batch_succeeded", it) }
        effectiveFailed?.takeIf { it >= 0 }
            ?.let { json.put("recording_upload_last_batch_failed", it) }
        effectiveRemaining?.takeIf { it >= 0 }
            ?.let { json.put("recording_upload_last_batch_remaining", it) }
        effectiveReason?.let { json.put("recording_upload_last_batch_reason", it) }
    }
}
