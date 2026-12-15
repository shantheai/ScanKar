package com.example

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.AppThemeMode
import com.example.data.repository.DocumentRepository
import com.example.data.repository.DocumentToolsRepository
import com.example.data.repository.SettingsRepository
import com.example.data.security.AppLockSessionManager
import com.example.data.security.KeystoreRecoveryExporter
import com.example.ui.navigation.LaunchIntentParser
import com.example.ui.navigation.PendingLaunchAction
import com.example.ui.navigation.ScanKarNavGraph
import com.example.ui.theme.ScanKaroTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    @Inject
    lateinit var settingsRepository: SettingsRepository

    @Inject
    lateinit var appLockSessionManager: AppLockSessionManager

    @Inject
    lateinit var documentRepository: DocumentRepository

    @Inject
    lateinit var documentToolsRepository: DocumentToolsRepository

    @Inject
    lateinit var keystoreRecoveryExporter: KeystoreRecoveryExporter

    private val pendingLaunchAction = MutableStateFlow<PendingLaunchAction?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // V7-MED-02: Default FLAG_SECURE ON immediately on cold start before DataStore resolves
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        if (savedInstanceState == null) {
            pendingLaunchAction.value = LaunchIntentParser.parse(intent)
        }
        enableEdgeToEdge()
        setContent {
            val loadedSettings by settingsRepository.settingsFlow.collectAsStateWithLifecycle(
                initialValue = null
            )
            val isViewingLockedDoc by appLockSessionManager.isViewingLockedDocument
                .collectAsStateWithLifecycle()
            val launchAction by pendingLaunchAction.collectAsStateWithLifecycle()

            val shouldSecureWindow = loadedSettings == null ||
                loadedSettings?.appLockEnabled == true ||
                loadedSettings?.screenshotProtectionEnabled == true ||
                isViewingLockedDoc
            LaunchedEffect(shouldSecureWindow) {
                if (shouldSecureWindow) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                }
            }

            val graceMs = loadedSettings?.appLockGracePeriod?.durationMs ?: 0L
            LaunchedEffect(graceMs) {
                appLockSessionManager.updateGracePeriodMs(graceMs)
            }

            val resolvedThemeMode = loadedSettings?.themeMode ?: AppThemeMode.SYSTEM
            val isDark = when (resolvedThemeMode) {
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
                AppThemeMode.SYSTEM -> isSystemInDarkTheme()
            }
            DisposableEffect(isDark) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDark) {
                        SystemBarStyle.dark(Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
                    }
                )
                onDispose {}
            }
            ScanKaroTheme(themeMode = resolvedThemeMode) {
                val settings = loadedSettings
                if (settings == null) {
                    // Hold neutral themed surface until DataStore emits real settings (prevents onboarding/theme flash)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                    }
                } else {
                    ScanKarNavGraph(
                        appSettings = settings,
                        appLockSessionManager = appLockSessionManager,
                        pendingLaunchAction = launchAction,
                        onConsumeLaunchAction = { pendingLaunchAction.value = null },
                        onImportSharedImages = { uris, ocrLanguage ->
                            documentRepository.importScanResult(
                                pageUris = uris,
                                pdfUri = null,
                                defaultOcrLanguage = ocrLanguage
                            )
                        },
                        onImportSharedPdf = { uri, ocrLanguage ->
                            documentToolsRepository.importPdfDocument(
                                pdfUri = uri,
                                defaultOcrLanguage = ocrLanguage
                            )
                        },
                        onExportRecoveryToTree = { treeUri ->
                            keystoreRecoveryExporter.exportToTreeUri(treeUri)
                        },
                        onResetCorruptedLock = {
                            settingsRepository.resetCorruptedLockState()
                            appLockSessionManager.unlockSession()
                        }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        LaunchIntentParser.parse(intent)?.let { action ->
            pendingLaunchAction.value = action
        }
    }
}
