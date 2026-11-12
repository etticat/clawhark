package ai.etti.clawhark

object RecorderTogglePolicy {
    fun buttonLabel(recorderEnabled: Boolean): String {
        return if (recorderEnabled) "Recorder ON · Settings" else "Recorder OFF · Settings"
    }
}
