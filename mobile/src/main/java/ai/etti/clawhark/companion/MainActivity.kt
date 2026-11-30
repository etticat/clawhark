package ai.etti.clawhark.companion

import ai.etti.clawhark.companion.data.DriveAuth
import ai.etti.clawhark.companion.face.FaceWatchService
import ai.etti.clawhark.companion.ui.CompanionViewModel
import ai.etti.clawhark.companion.ui.LinkFlow
import ai.etti.clawhark.companion.ui.UiState
import ai.etti.clawhark.companion.ui.screens.AgentScreen
import ai.etti.clawhark.companion.ui.screens.DriveLinkSheet
import ai.etti.clawhark.companion.ui.screens.HomeScreen
import ai.etti.clawhark.companion.ui.screens.OnboardingScreen
import ai.etti.clawhark.companion.ui.screens.RecorderScreen
import ai.etti.clawhark.companion.ui.screens.SettingsScreen
import ai.etti.clawhark.companion.ui.theme.ClawHarkTheme
import ai.etti.clawhark.companion.ui.theme.Ink
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Watch
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: CompanionViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)

        // Debug builds only: `adb shell am start -n ai.etti.clawhark/...MainActivity --es demo connected`
        // renders a canned state so every screen can be reviewed without a paired watch.
        val demo = if (BuildConfig.DEBUG) intent?.getStringExtra("demo") else null
        if (demo != null) viewModel.enterDemo(demo)
        val demoTab = if (BuildConfig.DEBUG) intent?.getIntExtra("tab", -1) ?: -1 else -1

        lifecycleScope.launch {
            // Poll only while the app is on screen; the watch does no work for us otherwise.
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                viewModel.onForeground()
                // The app is visible, so Android allows the watcher to (re)start now.
                FaceWatchService.sync(applicationContext)
                while (true) {
                    viewModel.refresh()
                    delay(REFRESH_INTERVAL_MS)
                }
            }
        }

        setContent {
            ClawHarkTheme {
                val state by viewModel.state.collectAsStateWithLifecycle()
                // Surface sets the default content colour; without it text falls back to black.
                Surface(Modifier.fillMaxSize(), color = Ink.Background, contentColor = Ink.Text) {
                    CompanionRoot(
                        state = state,
                        viewModel = viewModel,
                        initialTab = demoTab,
                        onCopy = ::copyToClipboard,
                        onShare = ::shareText,
                        onOpenUrl = ::openUrl,
                        onOpenApproval = ::openApproval,
                        onReturnToApp = ::returnToApp,
                        onGoogleSignIn = ::startGoogleSignIn
                    )
                }
            }
        }
    }

    private fun copyToClipboard(label: String, text: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun shareText(text: String) {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        runCatching { startActivity(Intent.createChooser(send, "Send prompt to your agent")) }
    }

    private fun openUrl(url: String) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { viewModel.say("No browser available to open $url") }
    }

    private val googleConsent = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode != RESULT_OK) {
            viewModel.onGoogleSignInCancelled()
            return@registerForActivityResult
        }
        runCatching { Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(result.data) }
            .onSuccess(::onGoogleAuthorized)
            .onFailure { viewModel.onGoogleSignInFailed(googleErrorMessage(it)) }
    }

    /** Android's standard Google sheet: pick an account, allow Drive access, done. */
    private fun startGoogleSignIn(webClientId: String) {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(DriveAuth.SCOPE)))
            // Offline access is what yields a refresh token the watch can keep using.
            .requestOfflineAccess(webClientId, true)
            .build()
        Identity.getAuthorizationClient(this).authorize(request)
            .addOnSuccessListener { result ->
                val consent = result.pendingIntent
                if (result.hasResolution() && consent != null) {
                    runCatching { googleConsent.launch(IntentSenderRequest.Builder(consent.intentSender).build()) }
                        .onFailure { viewModel.onGoogleSignInFailed(googleErrorMessage(it)) }
                } else {
                    onGoogleAuthorized(result)
                }
            }
            .addOnFailureListener { viewModel.onGoogleSignInFailed(googleErrorMessage(it)) }
    }

    private fun onGoogleAuthorized(result: AuthorizationResult) {
        val code = result.serverAuthCode
        if (code.isNullOrBlank()) {
            viewModel.onGoogleSignInFailed("Google didn't return a sign-in code. Try again.")
        } else {
            viewModel.onGoogleAuthCode(code)
        }
    }

    private fun googleErrorMessage(error: Throwable): String {
        val status = (error as? ApiException)?.statusCode
        PhoneLog.w("GoogleSignIn", "authorization failed status=$status", error)
        return when (status) {
            CommonStatusCodes.NETWORK_ERROR -> "No connection. Check your internet and try again."
            // 10 = DEVELOPER_ERROR: Google does not recognise this package + signing certificate.
            CommonStatusCodes.DEVELOPER_ERROR ->
                "Google doesn't recognise this build of ClawHark (its signing certificate isn't registered for sign-in)."
            null -> "Google sign-in failed: ${error.message ?: "unknown error"}"
            else -> "Google sign-in failed (code $status)."
        }
    }

    /** Google's approval page in a Custom Tab on top of this app, so "back" is always ClawHark. */
    private fun openApproval(url: String) {
        // Demo states carry a fake code; never send a reviewer to Google with it.
        if (BuildConfig.DEBUG && intent?.hasExtra("demo") == true) return
        val tab = CustomTabsIntent.Builder()
            .setColorScheme(CustomTabsIntent.COLOR_SCHEME_DARK)
            .setShowTitle(true)
            .build()
        runCatching { tab.launchUrl(this, Uri.parse(url)) }.onFailure { openUrl(url) }
    }

    /** Clears the Custom Tab off the top of our task once Google has approved. */
    private fun returnToApp() {
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return
        runCatching {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        }
    }

    private companion object {
        const val REFRESH_INTERVAL_MS = 30_000L
    }
}

