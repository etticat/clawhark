package ai.etti.clawhark

data class StressInsightSummary(
    val primaryDriver: String,
    val watchTitle: String,
    val highHeadline: String,
    val elevatedHeadline: String,
    val message: String
) {
    fun headlineForLevel(level: String): String {
        return when (level.lowercase()) {
            "high" -> highHeadline
            "elevated" -> elevatedHeadline
            else -> watchTitle
        }
    }

    fun withDisplayCopy(title: String?, headline: String?, message: String?): StressInsightSummary {
        if (primaryDriver == DRIVER_UNKNOWN) return this
        val explicitHeadline = headline.cleanStressInsightCopy()
        return copy(
            watchTitle = title.cleanStressInsightCopy() ?: watchTitle,
            highHeadline = explicitHeadline ?: highHeadline,
            elevatedHeadline = explicitHeadline ?: elevatedHeadline,
            message = message.cleanStressInsightCopy() ?: this.message
        )
    }

    companion object {
        const val DRIVER_HEART_RATE = "heart_rate"
        const val DRIVER_HRV = "hrv"
        const val DRIVER_EDA = "eda"
        const val DRIVER_MIXED = "heart_rate_hrv"
        const val DRIVER_HR_ONLY = "heart_rate_only"
        const val DRIVER_EXERCISE = "exercise_context"
        const val DRIVER_MOVEMENT = "movement_context"
        const val DRIVER_UNKNOWN = "unknown"

        fun from(status: ClawHarkStatus): StressInsightSummary {
            return from(status, status.stressDrivers)
        }

        fun from(status: ClawHarkStatus, nowMs: Long): StressInsightSummary {
            return from(status, HealthSignalFreshness.stressDrivers(status, nowMs))
        }

        private fun from(status: ClawHarkStatus, drivers: List<String>): StressInsightSummary {
            return fromComponents(
                drivers = drivers,
                heartRateScore = status.stressHeartRateScore,
                hrvScore = status.stressHrvScore,
                edaScore = status.stressEdaScore,
                heartRateWeight = status.stressHeartRateWeight,
                hrvWeight = status.stressHrvWeight,
                edaWeight = status.stressEdaWeight,
                hrOnlyFallback = status.stressHrOnlyFallback ||
                    drivers.contains(HR_ONLY_STRESS_DRIVER),
                hrvOnlyFallback = status.stressHrvOnlyFallback ||
                    drivers.contains(HRV_ONLY_STRESS_DRIVER),
                explicitPrimaryDriver = status.stressPrimaryDriver
            )
        }

        fun forStatusPresentation(status: ClawHarkStatus): StressInsightSummary {
            val fallback = from(status)
            return fallback.withDisplayCopy(
                title = status.stressInsightTitle,
                headline = status.stressInsightHeadline,
                message = status.stressInsightMessage
            )
        }

        fun forStatusPresentation(status: ClawHarkStatus, nowMs: Long): StressInsightSummary {
            val fallback = from(status, nowMs)
            return fallback.withDisplayCopy(
                title = status.stressInsightTitle,
                headline = status.stressInsightHeadline,
                message = status.stressInsightMessage
            )
        }

        fun fromEstimate(estimate: StressEstimate): StressInsightSummary {
            return fromComponents(
                drivers = estimate.drivers,
                heartRateScore = estimate.heartRateScore,
                hrvScore = estimate.hrvScore,
                edaScore = estimate.edaScore,
                heartRateWeight = estimate.heartRateWeight,
                hrvWeight = estimate.hrvWeight,
                edaWeight = estimate.edaWeight,
                hrOnlyFallback = estimate.hrOnlyFallback,
                hrvOnlyFallback = estimate.hrvOnlyFallback
            )
        }

        fun fromComponents(
            drivers: List<String>,
            heartRateScore: Double?,
            hrvScore: Double?,
            edaScore: Double? = null,
            heartRateWeight: Double?,
            hrvWeight: Double?,
            edaWeight: Double? = null,
            hrOnlyFallback: Boolean,
            hrvOnlyFallback: Boolean = false,
            explicitPrimaryDriver: String? = null
        ): StressInsightSummary {
            val derivedKey = primaryDriver(
                drivers = drivers,
                heartRateScore = heartRateScore,
                hrvScore = hrvScore,
                edaScore = edaScore,
                heartRateWeight = heartRateWeight,
                hrvWeight = hrvWeight,
                edaWeight = edaWeight,
                hrOnlyFallback = hrOnlyFallback,
                hrvOnlyFallback = hrvOnlyFallback
            )
            val key = if (derivedKey != DRIVER_UNKNOWN) {
                derivedKey
            } else {
                explicitPrimaryDriver?.takeIf(::isKnownPrimaryDriver) ?: DRIVER_UNKNOWN
            }
            alignmentSummary(key, drivers)?.let { return it }
            return when (key) {
                DRIVER_EXERCISE -> StressInsightSummary(
                    primaryDriver = key,
                    watchTitle = "Exercise context",
                    highHeadline = "Exercise context",
                    elevatedHeadline = "Exercise context",
                    message = "Stress scoring is paused because exercise can explain the body signal."
                )
                DRIVER_MOVEMENT -> StressInsightSummary(
                    primaryDriver = key,
                    watchTitle = "Movement context",
                    highHeadline = "Movement context",
                    elevatedHeadline = "Movement context",
                    message = "Stress scoring is paused because movement can explain the body signal."
                )
                DRIVER_HR_ONLY -> StressInsightSummary(
                    primaryDriver = key,
                    watchTitle = "HR stress",
                    highHeadline = "HR stress likely",
                    elevatedHeadline = "HR stress rising",
                    message = "Heart rate is elevated without movement context. Slow the next interaction down."
                )
                DRIVER_HRV -> StressInsightSummary(
                    primaryDriver = key,
                    watchTitle = "HRV stress",
                    highHeadline = "HRV stress likely",
                    elevatedHeadline = "HRV stress rising",
                    message = "Recovery signal is low. Reduce load, breathe slowly, and keep the next action simple."
                )
                DRIVER_EDA -> StressInsightSummary(
                    primaryDriver = key,
                    watchTitle = "EDA stress",
                    highHeadline = "EDA stress likely",
                    elevatedHeadline = "EDA stress rising",
                    message = "Skin conductance is elevated. Treat it as supporting body stress evidence."
                )
                DRIVER_MIXED -> StressInsightSummary(
                    primaryDriver = key,
                    watchTitle = "HR + HRV stress",
                    highHeadline = "HR + HRV stress",
                    elevatedHeadline = "HR + HRV stress",
                    message = "Heart rate and recovery signal are both stressed. Downshift before continuing."
                )
                DRIVER_HEART_RATE -> StressInsightSummary(
                    primaryDriver = key,
                    watchTitle = "HR stress",
                    highHeadline = "HR stress likely",
                    elevatedHeadline = "HR stress rising",
                    message = "Heart rate is carrying the stress signal. Check context and take the next minute slower."
                )
                else -> StressInsightSummary(
                    primaryDriver = DRIVER_UNKNOWN,
                    watchTitle = "Stress",
                    highHeadline = "Stress likely high",
                    elevatedHeadline = "Stress rising",
                    message = "Lower the load: exhale longer than inhale, name the next concrete action, then continue."
                )
            }
        }

        private fun alignmentSummary(key: String, drivers: List<String>): StressInsightSummary? {
            return when {
                drivers.contains("stress_signals_mixed_hrv_high") &&
                    key in setOf(DRIVER_HRV, DRIVER_MIXED) -> StressInsightSummary(
                    primaryDriver = key,
                    watchTitle = "HRV mixed",
                    highHeadline = "HRV strain, HR calm",
                    elevatedHeadline = "HRV strain rising",
                    message = "Recovery signal is low but heart rate does not agree. Treat this as body strain, not a full stress alert."
                )
                drivers.contains("stress_signals_mixed_hr_high") &&
                    key in setOf(DRIVER_HEART_RATE, DRIVER_HR_ONLY, DRIVER_MIXED) -> StressInsightSummary(
                        primaryDriver = key,
                        watchTitle = "HR mixed",
                        highHeadline = "HR up, HRV calm",
                        elevatedHeadline = "HR rising, HRV calm",
                        message = "Heart rate is elevated but HRV does not agree. Check context before treating it as stress."
                    )
                drivers.contains("stress_signals_time_offset") -> StressInsightSummary(
                    primaryDriver = key,
                    watchTitle = "Stress timing offset",
                    highHeadline = "Stress timing offset",
                    elevatedHeadline = "Stress timing offset",
                    message = "HR and HRV are close but not perfectly aligned. Treat this as useful caution, not a hard stress call."
                )
                drivers.contains("stress_signals_time_skewed") -> StressInsightSummary(
                    primaryDriver = key,
                    watchTitle = "Stress timing gap",
                    highHeadline = "Stress timing gap",
                    elevatedHeadline = "Stress timing gap",
                    message = "HR and HRV samples are not time-aligned. Use this as a caution signal until fresh data agrees."
                )
                else -> null
            }
        }

        private fun primaryDriver(
            drivers: List<String>,
            heartRateScore: Double?,
            hrvScore: Double?,
            edaScore: Double?,
            heartRateWeight: Double?,
            hrvWeight: Double?,
            edaWeight: Double?,
            hrOnlyFallback: Boolean,
            hrvOnlyFallback: Boolean
        ): String {
            if (drivers.any { it.startsWith("exercise_context") }) return DRIVER_EXERCISE
            if (drivers.any { it == "movement_context" || it == "movement_summary_active" }) return DRIVER_MOVEMENT
            if (hrOnlyFallback || drivers.contains(HR_ONLY_STRESS_DRIVER)) return DRIVER_HR_ONLY
            if (hrvOnlyFallback || drivers.contains(HRV_ONLY_STRESS_DRIVER)) return DRIVER_HRV

            val hrSignal = hasHeartRateStressSignal(drivers, heartRateScore)
            val hrvSignal = hasHrvStressSignal(drivers, hrvScore)
            val edaSignal = hasEdaStressSignal(drivers, edaScore)
            val hrContribution = contribution(heartRateScore, heartRateWeight)
            val hrvContribution = contribution(hrvScore, hrvWeight)
            val edaContribution = contribution(edaScore, edaWeight)

            return when {
                hrSignal && hrvSignal && kotlin.math.abs(hrContribution - hrvContribution) <= MIXED_CONTRIBUTION_MARGIN -> DRIVER_MIXED
                hrvSignal && hrvContribution > hrContribution + MIXED_CONTRIBUTION_MARGIN -> DRIVER_HRV
                hrSignal && hrContribution > hrvContribution + MIXED_CONTRIBUTION_MARGIN -> DRIVER_HEART_RATE
                hrvSignal && !hrSignal -> DRIVER_HRV
                hrSignal && !hrvSignal -> DRIVER_HEART_RATE
                edaSignal && !hrSignal && !hrvSignal -> DRIVER_EDA
                hrvContribution > 0.0 && hrvContribution >= hrContribution -> DRIVER_HRV
                hrContribution > 0.0 -> DRIVER_HEART_RATE
                edaContribution > 0.0 -> DRIVER_EDA
                else -> DRIVER_UNKNOWN
            }
        }

        private fun hasHeartRateStressSignal(drivers: List<String>, score: Double?): Boolean {
            if ((score ?: 0.0) >= STRESS_SIGNAL_SCORE) return true
            return drivers.any {
                it.startsWith("hr_above_baseline_") ||
                    it.startsWith("hr_above_recent_") ||
                    it.startsWith("hr_1m_avg_") ||
                    it.startsWith("hr_5m_avg_") ||
                    it.startsWith("hr_trend_up_")
            }
        }

        private fun hasHrvStressSignal(drivers: List<String>, score: Double?): Boolean {
            if ((score ?: 0.0) >= STRESS_SIGNAL_SCORE) return true
            return drivers.any {
                it.startsWith("hrv_below_baseline_") ||
                    it.startsWith("hrv_below_recent_") ||
                    it.startsWith("hrv_trend_down_") ||
                    it.startsWith("hrv_sdnn_low_") ||
                    it.startsWith("hrv_pnn50_low_")
            }
        }

        private fun hasEdaStressSignal(drivers: List<String>, score: Double?): Boolean {
            if ((score ?: 0.0) >= STRESS_SIGNAL_SCORE) return true
            return drivers.any {
                it.startsWith("eda_elevated_") ||
                    it.startsWith("eda_skin_conductance_")
            }
        }

        private fun contribution(score: Double?, weight: Double?): Double {
            return (score ?: 0.0).coerceIn(0.0, 100.0) *
                (weight ?: 0.0).coerceIn(0.0, 1.0)
        }

        private fun isKnownPrimaryDriver(value: String): Boolean {
            return value in setOf(
                DRIVER_HEART_RATE,
                DRIVER_HRV,
                DRIVER_EDA,
                DRIVER_MIXED,
                DRIVER_HR_ONLY,
                DRIVER_EXERCISE,
                DRIVER_MOVEMENT
            )
        }

        private const val HR_ONLY_STRESS_DRIVER = "hr_only_mature_sustained_signal"
        private const val HRV_ONLY_STRESS_DRIVER = "hrv_only_mature_sustained_signal"
        private const val STRESS_SIGNAL_SCORE = 55.0
        private const val MIXED_CONTRIBUTION_MARGIN = 10.0
    }
}

private fun String?.cleanStressInsightCopy(): String? {
    return this
        ?.replace(Regex("\\s+"), " ")
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
}
