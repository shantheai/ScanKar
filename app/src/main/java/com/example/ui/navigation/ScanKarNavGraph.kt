package com.example.ui.navigation

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.R
import com.example.data.model.OcrLanguage
import com.example.data.model.ScanStudioMode
import com.example.data.repository.AppSettings
import com.example.data.security.AppLockSessionManager
import com.example.data.security.AppPinVerifyResult
import com.example.data.security.BiometricHelper
import com.example.ui.common.PinEntryDialog
import com.example.ui.main.MainShellScreen
import com.example.ui.scan.ScanStudioScreen
import com.example.ui.settings.MoreSettingsScreen
import com.example.ui.tools.PdfToolsScreen
import com.example.ui.viewer.DocumentViewerScreen
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
data object MainRoute

@Serializable
data class DocumentViewerRoute(
    val documentId: Long,
    val initialTab: Int = 0
)

@Serializable
data object MoreSettingsRoute

@Serializable
data object PdfToolsRoute

@Serializable
data class ScanStudioRoute(
    val initialMode: String = ScanStudioMode.SINGLE.name,
    val appendToDocumentId: Long? = null
)

@Composable
fun ScanKarNavGraph(
    appSettings: AppSettings,
    appLockSessionManager: AppLockSessionManager,
    pendingLaunchAction: PendingLaunchAction? = null,
    onConsumeLaunchAction: () -> Unit = {},
    onImportSharedImages: suspend (List<Uri>, OcrLanguage) -> Long? = { _, _ -> null },
    onImportSharedPdf: suspend (Uri, OcrLanguage) -> Long? = { _, _ -> null },
    navController: NavHostController = rememberNavController()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isSessionUnlocked by appLockSessionManager.isSessionUnlocked.collectAsStateWithLifecycle()
    var appLockError by remember { mutableStateOf<String?>(null) }
    var lockoutSeconds by remember { mutableLongStateOf(0L) }
    var isVerifyingPin by remember { mutableStateOf(false) }
    var isImportingShared by remember { mutableStateOf(false) }
    var pendingOrgActivationCode by rememberSaveable { mutableStateOf<String?>(null) }
    // V7-MED-09: Persist across configuration changes (rotation) so BiometricPrompt never re-fires spuriously
    var biometricAttemptedForLock by rememberSaveable { mutableStateOf(false) }

    val requiresAppLock = appSettings.hasCompletedOnboarding &&
        appSettings.appLockEnabled &&
        (appSettings.hasPinConfigured || appSettings.keystoreDecryptionFailed) &&
        !isSessionUnlocked

    val biometricAvailable = remember(context, appSettings.biometricUnlockEnabled, appSettings.keystoreDecryptionFailed) {
        !appSettings.keystoreDecryptionFailed &&
            appSettings.biometricUnlockEnabled &&
            BiometricHelper.canAuthenticate(context)
    }

    val launchBiometric: () -> Unit = remember(context, biometricAvailable) {
        {
            scope.launch {
                val remaining = appLockSessionManager.remainingLockoutSeconds()
                if (remaining > 0L) {
                    lockoutSeconds = remaining
                    appLockError = context.getString(R.string.pin_lockout_error, remaining)
                    return@launch
                }
                val activity = BiometricHelper.findFragmentActivity(context)
                if (biometricAvailable && activity != null) {
                    BiometricHelper.authenticate(
                        activity = activity,
                        title = context.getString(R.string.pin_unlock_app_title),
                        subtitle = context.getString(R.string.pin_biometric_subtitle),
                        negativeButtonText = context.getString(R.string.pin_use_pin_instead),
                        onSuccess = {
                            scope.launch {
                                val ok = appLockSessionManager.onBiometricUnlockVerified()
                                if (ok) {
                                    appLockError = null
                                    lockoutSeconds = 0L
                                    appLockSessionManager.unlockSession()
                                } else {
                                    val rem = appLockSessionManager.remainingLockoutSeconds()
                                    lockoutSeconds = rem
                                    appLockError = context.getString(R.string.pin_lockout_error, rem)
                                }
                            }
                        },
                        onError = { err -> appLockError = err }
                    )
                }
            }
        }
    }

    LaunchedEffect(requiresAppLock) {
        if (!requiresAppLock) {
            biometricAttemptedForLock = false
            lockoutSeconds = 0L
            appLockError = null
        } else {
            val remaining = appLockSessionManager.remainingLockoutSeconds()
            lockoutSeconds = remaining
            if (appSettings.keystoreDecryptionFailed) {
                appLockError = context.getString(R.string.security_keystore_corrupted_error)
            } else if (biometricAvailable && remaining == 0L && !biometricAttemptedForLock) {
                biometricAttemptedForLock = true
                launchBiometric()
            }
        }
    }

    // Consume external launch actions (widget, launcher shortcuts, share target, scankaro:// deep link)
    // ONLY once onboarding is done and App Lock is unlocked.
    LaunchedEffect(pendingLaunchAction, requiresAppLock, appSettings.hasCompletedOnboarding) {
        val action = pendingLaunchAction ?: return@LaunchedEffect
        if (requiresAppLock || !appSettings.hasCompletedOnboarding) return@LaunchedEffect
        onConsumeLaunchAction()
        when (action) {
            PendingLaunchAction.QuickScan -> {
                navController.navigate(ScanStudioRoute(ScanStudioMode.SINGLE.name)) {
                    launchSingleTop = true
                }
            }
            PendingLaunchAction.ScanIdCard -> {
                navController.navigate(ScanStudioRoute(ScanStudioMode.ID_CARDS.name)) {
                    launchSingleTop = true
                }
            }
            PendingLaunchAction.ImportToPdf -> {
                navController.navigate(PdfToolsRoute) {
                    launchSingleTop = true
                }
            }
            is PendingLaunchAction.OpenDocument -> {
                navController.navigate(DocumentViewerRoute(action.documentId)) {
                    launchSingleTop = true
                }
            }
            is PendingLaunchAction.OrganizationActivation -> {
                pendingOrgActivationCode = action.prefillCode
                navController.navigate(MainRoute) {
                    launchSingleTop = true
                }
            }
            is PendingLaunchAction.OrganizationActivation -> {
                pendingOrgActivationCode = action.prefillCode
                navController.navigate(MainRoute) {
                    launchSingleTop = true
                }
            }
            is PendingLaunchAction.SharedImages -> {
                isImportingShared = true
                try {
                    val docId = onImportSharedImages(action.uris, appSettings.defaultOcrLanguage)
                    if (docId != null) {
                        navController.navigate(DocumentViewerRoute(docId)) {
                            launchSingleTop = true
                        }
                    } else {
                        Toast.makeText(
                            context,
                            context.getString(R.string.share_import_failed),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                } finally {
                    isImportingShared = false
                }
            }
            is PendingLaunchAction.SharedPdf -> {
                isImportingShared = true
                try {
                    val docId = onImportSharedPdf(action.uri, appSettings.defaultOcrLanguage)
                    if (docId != null) {
                        navController.navigate(DocumentViewerRoute(docId)) {
                            launchSingleTop = true
                        }
                    } else {
                        Toast.makeText(
                            context,
                            context.getString(R.string.share_import_failed),
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                } finally {
                    isImportingShared = false
                }
            }
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // SEC-02: Do NOT compose NavHost (or any ModalBottomSheet / AlertDialog / CameraX)
        // while the app is locked. Unmounting NavHost eliminates popup window Z-order bypasses
        // and prevents background camera capture behind the lock screen.
        if (requiresAppLock) {
            PinEntryDialog(
                title = stringResource(R.string.pin_unlock_app_title),
                subtitle = stringResource(R.string.pin_unlock_app_subtitle),
                expectedPinLength = appSettings.pinLength,
                allowDismiss = false,
                errorMessage = appLockError,
                lockoutRemainingSeconds = lockoutSeconds,
                isVerifying = isVerifyingPin,
                onLockoutExpired = {
                    lockoutSeconds = 0L
                    appLockError = null
                },
                onBiometricClick = if (biometricAvailable) launchBiometric else null,
                onSubmitPin = { enteredPin ->
                    if (isVerifyingPin) return@PinEntryDialog
                    scope.launch {
                        isVerifyingPin = true
                        try {
                            when (val result = appLockSessionManager.verifyPin(enteredPin)) {
                                AppPinVerifyResult.Success -> {
                                    appLockError = null
                                    lockoutSeconds = 0L
                                    appLockSessionManager.unlockSession()
                                }
                                is AppPinVerifyResult.Incorrect -> {
                                    lockoutSeconds = 0L
                                    appLockError = context.getString(R.string.pin_wrong_error)
                                }
                                is AppPinVerifyResult.LockedOut -> {
                                    lockoutSeconds = result.remainingSeconds
                                    appLockError = context.getString(
                                        R.string.pin_lockout_error,
                                        result.remainingSeconds
                                    )
                                }
                                AppPinVerifyResult.KeystoreCorrupted -> {
                                    lockoutSeconds = 0L
                                    appLockError = context.getString(R.string.security_keystore_corrupted_error)
                                }
                            }
                        } finally {
                            isVerifyingPin = false
                        }
                    }
                }
            )
        } else {
            NavHost(
                navController = navController,
                startDestination = MainRoute
            ) {
                composable<MainRoute> {
                    MainShellScreen(
                        loadedAppSettings = appSettings,
                        pendingOrgActivationCode = pendingOrgActivationCode,
                        onConsumeOrgActivationCode = { pendingOrgActivationCode = null },
                        onOpenDocument = { docId, initialTab ->
                            navController.navigate(DocumentViewerRoute(docId, initialTab))
                        },
                        onOpenMoreSettings = {
                            navController.navigate(MoreSettingsRoute)
                        },
                        onOpenPdfTools = {
                            navController.navigate(PdfToolsRoute)
                        },
                        onOpenScanStudio = { mode ->
                            navController.navigate(ScanStudioRoute(mode.name))
                        }
                    )
                }

                composable<PdfToolsRoute> {
                    PdfToolsScreen(
                        onNavigateBack = { navController.popBackStack() },
                        onOpenDocument = { docId, initialTab ->
                            navController.navigate(DocumentViewerRoute(docId, initialTab))
                        },
                        onOpenScanStudio = {
                            navController.navigate(ScanStudioRoute(ScanStudioMode.SINGLE.name))
                        }
                    )
                }

                composable<ScanStudioRoute> { backStackEntry ->
                    val route = backStackEntry.toRoute<ScanStudioRoute>()
                    ScanStudioScreen(
                        initialModeName = route.initialMode,
                        appendToDocumentId = route.appendToDocumentId,
                        onNavigateBack = { navController.popBackStack() },
                        onOpenDocument = { docId, initialTab ->
                            if (route.appendToDocumentId != null && route.appendToDocumentId == docId) {
                                navController.popBackStack()
                            } else {
                                navController.navigate(DocumentViewerRoute(docId, initialTab)) {
                                    popUpTo<ScanStudioRoute> { inclusive = true }
                                }
                            }
                        }
                    )
                }

                composable<DocumentViewerRoute> {
                    DocumentViewerScreen(
                        onNavigateBack = { navController.popBackStack() },
                        onScanMorePages = { docId ->
                            navController.navigate(
                                ScanStudioRoute(
                                    initialMode = ScanStudioMode.SINGLE.name,
                                    appendToDocumentId = docId
                                )
                            )
                        }
                    )
                }

                composable<MoreSettingsRoute> {
                    MoreSettingsScreen(
                        onNavigateBack = { navController.popBackStack() }
                    )
                }
            }

            if (isImportingShared) {
                val importingText = stringResource(R.string.share_importing_progress)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Column(
                            modifier = Modifier
                                .padding(horizontal = 24.dp, vertical = 20.dp)
                                .semantics {
                                    contentDescription = importingText
                                    liveRegion = LiveRegionMode.Polite
                                },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                            Text(
                                text = importingText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
        }
    }
}
