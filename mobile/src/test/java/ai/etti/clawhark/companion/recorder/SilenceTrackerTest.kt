package ai.etti.clawhark.companion.recorder

import ai.etti.clawhark.companion.recorder.SilenceTracker.Decision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SilenceTrackerTest {
    private val buffer = 1_600 // 100 ms at 16 kHz

    private fun SilenceTracker.audio(call: Boolean = false) = onBuffer(buffer, allZero = false, callActive = call)
    private fun SilenceTracker.zeros(call: Boolean = false) = onBuffer(buffer, allZero = true, callActive = call)
    private fun SilenceTracker.zerosFor(ms: Int, call: Boolean = false): List<Decision> = List(ms / 100) { zeros(call) }

    @Test
    fun ordinaryAudioIsWritten() {
        val tracker = SilenceTracker()
        repeat(50) { assertEquals(Decision.Write(0), tracker.audio()) }
        assertFalse(tracker.silenced)
    }

    @Test
    fun aShortRunOfZerosIsPutBackUntouched() {
        val tracker = SilenceTracker()
        tracker.audio()
        val held = tracker.zerosFor(2_900)
        assertTrue(held.all { it == Decision.Hold })
        // Sound returns before the verdict: the withheld silence is restored, sample for sample.
        assertEquals(Decision.Write(29L * buffer), tracker.audio())
        assertEquals(Decision.Write(0), tracker.audio())
        assertFalse(tracker.silenced)
    }

    @Test
    fun unexplainedZerosBecomeAGapAfterThreeSeconds() {
        val tracker = SilenceTracker()
        tracker.audio()
        val decisions = tracker.zerosFor(3_000)
        assertTrue(decisions.dropLast(1).all { it == Decision.Hold })
        // The gap is dated from the first zero sample, not from the moment of the verdict.
        assertEquals(Decision.GapStarted(30L * buffer, SilenceCause.System), decisions.last())
        assertTrue(tracker.silenced)
        assertEquals(Decision.Drop, tracker.zeros())
    }

    @Test
    fun osReportMakesTheVerdictFast() {
        val tracker = SilenceTracker()
        tracker.audio()
        tracker.onOsSilenced(true)
        val decisions = tracker.zerosFor(500)
        assertEquals(Decision.GapStarted(5L * buffer, SilenceCause.System), decisions.last())
    }

    @Test
    fun callIsNamedOnlyWhenTheAudioModeShowsOne() {
        val tracker = SilenceTracker()
        tracker.audio()
        val decisions = tracker.zerosFor(500, call = true)
        assertEquals(Decision.GapStarted(5L * buffer, SilenceCause.PhoneCall), decisions.last())
        assertEquals(SilenceCause.PhoneCall, tracker.cause)
    }

    @Test
    fun aCallNoticedLaterUpgradesTheCause() {
        val tracker = SilenceTracker()
        tracker.onOsSilenced(true)
        assertTrue(tracker.zerosFor(500).last() is Decision.GapStarted)
        assertEquals(SilenceCause.System, tracker.cause)
        tracker.zeros(call = true)
        assertEquals(SilenceCause.PhoneCall, tracker.cause)
        // It stays a call gap after the call ends, until audio is back.
        tracker.zeros(call = false)
        assertEquals(SilenceCause.PhoneCall, tracker.cause)
        assertEquals(Decision.GapEnded(SilenceCause.PhoneCall), tracker.audio())
    }

    /** If a device keeps delivering real audio during a call, nothing is claimed. */
    @Test
    fun realSamplesBeatEverythingElse() {
        val tracker = SilenceTracker()
        tracker.onOsSilenced(true)
        repeat(100) { assertEquals(Decision.Write(0), tracker.audio(call = true)) }
        assertFalse(tracker.silenced)
    }

    @Test
    fun resumeNeedsRealAudioNotJustTheOsSayingSo() {
        val tracker = SilenceTracker()
        tracker.onOsSilenced(true)
        tracker.zerosFor(500, call = true)
        assertTrue(tracker.silenced)
        tracker.onOsSilenced(false)
        // Still zeros: still silenced.
        assertEquals(Decision.Drop, tracker.zeros())
        assertTrue(tracker.silenced)
        assertEquals(Decision.GapEnded(SilenceCause.PhoneCall), tracker.audio())
        assertFalse(tracker.silenced)
        assertEquals(Decision.Write(0), tracker.audio())
    }

    @Test
    fun aSecondGapStartsClean() {
        val tracker = SilenceTracker()
        tracker.zerosFor(500, call = true)
        tracker.audio()
        assertEquals(SilenceCause.System, tracker.cause)
        val second = tracker.zerosFor(3_000)
        assertEquals(Decision.GapStarted(30L * buffer, SilenceCause.System), second.last())
    }

    @Test
    fun microphoneIsReopenedOnlyWhenNothingExplainsTheSilence() {
        val tracker = SilenceTracker()
        tracker.onOsSilenced(true)
        tracker.zerosFor(500, call = true)

        // During the call, and while the OS still says "silenced": never.
        repeat(600) {
            tracker.zeros(call = true)
            assertFalse(tracker.restartDue(callActive = true))
        }
        repeat(600) {
            tracker.zeros()
            assertFalse(tracker.restartDue(callActive = false))
        }

        // Call over, OS says we are not silenced, and still only zeros: retry after 10 s, then every 30 s.
        tracker.onOsSilenced(false)
        val dueAt = mutableListOf<Int>()
        for (tenth in 1..750) {
            tracker.zeros()
            if (tracker.restartDue(callActive = false)) dueAt += tenth
        }
        assertEquals(listOf(100, 400, 700), dueAt)
    }

    @Test
    fun noRestartWhileHearingNormally() {
        val tracker = SilenceTracker()
        repeat(500) {
            tracker.audio()
            assertFalse(tracker.restartDue(callActive = false))
        }
    }

    /** Before Android 10 the OS may keep feeding the microphone during a call; we must not keep it. */
    @Test
    fun callsAreNeverCapturedEvenWhereTheOsDoesNotSilenceThem() {
        assertTrue(SilenceTracker.inputIsSilent(allZero = false, callActive = true, osSilencesCalls = false))
        assertFalse(SilenceTracker.inputIsSilent(allZero = false, callActive = false, osSilencesCalls = false))
        // Android 10+: trust the samples. If they are real, record them; if the OS zeroed them, pause.
        assertFalse(SilenceTracker.inputIsSilent(allZero = false, callActive = true, osSilencesCalls = true))
        assertTrue(SilenceTracker.inputIsSilent(allZero = true, callActive = false, osSilencesCalls = true))

        // End to end on an old phone: real samples during a call become a call gap within half a second,
        // and what is put back if the "call" was a blip is silence, never the call audio.
        val tracker = SilenceTracker()
        tracker.audio()
        val during = List(5) { tracker.onBuffer(buffer, SilenceTracker.inputIsSilent(false, true, false), callActive = true) }
        assertTrue(during.dropLast(1).all { it == Decision.Hold })
        assertEquals(Decision.GapStarted(5L * buffer, SilenceCause.PhoneCall), during.last())
        assertEquals(Decision.Drop, tracker.onBuffer(buffer, SilenceTracker.inputIsSilent(false, true, false), callActive = true))
        assertEquals(Decision.GapEnded(SilenceCause.PhoneCall), tracker.audio())
    }

    @Test
    fun emptyReadsChangeNothing() {
        val tracker = SilenceTracker()
        assertEquals(Decision.Hold, tracker.onBuffer(0, allZero = true, callActive = false))
        assertEquals(Decision.Write(0), tracker.audio())
    }
}
