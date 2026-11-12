package ai.etti.clawhark

enum class BatteryPressure {
    Charging,
    Normal,
    ElevatedDrain,
    LowBattery,
    CriticalBattery
}

data class AdaptiveBatteryPlan(
    val pressure: BatteryPressure,
    val micAlwaysOn: Boolean,
    val nonMicSensorTrackingEnabled: Boolean,
    val recordingUploadIntervalMs: Long,
    val healthUploadIntervalMs: Long,
    val investigationUploadIntervalMs: Long,
    val agentFaceSyncIntervalMs: Long,
    val healthPresentationRefreshMinMs: Long,
    val keepSamsungHrvEnabled: Boolean,
    val keepPassiveMovementEnabled: Boolean,
    val reason: String,
    val userHealthMonitoringDisabled: Boolean = false
) {
    val chargingSensorSuppressed: Boolean
        get() = RecorderBatteryLifePolicy.CHARGING_NON_MIC_SENSOR_SUPPRESSION_ENABLED &&
            pressure == BatteryPressure.Charging &&
            !nonMicSensorTrackingEnabled &&
            !userHealthMonitoringDisabled

    /** Why non-mic sensors are off, for availability rows; the user's choice wins over charging. */
    val sensorSuppressionReason: String
        get() = if (userHealthMonitoringDisabled) {
            RecorderBatteryLifePolicy.USER_HEALTH_MONITORING_OFF_REASON
        } else {
            RecorderBatteryLifePolicy.CHARGING_NON_MIC_SENSOR_SUPPRESSION_REASON
        }

    val sensorSuppressionSource: String
        get() = if (userHealthMonitoringDisabled) {
            RecorderBatteryLifePolicy.USER_HEALTH_MONITORING_OFF_SOURCE
        } else {
            RecorderBatteryLifePolicy.CHARGING_NON_MIC_SENSOR_POLICY_SOURCE
        }
}

object AdaptiveBatteryGovernor {
    private const val HIGH_AGENT_PRIORITY = 80
    private const val ELEVATED_DRAIN_MULTIPLIER = 2L
    private const val CRITICAL_DRAIN_MULTIPLIER = 4L

    fun plan(
        status: ClawHarkStatus,
        agentEffectivePriority: Int = DynamicFacePriority.DEFAULT_AGENT_PRIORITY,
        micDecision: MicContractDecision = MicExecutionContract.evaluate(status),
        nowMs: Long = System.currentTimeMillis(),
        healthMonitoringEnabled: Boolean = true
    ): AdaptiveBatteryPlan {
        val pressure = pressure(status)
        val agentUrgent = agentEffectivePriority >= HIGH_AGENT_PRIORITY
        val micRecovery = micDecision.blocksAgent
        val trustedCycling = CyclingHeartRateZonePolicy.isFreshBikingContext(status, nowMs)
        val nonMicSensorTrackingEnabled = healthMonitoringEnabled && (
            !RecorderBatteryLifePolicy.CHARGING_NON_MIC_SENSOR_SUPPRESSION_ENABLED ||
                pressure != BatteryPressure.Charging
            )
        // Agent Face urgency may preserve its own sparse sync, but must not keep
        // continuous health sensors alive under battery pressure. Only a fresh,
        // trusted cycling context has a direct need for those signals.
        val keepSurvivalMovement = trustedCycling

        val multiplier = when (pressure) {
            BatteryPressure.Charging,
            BatteryPressure.Normal -> 1L
            BatteryPressure.ElevatedDrain,
            BatteryPressure.LowBattery -> ELEVATED_DRAIN_MULTIPLIER
            BatteryPressure.CriticalBattery -> CRITICAL_DRAIN_MULTIPLIER
        }

        val keepPassiveMovementEnabled = nonMicSensorTrackingEnabled &&
            (pressure == BatteryPressure.Normal || keepSurvivalMovement)
        val driveUploadIntervalMs = RecorderBatteryLifePolicy.MAX_DRIVE_UPLOAD_INTERVAL_MS

        return AdaptiveBatteryPlan(
            pressure = pressure,
            micAlwaysOn = true,
            nonMicSensorTrackingEnabled = nonMicSensorTrackingEnabled,
            recordingUploadIntervalMs = driveUploadIntervalMs,
            healthUploadIntervalMs = driveUploadIntervalMs,
            investigationUploadIntervalMs = driveUploadIntervalMs,
            agentFaceSyncIntervalMs = RecorderBatteryLifePolicy.AGENT_FACE_SYNC_INTERVAL_MS,
            healthPresentationRefreshMinMs = when (pressure) {
                BatteryPressure.ElevatedDrain,
                BatteryPressure.LowBattery -> RecorderBatteryLifePolicy.HEALTH_PRESENTATION_REFRESH_MIN_MS * 2
                BatteryPressure.CriticalBattery -> RecorderBatteryLifePolicy.HEALTH_PRESENTATION_REFRESH_MIN_MS * 4
                else -> RecorderBatteryLifePolicy.HEALTH_PRESENTATION_REFRESH_MIN_MS
            },
            keepSamsungHrvEnabled = nonMicSensorTrackingEnabled &&
                (pressure == BatteryPressure.Normal || keepSurvivalMovement),
            keepPassiveMovementEnabled = keepPassiveMovementEnabled,
            reason = reason(
                pressure = pressure,
                agentUrgent = agentUrgent,
                micRecovery = micRecovery,
                trustedCycling = trustedCycling,
                keepPassiveMovement = keepPassiveMovementEnabled,
                healthMonitoringEnabled = healthMonitoringEnabled
            ),
            userHealthMonitoringDisabled = !healthMonitoringEnabled
        )
    }

