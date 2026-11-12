package ai.etti.clawhark

import java.util.Locale

enum class WatchFamily {
    Pixel,
    Samsung,
    GenericWear,
    Unknown
}

enum class CapabilityState {
    Proven,
    Expected,
    Blocked,
    Unavailable,
    Unknown
}

data class WatchCapabilityProfile(
    val family: WatchFamily,
    val microphone: CapabilityState,
    val driveSync: CapabilityState,
    val liveHeartRate: CapabilityState,
    val liveHrv: CapabilityState,
    val movement: CapabilityState,
    val driveBackgroundImages: CapabilityState,
    val blockers: List<String>
)

object WatchCapabilityLayer {
    fun profile(status: ClawHarkStatus): WatchCapabilityProfile {
        val family = family(status)
        return WatchCapabilityProfile(
            family = family,
            microphone = microphone(status),
            driveSync = drive(status),
            liveHeartRate = liveHeartRate(status),
            liveHrv = liveHrv(status, family),
            movement = movement(status),
            driveBackgroundImages = driveBackground(status),
            blockers = blockers(status)
        )
    }

    private fun family(status: ClawHarkStatus): WatchFamily {
        val identity = listOfNotNull(
            status.watchManufacturer,
            status.watchBrand,
            status.watchModel,
            status.watchDevice
        ).joinToString(" ").lowercase(Locale.US)
        return when {
            identity.contains("samsung") || identity.contains("sm-r") -> WatchFamily.Samsung
            identity.contains("pixel") -> WatchFamily.Pixel
            status.androidSdkInt != null -> WatchFamily.GenericWear
            else -> WatchFamily.Unknown
        }
    }

    private fun microphone(status: ClawHarkStatus): CapabilityState {
        val mic = MicExecutionContract.evaluate(status)
        return when {
            mic.capturing && mic.state == MicContractState.Capturing -> CapabilityState.Proven
            mic.capturing -> CapabilityState.Expected
            mic.blocksAgent -> CapabilityState.Blocked
            else -> CapabilityState.Unknown
        }
    }

    private fun drive(status: ClawHarkStatus): CapabilityState {
        return when {
            status.driveLastSuccess == true -> CapabilityState.Proven
            status.driveAccountEmail != null || status.driveAccountPermissionId != null -> CapabilityState.Expected
            status.driveLastSuccess == false -> CapabilityState.Blocked
            else -> CapabilityState.Unknown
        }
    }

    private fun liveHeartRate(status: ClawHarkStatus): CapabilityState {
        return when {
            status.heartRateAvailable && status.heartRateBpm != null -> CapabilityState.Proven
            status.healthServicesPassiveDataTypes.any { it.contains("HeartRate", ignoreCase = true) } ||
                status.healthServicesMeasureDataTypes.any { it.contains("HeartRate", ignoreCase = true) } ->
                CapabilityState.Expected
            status.heartRateAvailabilityReason?.contains("permission", ignoreCase = true) == true ->
                CapabilityState.Blocked
            else -> CapabilityState.Unknown
        }
    }

    private fun liveHrv(status: ClawHarkStatus, family: WatchFamily): CapabilityState {
        return when {
            status.hrvAvailable && status.hrvRmssdMs != null -> CapabilityState.Proven
            status.samsungHeartRateTrackerStarted == true ||
                status.samsungHealthSensorStartedTrackerTypes.any { it.contains("HEART_RATE", ignoreCase = true) } ->
                CapabilityState.Expected
            status.samsungHealthConnectionErrorName != null ||
                status.samsungHealthSensorTrackerStartErrors.isNotEmpty() ->
                CapabilityState.Blocked
            status.rawHeartBeatSensorAvailable == true -> CapabilityState.Expected
            family == WatchFamily.Pixel && status.rawHeartBeatSensorAvailable == false -> CapabilityState.Unavailable
            else -> CapabilityState.Unknown
        }
    }

    private fun movement(status: ClawHarkStatus): CapabilityState {
        return when {
            status.movementActive ||
                status.passiveActivityAvailable ||
                status.dailyMetricsAvailable -> CapabilityState.Proven
            status.healthServicesPassiveDataTypes.isNotEmpty() -> CapabilityState.Expected
            else -> CapabilityState.Unknown
        }
    }

    private fun driveBackground(status: ClawHarkStatus): CapabilityState {
        return when {
            status.watchfaceVersionAligned && drive(status) == CapabilityState.Proven -> CapabilityState.Proven
            status.watchfacePackageInstalled && drive(status) != CapabilityState.Blocked -> CapabilityState.Expected
            status.watchfacePackageInstalled -> CapabilityState.Blocked
            else -> CapabilityState.Unavailable
        }
    }

    private fun blockers(status: ClawHarkStatus): List<String> = buildList {
        if (MicExecutionContract.evaluate(status).blocksAgent) add("mic_contract_${MicExecutionContract.evaluate(status).reason}")
        if (status.driveLastSuccess == false) add("drive_${status.driveLastErrorKind ?: "failed"}")
        if (status.samsungHealthConnectionErrorName != null) add("samsung_${status.samsungHealthConnectionErrorName}")
        if (status.samsungHealthSensorTrackerStartErrors.isNotEmpty()) add("samsung_tracker_start_errors")
        if (!status.watchfaceVersionAligned && status.watchfacePackageInstalled) add("watchface_version_mismatch")
        if (!status.watchfacePackageInstalled) add("watchface_missing")
    }
}

