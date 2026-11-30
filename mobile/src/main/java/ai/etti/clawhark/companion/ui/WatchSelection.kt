package ai.etti.clawhark.companion.ui

internal fun selectDisplayedWatch(watches: List<WatchUi>, pinnedId: String?, previousId: String?): WatchUi? =
    if (pinnedId != null) watches.firstOrNull { it.nodeId == pinnedId }
        ?: WatchUi(WatchStage.NoWatch, "Selected watch unavailable")
    else watches.maxWithOrNull(
        compareBy<WatchUi> { it.live?.recording == true }
            .thenBy { it.live?.capturePauseReason == null && it.live?.batteryCharging == false }
            .thenBy { it.reachable }
            .thenBy { it.stage == WatchStage.AppMissing }
            .thenBy { it.nodeId == previousId }
    )
