package ai.etti.clawhark

import org.junit.Assert.assertEquals
import org.junit.Test

class RecorderTogglePolicyTest {
    @Test
    fun buttonLabelRoutesRecorderControlToSettings() {
        assertEquals("Recorder OFF · Settings", RecorderTogglePolicy.buttonLabel(recorderEnabled = false))
        assertEquals("Recorder ON · Settings", RecorderTogglePolicy.buttonLabel(recorderEnabled = true))
    }
}
