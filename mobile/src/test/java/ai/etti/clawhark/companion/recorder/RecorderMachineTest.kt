package ai.etti.clawhark.companion.recorder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RecorderMachineTest {
    private val healthy = BatteryReading(80, charging = false)
    private val plentyOfSpace = 10_000 * StoragePolicy.MB

    private fun start(
        consent: Boolean = true,
        mic: Boolean = true,
        battery: BatteryReading = healthy,
        free: Long = plentyOfSpace,
        override: Boolean = false
    ) = RecorderEvent.Start(consent, mic, battery, free, override)

    private fun run(vararg events: RecorderEvent, from: MachineState = MachineState()): Pair<MachineState, List<RecorderEffect>> {
        var state = from
        var effects = emptyList<RecorderEffect>()
        for (event in events) {
            val transition = RecorderMachine.reduce(state, event)
            state = transition.state
            effects = transition.effects
        }
        return state to effects
    }

    private val recording = run(start(), RecorderEvent.CaptureReady).first

    @Test
    fun startOpensTheMicrophone() {
        val (state, effects) = run(start())
        assertEquals(Phase.Starting, state.phase)
        assertTrue(RecorderEffect.StartCapture in effects)
        assertTrue(RecorderEffect.SetChunkLength(RecorderFormat.CHUNK_MS) in effects)
        assertEquals(Phase.Recording, recording.phase)
    }

    @Test
    fun startIsRefusedWithoutConsentPermissionSpaceOrBattery() {
        fun refused(event: RecorderEvent.Start, reason: StopReason) {
            val (state, effects) = run(event)
            assertEquals(Phase.Idle, state.phase)
            assertEquals(reason, state.stopReason)
            assertEquals(listOf<RecorderEffect>(RecorderEffect.Release(reason)), effects)
        }
        refused(start(consent = false), StopReason.ConsentMissing)
        refused(start(mic = false), StopReason.PermissionMissing)
        refused(start(free = StoragePolicy.START_MIN_BYTES - 1), StopReason.StorageFull)
        refused(start(battery = BatteryReading(4, false)), StopReason.BatteryCritical)
    }

    @Test
    fun lowBatteryStartIsAllowedWhenChargingOrWhenTheUserInsists() {
        assertEquals(Phase.Starting, run(start(battery = BatteryReading(3, charging = true))).first.phase)
        val (state, effects) = run(start(battery = BatteryReading(3, false), override = true))
        assertEquals(Phase.Starting, state.phase)
        assertTrue(state.batteryOverride)
        assertTrue(RecorderEffect.SetChunkLength(RecorderFormat.SAVER_CHUNK_MS) in effects)
    }

    @Test
    fun doubleStartChangesNothing() {
        for (state in listOf(run(start()).first, recording)) {
            val transition = RecorderMachine.reduce(state, start())
            assertEquals(state, transition.state)
            assertTrue(transition.effects.isEmpty())
        }
    }

    @Test
    fun callSilencesThenAudioResumes() {
        val (silenced, effects) = run(RecorderEvent.Silenced(SilenceCause.PhoneCall), from = recording)
        assertEquals(Phase.Silenced, silenced.phase)
        assertEquals(SilenceCause.PhoneCall, silenced.silenceCause)
        // The chunk that ended at the start of the call goes to Drive straight away.
        assertTrue(RecorderEffect.UploadNow in effects)

        val (resumed, _) = run(RecorderEvent.AudioResumed, from = silenced)
        assertEquals(Phase.Recording, resumed.phase)
        assertEquals(null, resumed.silenceCause)
    }

    @Test
    fun silenceCauseCanBeCorrectedWhileSilenced() {
        val silenced = run(RecorderEvent.Silenced(SilenceCause.System), from = recording).first
        val (corrected, effects) = run(RecorderEvent.Silenced(SilenceCause.PhoneCall), from = silenced)
        assertEquals(SilenceCause.PhoneCall, corrected.silenceCause)
        assertEquals(listOf<RecorderEffect>(RecorderEffect.RefreshNotification), effects)
        assertTrue(RecorderMachine.reduce(corrected, RecorderEvent.Silenced(SilenceCause.PhoneCall)).effects.isEmpty())
    }

    @Test
    fun resumeWithoutSilenceIsIgnored() {
        assertEquals(recording, RecorderMachine.reduce(recording, RecorderEvent.AudioResumed).state)
    }

    @Test
    fun streamFailureRetriesWithBackoffAndNeverGivesUp() {
        var state = recording
        val delays = mutableListOf<Long>()
        repeat(8) {
            val transition = RecorderMachine.reduce(state, RecorderEvent.CaptureFailed())
            state = transition.state
            assertEquals(Phase.Recovering, state.phase)
            delays += transition.effects.filterIsInstance<RecorderEffect.ScheduleRetry>().single().delayMs
            // The timer fires and the microphone is tried again.
            assertEquals(listOf<RecorderEffect>(RecorderEffect.StartCapture), RecorderMachine.reduce(state, RecorderEvent.RetryCapture).effects)
        }
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L, 30_000L), delays)

        val (back, _) = run(RecorderEvent.CaptureReady, from = state)
        assertEquals(Phase.Recording, back.phase)
        assertEquals(0, back.recoverAttempt)
    }

    @Test
    fun failureAtFirstOpenAlsoRetries() {
        val (state, effects) = run(start(), RecorderEvent.CaptureFailed())
        assertEquals(Phase.Recovering, state.phase)
        assertTrue(effects.any { it is RecorderEffect.ScheduleRetry })
    }

    @Test
    fun retryTimerAfterStopDoesNothing() {
        val idle = run(RecorderEvent.CaptureFailed(), RecorderEvent.Stop(StopReason.User), from = recording).first
        assertEquals(Phase.Idle, idle.phase)
        assertTrue(RecorderMachine.reduce(idle, RecorderEvent.RetryCapture).effects.isEmpty())
    }

    @Test
    fun losingPermissionEndsTheSession() {
        val (state, effects) = run(RecorderEvent.CaptureFailed(permissionLost = true), from = recording)
        assertEquals(Phase.Idle, state.phase)
        assertEquals(StopReason.PermissionMissing, state.stopReason)
        assertTrue(RecorderEffect.Release(StopReason.PermissionMissing) in effects)
        assertTrue(RecorderEffect.UploadNow in effects)
    }

    @Test
    fun userStopFinalizesThenUploadsThenReleases() {
        val (stopping, effects) = run(RecorderEvent.Stop(StopReason.User), from = recording)
        assertEquals(Phase.Stopping, stopping.phase)
        assertTrue(RecorderEffect.StopCapture in effects)
        assertFalse(effects.any { it is RecorderEffect.Release })

        val (idle, after) = run(RecorderEvent.CaptureStopped, from = stopping)
        assertEquals(Phase.Idle, idle.phase)
        assertEquals(StopReason.User, idle.stopReason)
        assertEquals(listOf(RecorderEffect.UploadNow, RecorderEffect.Release(StopReason.User)), after)
    }

    @Test
    fun secondStopKeepsTheFirstReason() {
        val stopping = run(RecorderEvent.Stop(StopReason.BatteryCritical), from = recording).first
        val again = RecorderMachine.reduce(stopping, RecorderEvent.Stop(StopReason.User))
        assertEquals(StopReason.BatteryCritical, again.state.stopReason)
        assertTrue(again.effects.isEmpty())
    }

    @Test
    fun stopWhileSilencedOrReconnectingWorks() {
        val silenced = run(RecorderEvent.Silenced(SilenceCause.PhoneCall), from = recording).first
        assertEquals(Phase.Stopping, run(RecorderEvent.Stop(StopReason.User), from = silenced).first.phase)

        val recovering = run(RecorderEvent.CaptureFailed(), from = recording).first
        val (idle, effects) = run(RecorderEvent.Stop(StopReason.User), from = recovering)
        assertEquals(Phase.Idle, idle.phase)
        assertTrue(RecorderEffect.Release(StopReason.User) in effects)
    }

    @Test
    fun stopWhenIdleIsANoOp() {
        val transition = RecorderMachine.reduce(MachineState(), RecorderEvent.Stop(StopReason.User))
        assertEquals(MachineState(), transition.state)
        assertTrue(transition.effects.isEmpty())
    }

    @Test
    fun batteryWalksDownThroughWarnHandoffAndStop() {
        val (low, lowEffects) = run(RecorderEvent.Battery(BatteryReading(20, false)), from = recording)
        assertEquals(BatteryTier.Low, low.batteryTier)
        assertEquals(Phase.Recording, low.phase)
        assertFalse(RecorderEffect.RotateChunk in lowEffects)

        val (saver, saverEffects) = run(RecorderEvent.Battery(BatteryReading(10, false)), from = low)
        assertEquals(BatteryTier.Saver, saver.batteryTier)
        // Hand off what exists now, then record in short pieces.
        assertTrue(RecorderEffect.RotateChunk in saverEffects)
        assertTrue(RecorderEffect.SetChunkLength(RecorderFormat.SAVER_CHUNK_MS) in saverEffects)

        val (stopping, stopEffects) = run(RecorderEvent.Battery(BatteryReading(5, false)), from = saver)
        assertEquals(Phase.Stopping, stopping.phase)
        assertEquals(StopReason.BatteryCritical, stopping.stopReason)
        assertTrue(RecorderEffect.StopCapture in stopEffects)

        val (idle, finalEffects) = run(RecorderEvent.CaptureStopped, from = stopping)
        assertEquals(StopReason.BatteryCritical, idle.stopReason)
        assertEquals(listOf(RecorderEffect.UploadNow, RecorderEffect.Release(StopReason.BatteryCritical)), finalEffects)
    }

    @Test
    fun pluggingInLiftsTheLimitsAndRestoresLongChunks() {
        val saver = run(RecorderEvent.Battery(BatteryReading(8, false)), from = recording).first
        val (charging, effects) = run(RecorderEvent.Battery(BatteryReading(8, charging = true)), from = saver)
        assertEquals(BatteryTier.Normal, charging.batteryTier)
        assertEquals(Phase.Recording, charging.phase)
        assertTrue(RecorderEffect.SetChunkLength(RecorderFormat.CHUNK_MS) in effects)
        assertFalse(RecorderEffect.RotateChunk in effects)
    }

    @Test
    fun overrideRecordsThroughCritical() {
        val overridden = run(start(battery = BatteryReading(30, false), override = true), RecorderEvent.CaptureReady).first
        val (state, effects) = run(RecorderEvent.Battery(BatteryReading(3, false)), from = overridden)
        assertEquals(Phase.Recording, state.phase)
        assertEquals(BatteryTier.Critical, state.batteryTier)
        assertFalse(RecorderEffect.StopCapture in effects)
    }

    @Test
    fun sameBatteryTierCausesNoWork() {
        val low = run(RecorderEvent.Battery(BatteryReading(18, false)), from = recording).first
        assertTrue(RecorderMachine.reduce(low, RecorderEvent.Battery(BatteryReading(17, false))).effects.isEmpty())
    }

    @Test
    fun batteryEventsWhileIdleAreIgnored() {
        val transition = RecorderMachine.reduce(MachineState(), RecorderEvent.Battery(BatteryReading(2, false)))
        assertEquals(MachineState(), transition.state)
        assertTrue(transition.effects.isEmpty())
    }

    @Test
    fun fullStorageStopsCleanly() {
        val (low, _) = run(RecorderEvent.Storage(100 * StoragePolicy.MB), from = recording)
        assertEquals(StorageTier.Low, low.storageTier)
        assertEquals(Phase.Recording, low.phase)
        val (stopping, effects) = run(RecorderEvent.Storage(10 * StoragePolicy.MB), from = low)
        assertEquals(Phase.Stopping, stopping.phase)
        assertEquals(StopReason.StorageFull, stopping.stopReason)
        assertTrue(RecorderEffect.StopCapture in effects)
    }

    @Test
    fun captureThreadEndingUnaskedCountsAsAFailure() {
        val (state, effects) = run(RecorderEvent.CaptureStopped, from = recording)
        assertEquals(Phase.Recovering, state.phase)
        assertTrue(effects.any { it is RecorderEffect.ScheduleRetry })
    }

    @Test
    fun lateEventsAfterTheSessionEndedAreHarmless() {
        val idle = run(RecorderEvent.Stop(StopReason.User), RecorderEvent.CaptureStopped, from = recording).first
        for (event in listOf(
            RecorderEvent.CaptureReady, RecorderEvent.CaptureFailed(), RecorderEvent.CaptureStopped,
            RecorderEvent.Silenced(SilenceCause.PhoneCall), RecorderEvent.AudioResumed,
            RecorderEvent.Storage(0), RecorderEvent.RetryCapture
        )) {
            val transition = RecorderMachine.reduce(idle, event)
            assertEquals(idle, transition.state)
            assertTrue("$event", transition.effects.isEmpty())
        }
    }

    @Test
    fun aNewSessionStartsCleanAfterAStop() {
        val idle = run(RecorderEvent.Battery(BatteryReading(18, false)), RecorderEvent.Stop(StopReason.User), RecorderEvent.CaptureStopped, from = recording).first
        val (again, _) = run(start(), from = idle)
        assertEquals(Phase.Starting, again.phase)
        assertEquals(BatteryTier.Normal, again.batteryTier)
        assertEquals(null, again.stopReason)
    }
}
