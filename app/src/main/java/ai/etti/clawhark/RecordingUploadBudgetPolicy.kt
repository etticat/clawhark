package ai.etti.clawhark

data class RecordingUploadBudget(
    val strategy: String,
    val maxFiles: Int,
    val pendingAtDecision: Int,
    val expectedRemainingAfterBatch: Int,
    val reason: String
)

object RecordingUploadBudgetPolicy {
    const val STRATEGY = "trickle_budgeted"
    const val POLICY = "drive_first_backlog_drain"

    fun budget(
        plan: AdaptiveBatteryPlan,
        pendingCount: Int,
        force: Boolean = false
    ): RecordingUploadBudget {
        val pending = pendingCount.coerceAtLeast(0)
        val maxFiles = maxFilesPerWindow(plan.pressure, force).coerceAtMost(pending)
        return RecordingUploadBudget(
            strategy = STRATEGY,
            maxFiles = maxFiles,
            pendingAtDecision = pending,
            expectedRemainingAfterBatch = (pending - maxFiles).coerceAtLeast(0),
            reason = reason(plan.pressure, force, maxFiles)
        )
    }

    fun maxFilesPerWindow(pressure: BatteryPressure, force: Boolean = false): Int {
        if (force) {
            return when (pressure) {
                BatteryPressure.CriticalBattery -> RecorderBatteryLifePolicy.RECORDING_UPLOAD_FORCE_CRITICAL_MAX_FILES_PER_WINDOW
                BatteryPressure.Charging -> RecorderBatteryLifePolicy.RECORDING_UPLOAD_FORCE_MAX_FILES_PER_WINDOW
                BatteryPressure.Normal,
                BatteryPressure.ElevatedDrain,
                BatteryPressure.LowBattery -> RecorderBatteryLifePolicy.RECORDING_UPLOAD_FORCE_MAX_FILES_PER_WINDOW
            }
        }
        return when (pressure) {
            BatteryPressure.Charging -> RecorderBatteryLifePolicy.RECORDING_UPLOAD_CHARGING_MAX_FILES_PER_WINDOW
            BatteryPressure.Normal -> RecorderBatteryLifePolicy.RECORDING_UPLOAD_NORMAL_MAX_FILES_PER_WINDOW
            BatteryPressure.LowBattery -> RecorderBatteryLifePolicy.RECORDING_UPLOAD_PRESSURE_MAX_FILES_PER_WINDOW
            BatteryPressure.ElevatedDrain,
            BatteryPressure.CriticalBattery -> RecorderBatteryLifePolicy.RECORDING_UPLOAD_CRITICAL_MAX_FILES_PER_WINDOW
        }
    }

    private fun reason(pressure: BatteryPressure, force: Boolean, maxFiles: Int): String {
        return buildList {
            add(STRATEGY)
            add(pressure.name.replaceFirstChar { it.lowercaseChar() })
            if (force) add("force_capped")
            if (maxFiles == 0) add("defer_non_mic_upload")
            add("mic_never_disabled")
        }.joinToString("+")
    }
}
