package ai.etti.clawhark.companion.ui.screens

import ai.etti.clawhark.companion.ui.UiState
import ai.etti.clawhark.companion.ui.WatchStage
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier

@Composable
internal fun WatchPicker(state: UiState, onSelect: (String?) -> Unit) {
    if (state.watches.size < 2 && state.pinnedWatchId == null) return
    var expanded by remember { mutableStateOf(false) }
    val name = state.watch.name ?: "Watch"
    Box(Modifier.fillMaxWidth()) {
        TextButton(onClick = { expanded = true }, enabled = state.busy == null) {
            Text(if (state.pinnedWatchId == null) "Automatic · $name ▾" else "$name ▾")
        }
        DropdownMenu(expanded = expanded && state.busy == null, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("Automatic · follow recording") }, onClick = {
                expanded = false
                onSelect(null)
            })
            state.watches.forEach { watch ->
                val detail = when {
                    watch.stage == WatchStage.AppMissing -> "ClawHark missing"
                    watch.live == null -> "Offline"
                    watch.live?.recording == true -> "Recording"
                    watch.live?.batteryCharging == true -> "Charging"
                    watch.live?.capturePauseReason != null -> "Paused"
                    else -> "Connected"
                }
                DropdownMenuItem(text = { Text("${watch.name ?: "Watch"} · $detail") }, onClick = {
                    expanded = false
                    onSelect(watch.nodeId)
                })
            }
        }
    }
}