    fun pressure(status: ClawHarkStatus): BatteryPressure {
        if (status.batteryCharging) return BatteryPressure.Charging
        val level = status.batteryLevel
        val drain = status.batteryDrainPercentPerHour
        return when {
            level != null && level <= 8 -> BatteryPressure.CriticalBattery
            drain != null && drain > RecorderBatteryLifePolicy.TARGET_MAX_DRAIN_PERCENT_PER_HOUR * 1.8 ->
                BatteryPressure.CriticalBattery
            level != null && level <= 20 -> BatteryPressure.LowBattery
            drain != null && drain > RecorderBatteryLifePolicy.TARGET_MAX_DRAIN_PERCENT_PER_HOUR ->
                BatteryPressure.ElevatedDrain
            else -> BatteryPressure.Normal
        }
    }

    private fun reason(
        pressure: BatteryPressure,
        agentUrgent: Boolean,
        micRecovery: Boolean,
        trustedCycling: Boolean,
        keepPassiveMovement: Boolean,
        healthMonitoringEnabled: Boolean
    ): String = buildList {
        add(pressure.name.replaceFirstChar { it.lowercaseChar() })
        if (!healthMonitoringEnabled) add(RecorderBatteryLifePolicy.USER_HEALTH_MONITORING_OFF_REASON)
        if (pressure == BatteryPressure.Charging) {
            add(RecorderBatteryLifePolicy.CHARGING_NON_MIC_SENSOR_SUPPRESSION_REASON)
        }
        if (agentUrgent) add("agent_priority_keeps_face_sync")
        if (trustedCycling) add("trusted_cycling_keeps_movement")
        if (!keepPassiveMovement && pressure != BatteryPressure.Normal && pressure != BatteryPressure.Charging) {
            add("passive_movement_deferred_for_16h")
        }
        if (micRecovery) add("mic_recovery_keeps_face_sync")
        add("agent_face_sync_30m_ceiling")
        add("drive_upload_30m_ceiling")
        add(RecordingUploadBudgetPolicy.STRATEGY)
        add("mic_never_disabled")
    }.joinToString("+")
}

object RecoveryEncodingPolicy {
    const val STARTUP_DELAY_MS = 60_000L
    const val CHARGING_POLL_INTERVAL_MS = 1_000L
    const val BATTERY_TRICKLE_MIN_PERCENT = 60
    const val BATTERY_TRICKLE_MIN_BACKLOG_AGE_MS = 60L * 60 * 1000L
    const val BATTERY_TRICKLE_COOLDOWN_MS = 2L * 60 * 60 * 1000L

    fun canEncode(
        pressure: BatteryPressure,
        micCapturing: Boolean,
        force: Boolean = false,
        batteryPercent: Int = -1,
        backlogAgeMs: Long = 0L,
        timeSinceLastBatteryAttemptMs: Long = 0L
    ): Boolean {
        if (force) return true
        if (!micCapturing) return false
        if (pressure == BatteryPressure.Charging) return true
        return pressure == BatteryPressure.Normal &&
            batteryPercent >= BATTERY_TRICKLE_MIN_PERCENT &&
            backlogAgeMs >= BATTERY_TRICKLE_MIN_BACKLOG_AGE_MS &&
            timeSinceLastBatteryAttemptMs >= BATTERY_TRICKLE_COOLDOWN_MS
    }

    fun canContinue(
        charging: Boolean,
        force: Boolean = false,
        batteryTrickle: Boolean = false,
        pressure: BatteryPressure = BatteryPressure.Normal,
        batteryPercent: Int = -1
    ): Boolean = force || charging || (
        batteryTrickle &&
            pressure == BatteryPressure.Normal &&
            batteryPercent >= BATTERY_TRICKLE_MIN_PERCENT
        )
}
