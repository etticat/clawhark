package ai.etti.clawhark

internal object MovementStressPolicy {
    fun suppressesStress(status: ClawHarkStatus, nowMs: Long): Boolean {
        return MovementModePolicy.classify(status, nowMs).suppressesMentalStress
    }

    fun metricText(status: ClawHarkStatus, nowMs: Long): String? {
        CyclingHeartRateZonePolicy.metricText(status, nowMs)?.let { return it }
        return null
    }

    fun metricTitle(status: ClawHarkStatus, nowMs: Long): String? {
        if (CyclingHeartRateZonePolicy.isFreshBikingContext(status, nowMs)) return "Zone 2"
        return null
    }

    fun contentDescription(status: ClawHarkStatus, nowMs: Long): String? {
        CyclingHeartRateZonePolicy.contentDescription(status, nowMs)?.let { return it }
        return null
    }
}
