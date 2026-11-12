package ai.etti.clawhark

import android.os.BatteryManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BatteryChargingStateTest {
    @Test
    fun treatsPluggedWirelessAsChargingEvenWhenManagerFlagIsFalse() {
        assertTrue(
            BatteryChargingState.isCharging(
                managerCharging = false,
                sample = sample(
                    status = BatteryManager.BATTERY_STATUS_CHARGING,
                    plugged = BatteryManager.BATTERY_PLUGGED_WIRELESS
                )
            )
        )
    }

    @Test
    fun treatsAnyPluggedStateAsChargingForSensorSuppression() {
        assertTrue(
            BatteryChargingState.isCharging(
                managerCharging = false,
                sample = sample(
                    status = BatteryManager.BATTERY_STATUS_NOT_CHARGING,
                    plugged = BatteryManager.BATTERY_PLUGGED_WIRELESS
                )
            )
        )
    }

    @Test
    fun treatsFullBatteryAsChargingState() {
        assertTrue(
            BatteryChargingState.isCharging(
                managerCharging = false,
                sample = sample(status = BatteryManager.BATTERY_STATUS_FULL, plugged = 0)
            )
        )
    }

    @Test
    fun leavesUnpluggedDischargingStateFalse() {
        assertFalse(
            BatteryChargingState.isCharging(
                managerCharging = false,
                sample = sample(status = BatteryManager.BATTERY_STATUS_DISCHARGING, plugged = 0)
            )
        )
    }

    private fun sample(status: Int?, plugged: Int?): BatteryPowerSample =
        BatteryPowerSample(
            status = status,
            health = null,
            plugged = plugged,
            voltageMv = null,
            temperatureTenthsC = null,
            currentNowUa = null,
            currentAverageUa = null,
            chargeCounterUah = null,
            energyCounterNwh = null
        )
}
