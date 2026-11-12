package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class SamsungHealthSensorSupportTest {
    private class FakeHealthTrackerException(
        private val code: Int,
        private val resolution: Boolean
    ) {
        fun getErrorCode(): Int = code
        fun hasResolution(): Boolean = resolution
        override fun toString(): String = "FakeHealthTrackerException(code=$code)"
    }

    @Test
    fun detectsSamsungWatchNames() {
        assertTrue(
            SamsungHealthSensorPolicy.isLikelySamsungDevice(
                manufacturer = "samsung",
                brand = "samsung",
                model = "SM-R920 Galaxy Watch5 Pro"
            )
        )
        assertTrue(
            SamsungHealthSensorPolicy.isLikelySamsungDevice(
                manufacturer = "Google",
                brand = "Wear OS",
                model = "Galaxy Watch8"
            )
        )
        assertFalse(
            SamsungHealthSensorPolicy.isLikelySamsungDevice(
                manufacturer = "Google",
                brand = "google",
                model = "Pixel Watch 3"
            )
        )
    }

    @Test
    fun samsungPermissionPolicyMatchesTargetSdkBoundary() {
        assertEquals(
            listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
            SamsungHealthSensorPolicy.coreHeartRatePermissions(sdkInt = 36, targetSdkInt = 33)
        )
        assertEquals(
            listOf(HealthPermissionPolicy.PERMISSION_BODY_SENSORS),
            SamsungHealthSensorPolicy.advancedSensorPermissions(sdkInt = 36, targetSdkInt = 33)
        )
        assertEquals(
            listOf(
                HealthPermissionPolicy.PERMISSION_READ_HEART_RATE,
                SamsungHealthSensorPolicy.PERMISSION_READ_ADDITIONAL_HEALTH_DATA
            ),
            SamsungHealthSensorPolicy.optionalRuntimePermissions(sdkInt = 36, targetSdkInt = 36)
        )
    }

    @Test
    fun mainActivityRequestsSamsungSensorPermissionsAsOptionalWatchSetup() {
        val source = File("src/main/java/ai/etti/clawhark/MainActivity.kt").readText()
        val optionalBlock = source.substringAfter("private fun missingOptionalHealthPermissions()")
            .substringBefore("private fun requiredRuntimePermissions()")

        assertTrue(optionalBlock.contains("RuntimePermissionPolicy.optionalHealthPermissions("))
        assertTrue(optionalBlock.contains("SamsungHealthSensorPolicy.isLikelySamsungDevice()"))
        assertTrue(optionalBlock.contains("SamsungHealthSensorPolicy.optionalRuntimePermissions("))
        assertTrue(optionalBlock.contains("basePermissions + samsungPermissions"))
        assertTrue(optionalBlock.contains("ActivityCompat.checkSelfPermission(this, it)"))
    }

    @Test
    fun samsungRuntimeTrackingRequiresPackagedSdkAndPermissionFailuresClearAllSamsungTrackers() {
        val source = File("src/main/java/ai/etti/clawhark/SamsungHealthSensorSupport.kt").readText()
        val canTrackVitalsBody = source.substringAfter("fun canTrackVitals(): Boolean")
            .substringBefore("fun start(")
        val unsupportedBody = source.substringAfter("fun appendUnsupportedDeviceSnapshot()")
            .substringBefore("fun canTrackVitals()")
        val startSignatureAndBody = source.substringAfter("fun start(")
            .substringBefore("fun stop()")
        val missingCoreBlock = source.substringAfter("if (missingCore.isNotEmpty()) {")
            .substringBefore("try {")

        assertTrue(canTrackVitalsBody.contains("SamsungReflectionClasses.isSdkPresent()"))
        assertTrue(canTrackVitalsBody.contains("shouldProbe() && SamsungReflectionClasses.isSdkPresent()"))
        assertTrue(source.contains("return SamsungHealthSensorPolicy.isLikelySamsungDevice()"))
        assertFalse(source.contains("return SamsungHealthSensorPolicy.isLikelySamsungDevice() || SamsungReflectionClasses.isSdkPresent()"))
        assertTrue(unsupportedBody.contains("sdkAvailable = false"))
        assertTrue(unsupportedBody.contains("connected = false"))
        assertTrue(unsupportedBody.contains("not_samsung_device"))
        assertTrue(source.contains("val classes = if (sdkAvailable) SamsungReflectionClasses.load() else null"))
        assertTrue(startSignatureAndBody.contains("heartRateTrackingEnabled: Boolean = !diagnosticsOnly"))
        assertTrue(startSignatureAndBody.contains("edaTrackingEnabled: Boolean = !diagnosticsOnly"))
        assertTrue(startSignatureAndBody.contains("this.heartRateTrackingEnabled = heartRateTrackingEnabled"))
        assertTrue(startSignatureAndBody.contains("this.edaTrackingEnabled = edaTrackingEnabled"))
        assertTrue(missingCoreBlock.contains("appendHeartRateTrackerUnavailable(reason)"))
        assertTrue(missingCoreBlock.contains("appendEdaTrackerUnavailable(reason)"))
    }

    @Test
    fun samsungReflectionLoaderUsesExpectedSdkClassesKeysAndDataPointMethods() {
        val classes = SamsungReflectionClasses.load(::fakeSamsungClass)!!

        assertTrue(SamsungReflectionClasses.isSdkPresent(::fakeSamsungClass))
        assertTrue(classes.missingHeartRateContinuousKeys().isEmpty())
        assertTrue(classes.missingEdaContinuousKeys().isEmpty())
        assertEquals(FakeHealthTrackerType.HEART_RATE_CONTINUOUS, classes.trackerType("HEART_RATE_CONTINUOUS"))
        assertEquals(FakeHealthTrackerType.EDA_CONTINUOUS, classes.trackerType("EDA_CONTINUOUS"))
        assertNull(classes.trackerType("PPG_CONTINUOUS"))
        assertEquals(listOf("EDA_CONTINUOUS", "HEART_RATE_CONTINUOUS"), classes.sdkTrackerTypes)
        assertEquals(
            listOf(
                "HeartRateSet.HEART_RATE",
                "HeartRateSet.HEART_RATE_STATUS",
                "HeartRateSet.IBI_LIST",
                "HeartRateSet.IBI_STATUS_LIST"
            ),
            classes.heartRateContinuousValueKeys
        )
        assertEquals(listOf("EdaSet.SKIN_CONDUCTANCE", "EdaSet.STATUS"), classes.edaContinuousValueKeys)
        assertTrue(classes.sdkValueKeys.contains("HeartRateSet.IBI_LIST"))
        assertTrue(classes.sdkValueKeys.contains("EdaSet.SKIN_CONDUCTANCE"))

        val point = FakeSamsungDataPoint(
            timestamp = 1_234_567L,
            values = mapOf(
                FakeHeartRateSet.HEART_RATE to 72.0,
                FakeHeartRateSet.HEART_RATE_STATUS to 1,
                FakeHeartRateSet.IBI_LIST to listOf(900, "1000"),
                FakeHeartRateSet.IBI_STATUS_LIST to listOf(0, -1),
                FakeEdaSet.SKIN_CONDUCTANCE to "2.5",
                FakeEdaSet.STATUS to 0
            )
        )

        assertEquals(1_234_567L, classes.timestamp(point))
        assertEquals(72.0, classes.value(point, classes.heartRateKey))
        assertEquals(1, classes.value(point, classes.heartRateStatusKey))
        assertEquals(listOf(900, "1000"), classes.value(point, classes.ibiListKey))
        assertEquals(listOf(0, -1), classes.value(point, classes.ibiStatusListKey))
        assertEquals("2.5", classes.value(point, classes.edaConductanceKey))
        assertEquals(0, classes.value(point, classes.edaStatusKey))
    }

    @Test
    fun samsungTimestampNormalizerKeepsPlausibleEpochMillisAndReportsBadClockValues() {
        val nowMs = 1_779_000_000_000L
        val elapsedRealtimeMs = 24 * 60 * 60 * 1000L
        val epochMs = nowMs - 1_500L

        val epoch = SamsungHealthSensorTimestampNormalizer.normalize(
            rawTimestamp = epochMs,
            nowMs = nowMs,
            elapsedRealtimeMs = elapsedRealtimeMs
        )
        val future = SamsungHealthSensorTimestampNormalizer.normalize(
            rawTimestamp = nowMs + 10 * 60 * 1000L,
            nowMs = nowMs,
            elapsedRealtimeMs = elapsedRealtimeMs
        )
        val missing = SamsungHealthSensorTimestampNormalizer.normalize(
            rawTimestamp = 0L,
            nowMs = nowMs,
            elapsedRealtimeMs = elapsedRealtimeMs
        )

        assertEquals(epochMs, epoch.atMs)
        assertEquals(epochMs, epoch.rawTimestamp)
        assertEquals("epoch_ms", epoch.mode)
        assertEquals(nowMs + 10 * 60 * 1000L, future.atMs)
        assertEquals("epoch_ms_out_of_range", future.mode)
        assertEquals(0L, missing.atMs)
        assertEquals("missing", missing.mode)
    }

    @Test
    fun samsungTimestampNormalizerConvertsBootRelativeMillisMicrosAndNanos() {
        val nowMs = 1_779_000_000_000L
        val elapsedRealtimeMs = 86_400_000L
        val monotonicMs = elapsedRealtimeMs - 7_500L

        val millis = SamsungHealthSensorTimestampNormalizer.normalize(
            rawTimestamp = monotonicMs,
            nowMs = nowMs,
            elapsedRealtimeMs = elapsedRealtimeMs
        )
        val micros = SamsungHealthSensorTimestampNormalizer.normalize(
            rawTimestamp = monotonicMs * 1_000L + 999L,
            nowMs = nowMs,
            elapsedRealtimeMs = elapsedRealtimeMs
        )
        val nanos = SamsungHealthSensorTimestampNormalizer.normalize(
            rawTimestamp = monotonicMs * 1_000_000L + 999_999L,
            nowMs = nowMs,
            elapsedRealtimeMs = elapsedRealtimeMs
        )

        assertEquals(nowMs - 7_500L, millis.atMs)
        assertEquals("elapsed_realtime_ms", millis.mode)
        assertEquals(nowMs - 7_500L, micros.atMs)
        assertEquals("elapsed_realtime_us", micros.mode)
        assertEquals(nowMs - 7_500L, nanos.atMs)
        assertEquals("elapsed_realtime_ns", nanos.mode)
    }

    @Test
    fun samsungReflectionLoaderReportsMissingOptionalValueKeyFamilies() {
        val classes = SamsungReflectionClasses.load { name ->
            if (
                name == "com.samsung.android.service.health.tracking.data.ValueKey\$HeartRateSet" ||
                name == "com.samsung.android.service.health.tracking.data.ValueKey\$EdaSet"
            ) {
                null
            } else {
                fakeSamsungClass(name)
            }
        }!!

        assertEquals(
            listOf("HEART_RATE", "HEART_RATE_STATUS", "IBI_LIST", "IBI_STATUS_LIST"),
            classes.missingHeartRateContinuousKeys()
        )
        assertEquals(listOf("SKIN_CONDUCTANCE"), classes.missingEdaContinuousKeys())
        assertNull(classes.value(FakeSamsungDataPoint(1L, emptyMap()), classes.heartRateKey))
    }

    @Test
    fun heartRateContinuousHandlerLogsAllSamsungSdkValueKeysBeforeDerivingStressInputs() {
        val source = File("src/main/java/ai/etti/clawhark/SamsungHealthSensorSupport.kt").readText()
        val handlerBody = source.substringAfter("private fun handleHeartRateData(")
            .substringBefore("private fun appendHeartRateContinuousDiagnosticSample(")
        val diagnosticBody = source.substringAfter("private fun appendHeartRateContinuousDiagnosticSample(")
            .substringBefore("private fun resetHeartRateContinuousDiagnostics()")

        assertTrue(handlerBody.contains("classes.normalizedTimestamp(point, nowMs, elapsedRealtimeMs)"))
        assertTrue(handlerBody.contains("classes.value(point, classes.heartRateKey)?.asDouble()"))
        assertTrue(handlerBody.contains("classes.value(point, classes.heartRateStatusKey)?.asInt()"))
        assertTrue(handlerBody.contains("classes.value(point, classes.ibiListKey).asIntList()"))
        assertTrue(handlerBody.contains("classes.value(point, classes.ibiStatusListKey).asIntList()"))
        assertTrue(handlerBody.contains("appendHeartRateContinuousDiagnosticSample("))
        assertTrue(handlerBody.contains("rawTimestamp = timestamp.rawTimestamp"))
        assertTrue(handlerBody.contains("timestampMode = timestamp.mode"))
        assertTrue(handlerBody.contains("appendHeartRateContinuousAvailability("))
        assertTrue(handlerBody.contains("store.appendHeartRate("))
        assertTrue(handlerBody.contains("store.appendHrvRmssd("))
        assertTrue(diagnosticBody.contains("heartRateContinuousSamplesSeen += 1"))
        assertTrue(diagnosticBody.contains("heartRateContinuousIbiSamplesSeen += 1"))
        assertTrue(diagnosticBody.contains("SamsungHeartRateContinuousCapturePolicy.captureReason("))
        assertTrue(diagnosticBody.contains("hasIbiPacket = ibiList.isNotEmpty()"))
        assertTrue(diagnosticBody.contains("diagnosticDue = diagnosticDue"))
        assertTrue(diagnosticBody.contains(") ?: return"))
        assertFalse(diagnosticBody.contains("-> \"ibi_packet\""))
        assertTrue(diagnosticBody.contains("rawTimestamp = rawTimestamp"))
        assertTrue(diagnosticBody.contains("timestampMode = timestampMode"))
        assertTrue(diagnosticBody.contains("SAMSUNG_HEART_RATE_CONTINUOUS_DIAGNOSTIC_INTERVAL_MS"))
        assertTrue(diagnosticBody.contains("store.appendSamsungHeartRateContinuousSample("))
        assertTrue(diagnosticBody.contains("store.appendAvailability(\"hrv_rmssd\""))
        assertTrue(diagnosticBody.contains("samsungHeartRateStatusLabel(hrStatus)"))
        assertTrue(diagnosticBody.contains("samsungHeartRateContinuousHrvAvailabilityReason("))
        assertTrue(source.contains("SAMSUNG_HEART_RATE_CONTINUOUS_HRV_EMIT_INTERVAL_MS"))
        listOf(
            "ValueKey\\${'$'}AccelerometerSet",
            "ValueKey\\${'$'}BiaSet",
            "ValueKey\\${'$'}EcgSet",
            "ValueKey\\${'$'}EdaSet",
            "ValueKey\\${'$'}HeartRateSet",
            "ValueKey\\${'$'}MfBiaSet",
            "ValueKey\\${'$'}PpgGreenSet",
            "ValueKey\\${'$'}PpgIrSet",
            "ValueKey\\${'$'}PpgRedSet",
            "ValueKey\\${'$'}PpgSet",
            "ValueKey\\${'$'}SkinTemperatureSet",
            "ValueKey\\${'$'}SpO2Set",
            "ValueKey\\${'$'}SweatLossSet"
        ).forEach { valueKeyClass ->
            assertTrue(source.contains(valueKeyClass))
        }
    }

    @Test
    fun samsungHeartRateContinuousRawPacketEvidenceIsCappedToDiagnosticCadence() {
        assertEquals(
            "diagnostic_ibi_packet",
            SamsungHeartRateContinuousCapturePolicy.captureReason(hasIbiPacket = true, diagnosticDue = true)
        )
        assertEquals(
            "diagnostic",
            SamsungHeartRateContinuousCapturePolicy.captureReason(hasIbiPacket = false, diagnosticDue = true)
        )
        assertNull(
            SamsungHeartRateContinuousCapturePolicy.captureReason(hasIbiPacket = true, diagnosticDue = false)
        )
        assertNull(
            SamsungHeartRateContinuousCapturePolicy.captureReason(hasIbiPacket = false, diagnosticDue = false)
        )
    }

    @Test
    fun samsungReflectionLoaderReturnsNullWhenRequiredSdkClassIsMissing() {
        assertNull(
            SamsungReflectionClasses.load { name ->
                if (name == "com.samsung.android.service.health.tracking.HealthTracker\$TrackerEventListener") {
                    null
                } else {
                    fakeSamsungClass(name)
                }
            }
        )
    }

    @Test
    fun connectionFailureMapsSamsungHealthPlatformResolutionCodes() {
        val notInstalled = SamsungHealthSensorConnectionFailure.from(
            FakeHealthTrackerException(code = 0, resolution = true)
        )
        val oldPlatform = SamsungHealthSensorConnectionFailure.from(
            FakeHealthTrackerException(code = 1, resolution = true)
        )
        val unknown = SamsungHealthSensorConnectionFailure.from(
            FakeHealthTrackerException(code = 7, resolution = false)
        )
        val generic = SamsungHealthSensorConnectionFailure.from(null)
        val ended = SamsungHealthSensorConnectionFailure.connectionEnded()

        assertEquals(0, notInstalled.errorCode)
        assertEquals("health_platform_package_not_installed", notInstalled.errorName)
        assertEquals(true, notInstalled.resolutionAvailable)
        assertTrue(notInstalled.summary.contains("health_platform_package_not_installed"))
        assertTrue(notInstalled.summary.contains("resolution_available=true"))
        assertTrue(notInstalled.summary.contains("FakeHealthTrackerException"))

        assertEquals(1, oldPlatform.errorCode)
        assertEquals("health_platform_old_version", oldPlatform.errorName)
        assertEquals(true, oldPlatform.resolutionAvailable)
        assertTrue(oldPlatform.summary.contains("health_platform_old_version"))

        assertEquals(7, unknown.errorCode)
        assertEquals("health_platform_error_7", unknown.errorName)
        assertEquals(false, unknown.resolutionAvailable)
        assertTrue(unknown.summary.contains("resolution_available=false"))

        assertNull(generic.errorCode)
        assertEquals("health_platform_connection_failed", generic.errorName)
        assertEquals(false, generic.resolutionAvailable)
        assertEquals(
            "health_platform_connection_failed; resolution_available=false; connection failed",
            generic.summary
        )

        assertNull(ended.errorCode)
        assertEquals("health_platform_connection_ended", ended.errorName)
        assertEquals(false, ended.resolutionAvailable)
        assertTrue(ended.summary.contains("connection ended"))
    }

    @Test
    fun trackerRuntimeErrorKeepsTrackerTypeAndCodeForDriveDiagnostics() {
        val error = SamsungHealthSensorTrackerRuntimeError.from(
            trackerType = "HEART_RATE_CONTINUOUS",
            args = listOf(FakeHealthTrackerException(code = 42, resolution = false), "sample paused")
        )
        val generic = SamsungHealthSensorTrackerRuntimeError.from(
            trackerType = "EDA_CONTINUOUS",
            args = emptyList()
        )

        assertEquals("HEART_RATE_CONTINUOUS", error.trackerType)
        assertEquals(42, error.errorCode)
        assertEquals("tracker_error_42", error.errorName)
        assertTrue(error.summary.contains("tracker_error_42"))
        assertTrue(error.summary.contains("FakeHealthTrackerException(code=42)"))
        assertTrue(error.summary.contains("sample paused"))

        assertEquals("EDA_CONTINUOUS", generic.trackerType)
        assertNull(generic.errorCode)
        assertNull(generic.errorName)
        assertEquals("tracker_error; tracker error", generic.summary)
    }

    @Test
    fun samsungHeartRateStatusLabelsFeedHeartRateQualityGateConservatively() {
        assertEquals("SAMSUNG_STATUS_SUCCESS", samsungHeartRateStatusLabel(1))
        assertNull(HealthMetricsMath.heartRateAccuracyRejectionReason(samsungHeartRateStatusLabel(1)))
        assertNull(HealthMetricsMath.heartRateAccuracyRejectionReason(samsungHeartRateStatusLabel(null)))

        assertEquals(
            "no_sensor_contact",
            HealthMetricsMath.heartRateAccuracyRejectionReason(samsungHeartRateStatusLabel(-3))
        )
        assertEquals(
            "low_accuracy",
            HealthMetricsMath.heartRateAccuracyRejectionReason(samsungHeartRateStatusLabel(-10))
        )
        assertEquals(
            "low_accuracy",
            HealthMetricsMath.heartRateAccuracyRejectionReason(samsungHeartRateStatusLabel(-8))
        )
        listOf(-2, -999, 0, -123, 2).forEach { status ->
            assertEquals(
                "Samsung status $status should not be accepted as clean HR",
                "unreliable_accuracy",
                HealthMetricsMath.heartRateAccuracyRejectionReason(samsungHeartRateStatusLabel(status))
            )
        }
    }

    @Test
    fun samsungHeartRateContinuousHrvAvailabilityReasonNamesLiveTrackerBlockers() {
        assertEquals(
            "no sensor contact",
            samsungHeartRateContinuousHrvAvailabilityReason(
                hrStatus = -3,
                ibiList = emptyList(),
                ibiStatusList = emptyList(),
                ibiSamplesSeen = 0,
                recentAcceptedHrv = false
            )
        )
        assertEquals(
            "IBI status error",
            samsungHeartRateContinuousHrvAvailabilityReason(
                hrStatus = 1,
                ibiList = listOf(720, 760),
                ibiStatusList = listOf(0, -1),
                ibiSamplesSeen = 4,
                recentAcceptedHrv = false
            )
        )
        assertEquals(
            "warming up IBI window",
            samsungHeartRateContinuousHrvAvailabilityReason(
                hrStatus = 1,
                ibiList = listOf(720),
                ibiStatusList = listOf(0),
                ibiSamplesSeen = 1,
                recentAcceptedHrv = false
            )
        )
        assertEquals(
            "waiting for IBI samples",
            samsungHeartRateContinuousHrvAvailabilityReason(
                hrStatus = 1,
                ibiList = emptyList(),
                ibiStatusList = emptyList(),
                ibiSamplesSeen = 5,
                recentAcceptedHrv = false
            )
        )
        assertNull(
            samsungHeartRateContinuousHrvAvailabilityReason(
                hrStatus = 1,
                ibiList = emptyList(),
                ibiStatusList = emptyList(),
                ibiSamplesSeen = 5,
                recentAcceptedHrv = true
            )
        )
    }

    @Test
    fun ibiAccumulatorBuildsRmssdFromSamsungIbiBatch() {
        val accumulator = SamsungIbiHrvAccumulator()
        val ibi = List(12) { listOf(980, 1_020) }.flatten()

        val result = accumulator.onIbiList(
            ibiMs = ibi,
            status = List(ibi.size) { 0 },
            atMs = 1_000_000L
        )

        assertTrue(result is SamsungIbiHrvResult.Accepted)
        val estimate = (result as SamsungIbiHrvResult.Accepted).estimate
        assertEquals(24, estimate.cleanRrCount)
        assertEquals(24, estimate.rawRrCount)
        assertEquals(0, estimate.lowConfidenceRrCount)
        assertTrue(estimate.rmssdMs > 0.0)
        assertTrue(estimate.quality > 0.0)
    }

    @Test
    fun ibiAccumulatorAnchorsVariableSamsungIbiBatchAtDataPointTimestamp() {
        val accumulator = SamsungIbiHrvAccumulator()
        val ibi = List(12) { listOf(860, 1_040) }.flatten()

        val result = accumulator.onIbiList(
            ibiMs = ibi,
            status = List(ibi.size) { 0 },
            atMs = 1_000_000L
        )

        assertTrue(result is SamsungIbiHrvResult.Accepted)
        val accepted = result as SamsungIbiHrvResult.Accepted
        assertEquals(1_000_000L, accepted.atMs)
        assertEquals(1_000_000L, accepted.estimate.windowEndMs)
        assertEquals(1_000_000L - ibi.sum(), accepted.estimate.windowStartMs)
    }

    @Test
    fun ibiAccumulatorRejectsLowConfidenceSamsungIbiWindow() {
        val accumulator = SamsungIbiHrvAccumulator()
        val ibi = List(24) { 1_000 }

        val result = accumulator.onIbiList(
            ibiMs = ibi,
            status = List(ibi.size) { -1 },
            atMs = 1_000_000L
        )

        assertTrue(result is SamsungIbiHrvResult.Rejected)
        val rejected = result as SamsungIbiHrvResult.Rejected
        assertEquals("insufficient_clean_rr", rejected.reason)
        assertEquals(0, rejected.windowQuality.cleanRrCount)
        assertEquals(24, rejected.windowQuality.rawRrCount)
        assertEquals(24, rejected.windowQuality.lowConfidenceRrCount)
    }

    @Test
    fun ibiAccumulatorAcceptsCleanSamsungBatchAfterSparseSensorGap() {
        val accumulator = SamsungIbiHrvAccumulator()
        val first = accumulator.onIbiList(
            ibiMs = List(24) { 1_000 },
            status = List(24) { 0 },
            atMs = 1_000_000L
        )
        assertTrue(first is SamsungIbiHrvResult.Accepted)

        val ibi = List(12) { listOf(980, 1_020) }.flatten()
        val result = accumulator.onIbiList(
            ibiMs = ibi,
            status = List(ibi.size) { 0 },
            atMs = 1_600_000L
        )

        assertTrue(result is SamsungIbiHrvResult.Accepted)
        val accepted = result as SamsungIbiHrvResult.Accepted
        assertEquals(24, accepted.estimate.cleanRrCount)
        assertEquals(1_600_000L, accepted.estimate.windowEndMs)
    }

    @Test
    fun ibiAccumulatorCarriesShortCleanRunsAcrossNormalSparseSamsungCallbackGap() {
        val accumulator = SamsungIbiHrvAccumulator(hrvEmitIntervalMs = 1_000L)

        assertNull(
            accumulator.onIbiList(
                ibiMs = listOf(980, 1_020, 1_000),
                status = List(3) { 0 },
                atMs = 1_000_000L
            )
        )

        val result = accumulator.onIbiList(
            ibiMs = listOf(990, 1_010),
            status = List(2) { 0 },
            atMs = 1_061_000L
        )

        assertTrue(result is SamsungIbiHrvResult.Accepted)
        val accepted = result as SamsungIbiHrvResult.Accepted
        assertEquals(5, accepted.estimate.cleanRrCount)
        assertEquals(5, accepted.estimate.rawRrCount)
        assertEquals(1_061_000L, accepted.atMs)
        assertTrue(accepted.estimate.quality in 0.10..0.82)
    }

    @Test
    fun ibiAccumulatorAcceptsMathematicalFloorAsLowConfidenceHrv() {
        val accumulator = SamsungIbiHrvAccumulator()

        val result = accumulator.onIbiList(
            ibiMs = listOf(620, 640, 660, 680),
            status = List(4) { 0 },
            atMs = 1_000_000L
        )

        assertTrue(result is SamsungIbiHrvResult.Accepted)
        val accepted = result as SamsungIbiHrvResult.Accepted
        assertEquals(4, accepted.estimate.cleanRrCount)
        assertEquals(4, accepted.estimate.rawRrCount)
        assertEquals(0, accepted.estimate.lowConfidenceRrCount)
        assertEquals(2_600.0, accepted.estimate.windowMs, 0.001)
        assertEquals(1_000_000L, accepted.atMs)
        assertEquals(1_000_000L, accepted.estimate.windowEndMs)
        assertTrue(accepted.estimate.rmssdMs > 0.0)
        assertTrue(accepted.estimate.quality in 0.10..0.55)
        assertTrue(HealthMetricsMath.isHrvSampleQualityUsable(accepted.estimate.quality))
        assertFalse(HealthMetricsMath.isHrvSampleQualityDisplayable(accepted.estimate.quality))
    }

    @Test
    fun ibiAccumulatorDoesNotEmitHardResetRejectionForTinySparseCallbackGap() {
        val accumulator = SamsungIbiHrvAccumulator(hrvEmitIntervalMs = 1_000L)

        assertNull(
            accumulator.onIbiList(
                ibiMs = listOf(1_000),
                status = listOf(0),
                atMs = 1_000_000L
            )
        )

        val result = accumulator.onIbiList(
            ibiMs = listOf(1_000),
            status = listOf(0),
            atMs = 1_061_000L
        )

        assertNull(result)
    }

    @Test
    fun ibiAccumulatorDoesNotCarryShortCleanRunAcrossLargeSparseGap() {
        val accumulator = SamsungIbiHrvAccumulator(
            hrvEmitIntervalMs = 1_000L,
            resetRejectionEmitIntervalMs = 0L
        )

        assertNull(
            accumulator.onIbiList(
                ibiMs = listOf(980, 1_020, 1_000),
                status = List(3) { 0 },
                atMs = 1_000_000L
            )
        )

        val result = accumulator.onIbiList(
            ibiMs = listOf(990, 1_010),
            status = List(2) { 0 },
            atMs = 1_200_000L
        )

        assertTrue(result is SamsungIbiHrvResult.Rejected)
        val rejected = result as SamsungIbiHrvResult.Rejected
        assertEquals("sensor_gap_reset", rejected.reason)
        assertEquals(3, rejected.windowQuality.rawRrCount)
        assertEquals("sensor_gap_reset", rejected.windowQuality.rejectionReason)
    }

    @Test
    fun ibiAccumulatorEmitsValidWindowBeforeSparseSensorGapReset() {
        val accumulator = SamsungIbiHrvAccumulator(hrvEmitIntervalMs = 1_000L)
        val cleanWindow = List(22) { listOf(900, 940) }.flatten()
        val first = accumulator.onIbiList(
            ibiMs = cleanWindow,
            status = List(cleanWindow.size) { 0 },
            atMs = 1_000_000L
        )
        assertTrue(first is SamsungIbiHrvResult.Accepted)

        val result = accumulator.onIbiList(
            ibiMs = listOf(950),
            status = listOf(0),
            atMs = 1_600_000L
        )

        assertTrue(result is SamsungIbiHrvResult.Accepted)
        val accepted = result as SamsungIbiHrvResult.Accepted
        assertTrue(accepted.estimate.cleanRrCount >= 24)
        assertEquals(1_000_000L, accepted.atMs)
        assertEquals(1_000_000L, accepted.estimate.windowEndMs)
        assertTrue(accepted.estimate.quality > 0.55)
    }

    @Test
    fun ibiAccumulatorExtractsCleanHrvFromMixedConfidenceSamsungPacket() {
        val accumulator = SamsungIbiHrvAccumulator()
        val cleanIbi = List(12) { listOf(980, 1_020) }.flatten()
        val noisyTail = List(80) { 760 }
        val ibi = cleanIbi + noisyTail
        val status = List(cleanIbi.size) { 0 } + List(noisyTail.size) { -1 }

        val result = accumulator.onIbiList(
            ibiMs = ibi,
            status = status,
            atMs = 1_000_000L
        )

        assertTrue(result is SamsungIbiHrvResult.Accepted)
        val accepted = result as SamsungIbiHrvResult.Accepted
        assertEquals(24, accepted.estimate.cleanRrCount)
        assertEquals(24, accepted.estimate.rawRrCount)
        assertEquals(0, accepted.estimate.lowConfidenceRrCount)
        assertEquals(1_000_000L - noisyTail.sum(), accepted.atMs)
        assertEquals(1_000_000L - noisyTail.sum(), accepted.estimate.windowEndMs)
    }

    @Test
    fun ibiAccumulatorAcceptsShortCleanRunFromSparseSamsungPacket() {
        val accumulator = SamsungIbiHrvAccumulator()
        val cleanIbi = List(9) { listOf(840, 880) }.flatten()
        val noisyTail = List(40) { 760 }
        val ibi = cleanIbi + noisyTail
        val status = List(cleanIbi.size) { 0 } + List(noisyTail.size) { -1 }

        val result = accumulator.onIbiList(
            ibiMs = ibi,
            status = status,
            atMs = 1_000_000L
        )

        assertTrue(result is SamsungIbiHrvResult.Accepted)
        val accepted = result as SamsungIbiHrvResult.Accepted
        assertEquals(18, accepted.estimate.cleanRrCount)
        assertEquals(18, accepted.estimate.rawRrCount)
        assertEquals(0, accepted.estimate.lowConfidenceRrCount)
        assertEquals(1_000_000L - noisyTail.sum(), accepted.atMs)
        assertEquals(1_000_000L - noisyTail.sum(), accepted.estimate.windowEndMs)
        assertTrue(accepted.estimate.windowMs >= 15_000.0)
        assertTrue(accepted.estimate.quality in 0.55..0.82)
    }

    @Test
    fun ibiAccumulatorAcceptsRetrospectiveSamsungPacketCleanRunDespiteOverlap() {
        val accumulator = SamsungIbiHrvAccumulator()
        assertNull(
            accumulator.onIbiList(
                ibiMs = listOf(900),
                status = listOf(0),
                atMs = 1_016_000L
            )
        )

        val cleanRun = List(18) { if (it % 2 == 0) 840 else 880 }
        val overlappingNoisyTail = listOf(850, 850)
        val retrospectivePacket = cleanRun + overlappingNoisyTail
        val result = accumulator.onIbiList(
            ibiMs = retrospectivePacket,
            status = List(cleanRun.size) { 0 } + List(overlappingNoisyTail.size) { -1 },
            atMs = 1_017_180L
        )

        assertTrue(result is SamsungIbiHrvResult.Accepted)
        val accepted = result as SamsungIbiHrvResult.Accepted
        assertEquals(18, accepted.estimate.cleanRrCount)
        assertEquals(18, accepted.estimate.rawRrCount)
        assertEquals(0, accepted.estimate.lowConfidenceRrCount)
        assertEquals(1_015_480L, accepted.atMs)
        assertEquals(1_015_480L, accepted.estimate.windowEndMs)
        assertTrue(accepted.estimate.rmssdMs > 0.0)
        assertTrue(accepted.estimate.quality in 0.55..0.82)
    }
}

