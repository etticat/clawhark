package ai.etti.clawhark.companion

import ai.etti.clawhark.companion.ui.compactDuration
import ai.etti.clawhark.companion.ui.relativeTime
import org.junit.Assert.assertEquals
import org.junit.Test

class FormatTest {
    private val now = 10_000_000_000L

    @Test
    fun relativeTimeBuckets() {
        assertEquals("never", relativeTime(0, now))
        assertEquals("just now", relativeTime(now - 20_000, now))
        assertEquals("just now", relativeTime(now + 5_000, now))
        assertEquals("14 min ago", relativeTime(now - 14 * 60_000, now))
        assertEquals("3 h ago", relativeTime(now - 3 * 3_600_000L, now))
        assertEquals("2 d ago", relativeTime(now - 50 * 3_600_000L, now))
    }

    @Test
    fun compactDurationFormats() {
        assertEquals("0m", compactDuration(-5))
        assertEquals("42m", compactDuration(42 * 60_000L))
        assertEquals("5h 07m", compactDuration((5 * 60 + 7) * 60_000L))
    }
}

class PausedNoticeTest {
    private fun snapshot(phase: ai.etti.clawhark.companion.recorder.Phase, cause: ai.etti.clawhark.companion.recorder.SilenceCause?) =
        ai.etti.clawhark.companion.recorder.RecorderSnapshot(
            machine = ai.etti.clawhark.companion.recorder.MachineState(phase = phase, silenceCause = cause)
        )

    @Test
    fun pausedNoticeOnlyExistsWhileCaptureIsPaused() {
        val presenter = ai.etti.clawhark.companion.recorder.RecorderPresenter
        ai.etti.clawhark.companion.recorder.Phase.entries
            .filter { it != ai.etti.clawhark.companion.recorder.Phase.Silenced }
            .forEach { org.junit.Assert.assertNull(it.name, presenter.pausedNotice(snapshot(it, null))) }
    }

    @Test
    fun callPauseSaysPlainlyThatTheCallIsNotRecorded() {
        val notice = ai.etti.clawhark.companion.recorder.RecorderPresenter.pausedNotice(
            snapshot(ai.etti.clawhark.companion.recorder.Phase.Silenced, ai.etti.clawhark.companion.recorder.SilenceCause.PhoneCall)
        )!!
        org.junit.Assert.assertTrue(notice.title.startsWith("PAUSED"))
        org.junit.Assert.assertTrue(notice.title.contains("NOT being recorded"))
        val other = ai.etti.clawhark.companion.recorder.RecorderPresenter.pausedNotice(
            snapshot(ai.etti.clawhark.companion.recorder.Phase.Silenced, ai.etti.clawhark.companion.recorder.SilenceCause.System)
        )!!
        org.junit.Assert.assertTrue(other.title.startsWith("PAUSED"))
        org.junit.Assert.assertFalse(other.title.contains("call"))
    }
}
