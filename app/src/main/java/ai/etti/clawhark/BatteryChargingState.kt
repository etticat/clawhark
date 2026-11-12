package ai.etti.clawhark

import android.os.BatteryManager

object BatteryChargingState {
    fun isCharging(managerCharging: Boolean, sample: BatteryPowerSample): Boolean {
        return managerCharging ||
            isChargingStatus(sample.status) ||
            isPlugged(sample.plugged)
    }

    private fun isChargingStatus(status: Int?): Boolean {
        return status == BatteryManager.BATTERY_STATUS_CHARGING ||
            status == BatteryManager.BATTERY_STATUS_FULL
    }

    private fun isPlugged(plugged: Int?): Boolean {
        return plugged != null && plugged != 0
    }
}