private fun fakeSamsungClass(name: String): Class<*>? {
    return when (name) {
        "com.samsung.android.service.health.tracking.ConnectionListener" -> FakeConnectionListener::class.java
        "com.samsung.android.service.health.tracking.HealthTrackingService" -> FakeHealthTrackingService::class.java
        "com.samsung.android.service.health.tracking.HealthTracker\$TrackerEventListener" ->
            FakeTrackerEventListener::class.java
        "com.samsung.android.service.health.tracking.data.HealthTrackerType" -> FakeHealthTrackerType::class.java
        "com.samsung.android.service.health.tracking.data.ValueKey" -> FakeValueKey::class.java
        "com.samsung.android.service.health.tracking.data.ValueKey\$HeartRateSet" -> FakeHeartRateSet::class.java
        "com.samsung.android.service.health.tracking.data.ValueKey\$EdaSet" -> FakeEdaSet::class.java
        else -> null
    }
}

private interface FakeConnectionListener
private class FakeHealthTrackingService
private interface FakeTrackerEventListener

private enum class FakeHealthTrackerType {
    HEART_RATE_CONTINUOUS,
    EDA_CONTINUOUS
}

private open class FakeValueKey(val key: String)

private object FakeHeartRateSet {
    @JvmField val HEART_RATE = FakeValueKey("HEART_RATE")
    @JvmField val HEART_RATE_STATUS = FakeValueKey("HEART_RATE_STATUS")
    @JvmField val IBI_LIST = FakeValueKey("IBI_LIST")
    @JvmField val IBI_STATUS_LIST = FakeValueKey("IBI_STATUS_LIST")
}

private object FakeEdaSet {
    @JvmField val SKIN_CONDUCTANCE = FakeValueKey("SKIN_CONDUCTANCE")
    @JvmField val STATUS = FakeValueKey("STATUS")
}

private class FakeSamsungDataPoint(
    private val timestamp: Long,
    private val values: Map<FakeValueKey, Any?>
) {
    fun getTimestamp(): Long = timestamp
    fun getValue(key: FakeValueKey): Any? = values[key]
}
