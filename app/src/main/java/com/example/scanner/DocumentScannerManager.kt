package com.example.scanner

import android.app.Activity
import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import com.example.data.model.ScannerCleanupMode
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.mlkit.vision.documentscanner.GmsDocumentScanner
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.tasks.await
import javax.inject.Inject
import javax.inject.Singleton

sealed interface PlayServicesStatus {
    data object Available : PlayServicesStatus
    data class Unavailable(
        val errorCode: Int,
        val isUserResolvable: Boolean
    ) : PlayServicesStatus
}

data class ScannedPayload(
    val pageUris: List<Uri>,
    val pdfUri: Uri?
)

/**
 * Wraps Google ML Kit Document Scanner API, Play Services availability checks,
 * dynamic module pre-checks, cleanup mode preferences, and defensive result parsing.
 */
@Singleton
class DocumentScannerManager @Inject constructor(
    @ApplicationContext private val context: Context
) {

    fun checkPlayServicesAvailability(): PlayServicesStatus {
        val apiAvailability = GoogleApiAvailability.getInstance()
        val resultCode = apiAvailability.isGooglePlayServicesAvailable(context)
        return if (resultCode == ConnectionResult.SUCCESS) {
            PlayServicesStatus.Available
        } else {
            PlayServicesStatus.Unavailable(
                errorCode = resultCode,
                isUserResolvable = apiAvailability.isUserResolvableError(resultCode)
            )
        }
    }

    fun hasSufficientRamForScanner(): Boolean {
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
                ?: return true
            val memInfo = ActivityManager.MemoryInfo()
            am.getMemoryInfo(memInfo)
            memInfo.totalMem >= MIN_SCANNER_RAM_BYTES
        } catch (_: Exception) {
            true
        }
    }

    fun showPlayServicesResolution(activity: Activity, errorCode: Int) {
        val apiAvailability = GoogleApiAvailability.getInstance()
        if (apiAvailability.isUserResolvableError(errorCode)) {
            apiAvailability.getErrorDialog(activity, errorCode, PLAY_SERVICES_RESOLUTION_REQUEST)
                ?.show()
        }
    }

    private fun buildClient(
        allowGalleryImport: Boolean,
        pageLimit: Int,
        cleanupMode: ScannerCleanupMode
    ): GmsDocumentScanner {
        val gmsMode = when (cleanupMode) {
            ScannerCleanupMode.FULL -> GmsDocumentScannerOptions.SCANNER_MODE_FULL
            ScannerCleanupMode.BASE_WITH_FILTER -> GmsDocumentScannerOptions.SCANNER_MODE_BASE_WITH_FILTER
        }
        val options = GmsDocumentScannerOptions.Builder()
            .setScannerMode(gmsMode)
            .setGalleryImportAllowed(allowGalleryImport)
            .setPageLimit(pageLimit.coerceIn(1, 30))
            .setResultFormats(
                GmsDocumentScannerOptions.RESULT_FORMAT_JPEG,
                GmsDocumentScannerOptions.RESULT_FORMAT_PDF
            )
            .build()
        return GmsDocumentScanning.getClient(options)
    }

    suspend fun warmUpScannerModuleIfNeeded(
        allowGalleryImport: Boolean = true,
        pageLimit: Int = 20,
        cleanupMode: ScannerCleanupMode = ScannerCleanupMode.FULL
    ) {
        if (checkPlayServicesAvailability() !is PlayServicesStatus.Available) return
        try {
            val client = buildClient(
                allowGalleryImport = allowGalleryImport,
                pageLimit = pageLimit,
                cleanupMode = cleanupMode
            )
            val moduleInstall = ModuleInstall.getClient(context)
            val availability = moduleInstall.areModulesAvailable(client).await()
            if (!availability.areModulesAvailable()) {
                val request = ModuleInstallRequest.newBuilder()
                    .addApi(client)
                    .build()
                moduleInstall.installModules(request).await()
            }
        } catch (ce: kotlinx.coroutines.CancellationException) {
            throw ce
        } catch (_: Exception) {
            // Best-effort warm-up; getStartScanIntent will still attempt on-demand install.
        }
    }

    suspend fun getStartScanIntentSender(
        activity: Activity,
        allowGalleryImport: Boolean,
        pageLimit: Int,
        cleanupMode: ScannerCleanupMode = ScannerCleanupMode.FULL
    ): IntentSender {
        val scanner = buildClient(
            allowGalleryImport = allowGalleryImport,
            pageLimit = pageLimit,
            cleanupMode = cleanupMode
        )
        return scanner.getStartScanIntent(activity).await()
    }

    fun parseActivityResult(data: Intent?): ScannedPayload? {
        if (data == null) return null
        return try {
            val result = GmsDocumentScanningResult.fromActivityResultIntent(data) ?: return null
            val pageUris = result.pages?.mapNotNull { it.imageUri }.orEmpty()
            val pdfUri = result.pdf?.uri
            if (pageUris.isEmpty() && pdfUri == null) null else ScannedPayload(pageUris = pageUris, pdfUri = pdfUri)
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val PLAY_SERVICES_RESOLUTION_REQUEST = 9001
        private const val MIN_SCANNER_RAM_BYTES = 1_700_000_000L
    }
}
