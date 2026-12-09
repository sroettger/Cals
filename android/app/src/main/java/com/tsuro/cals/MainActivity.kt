package com.tsuro.cals

import android.app.Activity
import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import com.tsuro.cals.health.HealthConnectAvailability
import com.tsuro.cals.health.HealthConnectManager
import com.tsuro.cals.ui.CalsViewModel
import com.tsuro.cals.ui.screens.AuthScreen
import com.tsuro.cals.ui.screens.DeckScreen
import com.tsuro.cals.ui.screens.OnboardingScreen
import com.tsuro.cals.ui.theme.CalsBackground
import com.tsuro.cals.ui.theme.CalsElevated
import com.tsuro.cals.ui.theme.CalsForeground
import com.tsuro.cals.ui.theme.CalsMint
import com.tsuro.cals.ui.theme.CalsTheme

class MainActivity : ComponentActivity() {
    private val viewModel: CalsViewModel by viewModels()
    private var updateReadyToInstall by mutableStateOf(false)
    private var updatePromptedThisSession = false
    private var appUpdateManager: AppUpdateManager? = null

    private val installStateListener = InstallStateUpdatedListener { state ->
        if (state.installStatus() == InstallStatus.DOWNLOADED) {
            updateReadyToInstall = true
        }
    }

    private val updateFlowLauncher = registerForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) {
            updatePromptedThisSession = true
        }
    }

    private var hcPermissionLaunchElapsedMs: Long = 0L

    private val requestHealthPermissions = registerForActivityResult(
        HealthConnectManager.let {
            androidx.health.connect.client.PermissionController.createRequestPermissionResultContract()
        }
    ) { granted ->
        val elapsedMs = android.os.SystemClock.elapsedRealtime() - hcPermissionLaunchElapsedMs
        val missingAny = !granted.containsAll(HealthConnectManager.ALL_PERMISSIONS)
        viewModel.onHealthPermissionsResult()
        // Android Health Connect silently suppresses the dialog (<450ms) once its 2-prompt quota is reached;
        // fall back immediately to Cals' Health Connect system permissions page so the button never feels dead.
        if (elapsedMs in 1L..450L && missingAny) {
            openHealthConnectSettings()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        if (savedInstanceState == null) {
            handleIncomingIntent(intent)
        }

        appUpdateManager = runCatching {
            AppUpdateManagerFactory.create(applicationContext).also {
                it.registerListener(installStateListener)
            }
        }.getOrNull()
        checkPlayInAppUpdate(allowPrompt = true)

        setContent {
            CalsTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = CalsBackground,
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        val session by viewModel.session.collectAsState()
                        val authBusy by viewModel.authBusy.collectAsState()
                        val authMessage by viewModel.authMessage.collectAsState()
                        val deckState by viewModel.deckState.collectAsState()
                        val hcConnected by viewModel.hcConnected.collectAsState()

                        when {
                            session == null -> {
                                AuthScreen(
                                    viewModel = viewModel,
                                    busy = authBusy,
                                    message = authMessage,
                                )
                            }
                            !deckState.initialized -> {
                                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(color = CalsMint)
                                }
                            }
                            deckState.onboardingNeeded -> {
                                OnboardingScreen(
                                    deckState = deckState,
                                    hcConnected = hcConnected,
                                    hcAvailability = viewModel.healthAvailability(),
                                    onRequestHealthConnect = ::launchHealthConnectFlow,
                                    onFinish = viewModel::completeOnboarding,
                                )
                            }
                            else -> {
                                DeckScreen(
                                    viewModel = viewModel,
                                    deckState = deckState,
                                    userEmail = session?.email,
                                    hcConnected = hcConnected,
                                    hcAvailability = viewModel.healthAvailability(),
                                    onRequestHealthConnect = ::launchHealthConnectFlow,
                                    onOpenHealthConnectSettings = ::openHealthConnectSettings,
                                )
                            }
                        }

                        if (updateReadyToInstall) {
                            Surface(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(horizontal = 20.dp, vertical = 14.dp),
                                shape = RoundedCornerShape(999.dp),
                                color = CalsElevated,
                                border = BorderStroke(1.dp, CalsMint.copy(alpha = 0.55f)),
                                shadowElevation = 6.dp,
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 16.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "App update downloaded",
                                        color = CalsForeground,
                                    )
                                    TextButton(
                                        onClick = {
                                            updateReadyToInstall = false
                                            runCatching { appUpdateManager?.completeUpdate() }
                                        }
                                    ) {
                                        Text(
                                            text = "Restart",
                                            color = CalsMint,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun launchHealthConnectFlow() {
        val hc = (application as CalsApp).container.healthConnect
        when (hc.availability()) {
            HealthConnectAvailability.AVAILABLE -> {
                hcPermissionLaunchElapsedMs = android.os.SystemClock.elapsedRealtime()
                runCatching {
                    requestHealthPermissions.launch(HealthConnectManager.ALL_PERMISSIONS)
                }.onFailure {
                    openHealthConnectSettings()
                }
            }
            HealthConnectAvailability.UPDATE_REQUIRED -> {
                runCatching { startActivity(hc.installOrOpenIntent()) }
            }
            HealthConnectAvailability.NOT_SUPPORTED -> Unit
        }
    }

    private fun openHealthConnectSettings() {
        val hc = (application as CalsApp).container.healthConnect
        for (intent in hc.managePermissionsIntents()) {
            if (runCatching { startActivity(intent) }.isSuccess) return
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.onAppForegrounded()
    }

    override fun onResume() {
        super.onResume()
        checkPlayInAppUpdate(allowPrompt = false)
    }

    override fun onDestroy() {
        runCatching { appUpdateManager?.unregisterListener(installStateListener) }
        super.onDestroy()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun checkPlayInAppUpdate(allowPrompt: Boolean) {
        val manager = appUpdateManager ?: return
        manager.appUpdateInfo.addOnSuccessListener { info ->
            if (info.installStatus() == InstallStatus.DOWNLOADED) {
                updateReadyToInstall = true
                return@addOnSuccessListener
            }
            if (allowPrompt &&
                !updatePromptedThisSession &&
                info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE &&
                info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)
            ) {
                updatePromptedThisSession = true
                runCatching {
                    manager.startUpdateFlowForResult(
                        info,
                        updateFlowLauncher,
                        AppUpdateOptions.newBuilder(AppUpdateType.FLEXIBLE).build(),
                    )
                }
            }
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val uri = intent?.data ?: return
        if (uri.scheme == "cals" && uri.host == "auth-callback") {
            viewModel.onOAuthDeepLink(uri.toString())
        }
    }
}
