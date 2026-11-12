package ai.etti.clawhark.companion

import android.app.Application

class CompanionApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // First thing in every process (UI, recorder service, upload worker, boot receiver).
        PhoneLog.init(this)
    }
}