private data class Tab(val label: String, val icon: ImageVector)

private const val TAB_WATCH = 0
private const val TAB_RECORD = 1
private const val TAB_AGENT = 2

private val TABS = listOf(
    Tab("Watch", Icons.Outlined.Watch),
    Tab("Record", Icons.Outlined.Mic),
    Tab("Agent", Icons.Outlined.Terminal),
    Tab("Settings", Icons.Outlined.Tune)
)

@Composable
private fun CompanionRoot(
    state: UiState,
    viewModel: CompanionViewModel,
    initialTab: Int,
    onCopy: (label: String, text: String) -> Unit,
    onShare: (String) -> Unit,
    onOpenUrl: (String) -> Unit,
    onOpenApproval: (String) -> Unit,
    onReturnToApp: () -> Unit,
    onGoogleSignIn: (webClientId: String) -> Unit
) {
    if (!state.onboardingDone) {
        Box(Modifier.fillMaxSize().systemBarsPadding()) {
            OnboardingScreen(onDone = viewModel::completeOnboarding)
        }
        return
    }

    // Watch is always the first tab and the one the app opens on.
    var tab by rememberSaveable { mutableIntStateOf(if (initialTab in TABS.indices) initialTab else TAB_WATCH) }
    val snackbar = remember { SnackbarHostState() }
    BackHandler(enabled = tab != TAB_WATCH) { tab = TAB_WATCH }

    LaunchedEffect(state.message) {
        val message = state.message ?: return@LaunchedEffect
        viewModel.consumeMessage()
        snackbar.showSnackbar(message)
    }

    Scaffold(
        containerColor = Ink.Background,
        snackbarHost = {
            SnackbarHost(snackbar) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = Ink.Text,
                    contentColor = Ink.Background,
                    shape = MaterialTheme.shapes.large
                )
            }
        },
        bottomBar = {
            Column {
                Box(Modifier.fillMaxWidth().height(1.dp).background(Ink.Hairline))
                NavigationBar(containerColor = Ink.Background, tonalElevation = 0.dp) {
                    TABS.forEachIndexed { index, item ->
                        NavigationBarItem(
                            selected = tab == index,
                            onClick = { tab = index },
                            icon = { Icon(item.icon, contentDescription = null) },
                            label = { Text(item.label, style = MaterialTheme.typography.labelMedium) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Ink.Text,
                                selectedTextColor = Ink.Text,
                                indicatorColor = Ink.RedWash,
                                unselectedIconColor = Ink.TextMuted,
                                unselectedTextColor = Ink.TextMuted
                            )
                        )
                    }
                }
            }
        }
    ) { padding ->
        AnimatedContent(
            targetState = tab,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            modifier = Modifier.padding(padding).fillMaxSize(),
            label = "tab"
        ) { current ->
            when (current) {
                TAB_WATCH -> HomeScreen(
                    state = state,
                    onRefresh = { viewModel.refresh(userInitiated = true) },
                    onSelectWatch = viewModel::selectWatch,
                    onInstallOnWatch = viewModel::installOnWatch,
                    onConnectDrive = viewModel::startDriveLink,
                    onUploadNow = viewModel::uploadNow,
                    onOpenAgent = { tab = TAB_AGENT }
                )
                TAB_RECORD -> RecorderScreen(Modifier.fillMaxSize(), onConnectDrive = viewModel::startDriveLink)
                TAB_AGENT -> AgentScreen(
                    state = state,
                    prompt = viewModel.agentPrompt.takeIf { state.oauthConfigured },
                    onToggleScope = viewModel::toggleScope,
                    onCopy = {
                        onCopy("ClawHark agent prompt", it)
                        viewModel.markAgentHandoff()
                    },
                    onShare = {
                        onShare(it)
                        viewModel.markAgentHandoff()
                    },
                    onOpenUrl = onOpenUrl,
                    onConnectDrive = viewModel::startDriveLink
                )
                else -> SettingsScreen(
                    state = state,
                    onRecorder = viewModel::setRecorderEnabled,
                    onPauseWhenNotWorn = viewModel::setPauseWhenNotWorn,
                    onSelectWatch = viewModel::selectWatch,
                    onLinkWatchDrive = viewModel::linkDriveToSelectedWatch,
                    onHealth = viewModel::setHealthMonitoring,
                    onWifiOnly = viewModel::setUploadWifiOnly,
                    onDiagnosticsUpload = viewModel::setDiagnosticsUpload,
                    onPhoneRelay = viewModel::setPhoneRelay,
                    onRecordingOnly = viewModel::setRecordingOnly,
                    onFastFaceUpdates = viewModel::setFastFaceUpdates,
                    onUploadNow = viewModel::uploadNow,
                    onRefreshFace = viewModel::refreshAgentFace,
                    onConnectDrive = viewModel::startDriveLink,
                    onDisconnectDrive = viewModel::disconnectDrive,
                    onOpenUrl = onOpenUrl
                )
            }
        }
    }

    val googleSignIn = state.linkFlow as? LinkFlow.GoogleSignIn
    LaunchedEffect(googleSignIn) {
        if (googleSignIn != null) onGoogleSignIn(googleSignIn.webClientId)
    }

    // Go straight to Google the moment the code exists; the sheet is what the user returns to.
    val awaiting = state.linkFlow as? LinkFlow.Awaiting
    LaunchedEffect(awaiting?.userCode) {
        if (awaiting != null) onOpenApproval(awaiting.approvalUrl)
    }
    // Approved while Google was on top: close it and come back without the user doing anything.
    LaunchedEffect(state.linkFlow is LinkFlow.Done) {
        if (state.linkFlow is LinkFlow.Done) onReturnToApp()
    }

    state.linkFlow?.let { flow ->
        DriveLinkSheet(
            flow = flow,
            watchName = state.watch.name,
            onOpenGoogle = onOpenApproval,
            onCopyCode = {
                onCopy("Google code", it)
                viewModel.say("Code copied.")
            },
            onRetry = {
                viewModel.dismissDriveLink()
                viewModel.startDriveLink()
            },
            onDismiss = viewModel::dismissDriveLink
        )
    }
}
