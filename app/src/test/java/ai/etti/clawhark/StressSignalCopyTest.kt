package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StressSignalCopyTest {
    @Test
    fun alignmentBadgeMapsModelAlignmentToWatchCopy() {
        assertEquals("agree", StressSignalCopy.alignmentBadge("aligned_high"))
        assertEquals("agree", StressSignalCopy.alignmentBadge("aligned_moderate"))
        assertEquals("agree low", StressSignalCopy.alignmentBadge("aligned_low"))
        assertEquals("HR mix", StressSignalCopy.alignmentBadge("mixed_hr_high"))
        assertEquals("HRV mix", StressSignalCopy.alignmentBadge("mixed_hrv_high"))
        assertEquals("time offset", StressSignalCopy.alignmentBadge("time_offset"))
        assertEquals("time gap", StressSignalCopy.alignmentBadge("time_skewed"))
        assertNull(StressSignalCopy.alignmentBadge("unknown"))
    }

    @Test
    fun confidenceCopyCanIncludeOrSuppressAlignment() {
        assertEquals(
            "Conf 68% agree",
            StressSignalCopy.confidenceLine(0.684, "aligned_high")
        )
        assertEquals(
            "Conf 68%",
            StressSignalCopy.confidenceLine(0.684, "aligned_high", includeAlignment = false)
        )
        assertEquals(
            "conf 68% HR mix",
            StressSignalCopy.inlineConfidence(0.684, "mixed_hr_high")
        )
    }

    @Test
    fun alignmentBadgeIsCaseInsensitiveForParsedStatusValues() {
        assertEquals("HRV mix", StressSignalCopy.alignmentBadge("MIXED_HRV_HIGH"))
    }
}
