package ai.etti.clawhark.companion.data

import ai.etti.clawhark.link.WatchLink
import ai.etti.clawhark.link.WatchReply
import ai.etti.clawhark.link.WatchRequest
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.concurrent.futures.await
import androidx.wear.remote.interactions.RemoteActivityHelper
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

/** Where the watch stands relative to this phone. */
sealed interface WatchPresence {
    val nodeId: String
    val watchName: String

    /** A watch is connected but ClawHark is not installed on it. */
    data class AppMissing(override val nodeId: String, override val watchName: String) : WatchPresence

    /** ClawHark is installed on a paired watch. */
    data class Installed(override val nodeId: String, override val watchName: String, val nearby: Boolean) : WatchPresence
}

/** Talks to the watch over the Wear OS Data Layer: paired devices only, no server. */
class WatchClient(context: Context) {
    private val appContext = context.applicationContext
    private val capabilityClient by lazy { Wearable.getCapabilityClient(appContext) }
    private val nodeClient by lazy { Wearable.getNodeClient(appContext) }
    private val messageClient by lazy { Wearable.getMessageClient(appContext) }

    suspend fun watches(): List<WatchPresence> = runCatching {
        withTimeoutOrNull(TIMEOUT_MS) {
            val installed = capabilityClient
                .getCapability(WatchLink.CAPABILITY_WATCH, CapabilityClient.FILTER_ALL)
                .await().nodes
                .associate { it.id to WatchPresence.Installed(it.id, it.displayName, it.isNearby) }
            val missing = nodeClient.connectedNodes.await()
                .filterNot { it.id in installed }
                .map { WatchPresence.AppMissing(it.id, it.displayName) }
            (installed.values + missing).sortedBy { it.watchName.lowercase() }
        }
    }.getOrNull().orEmpty()

    /** Null when the watch is out of range, asleep past the timeout, or replied with garbage. */
    suspend fun request(nodeId: String, request: WatchRequest): WatchReply? = runCatching {
        withTimeoutOrNull(REQUEST_TIMEOUT_MS) {
            WatchReply.decode(messageClient.sendRequest(nodeId, WatchLink.RPC_PATH, request.encode()).await())
        }
    }.getOrNull()

    /** Opens ClawHark's Play Store page on the watch itself. */
    suspend fun openPlayStoreOnWatch(nodeId: String): Boolean = runCatching {
        val intent = Intent(Intent.ACTION_VIEW)
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .setData(Uri.parse("market://details?id=${appContext.packageName}"))
        RemoteActivityHelper(appContext).startRemoteActivity(intent, nodeId).await()
        true
    }.getOrDefault(false)

    private companion object {
        const val TIMEOUT_MS = 8_000L

        // Observed on a Pixel Watch 3: Bluetooth delivery plus a cold start of the watch
        // process took ~10 s, so 8 s reported a healthy watch as not answering.
        const val REQUEST_TIMEOUT_MS = 20_000L
    }
}
