package ai.etti.clawhark

enum class AdaptiveBatteryWork {
    RecordingUpload,
    HealthUpload,
    InvestigationUpload,
    AgentFaceSync,
    HealthPresentationRefresh
}

object AdaptiveBatteryCadencePolicy {
    fun intervalMs(plan: AdaptiveBatteryPlan, work: AdaptiveBatteryWork): Long =
        when (work) {
            AdaptiveBatteryWork.RecordingUpload -> plan.recordingUploadIntervalMs
            AdaptiveBatteryWork.HealthUpload -> plan.healthUploadIntervalMs
            AdaptiveBatteryWork.InvestigationUpload -> plan.investigationUploadIntervalMs
            AdaptiveBatteryWork.AgentFaceSync -> plan.agentFaceSyncIntervalMs
            AdaptiveBatteryWork.HealthPresentationRefresh -> plan.healthPresentationRefreshMinMs
        }

    fun shouldRun(
        force: Boolean,
        nowMs: Long,
        lastAtMs: Long,
        plan: AdaptiveBatteryPlan,
        work: AdaptiveBatteryWork
    ): Boolean =
        IntervalThrottlePolicy.shouldRun(
            force = force,
            nowMs = nowMs,
            lastAtMs = lastAtMs,
            intervalMs = intervalMs(plan, work)
        )
}
