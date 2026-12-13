package com.example.ui.navigation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.R
import com.example.data.model.ScanStudioMode
import com.example.data.repository.AppSettings
import com.example.data.security.AppLockSessionManager
import com.example.data.security.AppPinVerifyResult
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
data class DocumentViewerRoute(val documentId: Long)

@Serializable
data object MoreSettingsRoute

@Serializable
data object PdfToolsRoute

@Serializable
data class ScanStudioRoute(val initialMode: String = ScanStudioMode.SINGLE.name)

@Composable
fun ScanKarNavGraph(
    appSettings: AppSettings,
    appLockSessionManager: AppLockSessionManager,
    navController: NavHostController = rememberNavController()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isSessionUnlocked by appLockSessionManager.isSessionUnlocked.collectAsStateWithLifecycle()
    var appLockError by remember { mutableStateOf<String?>(null) }

    val requiresAppLock = appSettings.hasCompletedOnboarding &&
        appSettings.appLockEnabled &&
        appSettings.hasPinConfigured &&
        !isSessionUnlocked

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = MainRoute
        ) {
            composable<MainRoute> {
                MainShellScreen(
                    loadedAppSettings = appSettings,
                    onOpenDocument = { docId ->
                        navController.navigate(DocumentViewerRoute(docId))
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
                    onOpenDocument = { docId ->
                        navController.navigate(DocumentViewerRoute(docId))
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
                    onNavigateBack = { navController.popBackStack() },
                    onOpenDocument = { docId ->
                        navController.navigate(DocumentViewerRoute(docId)) {
                            popUpTo<ScanStudioRoute> { inclusive = true }
                        }
                    }
                )
            }

            composable<DocumentViewerRoute> {
                DocumentViewerScreen(
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable<MoreSettingsRoute> {
                MoreSettingsScreen(
                    onNavigateBack = { navController.popBackStack() }
                )
            }
        }

        // Hoisted App-Wide PIN Lock overlay above ALL navigation routes
        if (requiresAppLock) {
            PinEntryDialog(
                title = stringResource(R.string.pin_unlock_app_title),
                subtitle = stringResource(R.string.pin_unlock_app_subtitle),
                allowDismiss = false,
                errorMessage = appLockError,
                onSubmitPin = { enteredPin ->
                    scope.launch {
                        when (val result = appLockSessionManager.verifyPin(enteredPin)) {
                            AppPinVerifyResult.Success -> {
                                appLockError = null
                                appLockSessionManager.unlockSession()
                            }
                            is AppPinVerifyResult.Incorrect -> {
                                appLockError = context.getString(R.string.pin_wrong_error)
                            }
                            is AppPinVerifyResult.LockedOut -> {
                                appLockError = context.getString(
                                    R.string.pin_lockout_error,
                                    result.remainingSeconds
                                )
                            }
                        }
                    }
                }
            )
        }
    }
}
