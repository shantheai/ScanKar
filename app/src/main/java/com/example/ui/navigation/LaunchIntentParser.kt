package com.example.ui.navigation

import android.content.Intent
import android.net.Uri
import androidx.core.content.IntentCompat

/**
 * Typed incoming launch actions triggered by the Home-screen Quick Scan widget,
 * static app launcher shortcuts, Android Share-target intents (ACTION_SEND / ACTION_SEND_MULTIPLE),
 * or scankaro://doc/{id} deep links.
 */
sealed class PendingLaunchAction {
    data object QuickScan : PendingLaunchAction()
    data object ScanIdCard : PendingLaunchAction()
    data object ImportToPdf : PendingLaunchAction()
    data class OpenDocument(val documentId: Long) : PendingLaunchAction()
    data class OrganizationActivation(val prefillCode: String = "") : PendingLaunchAction()
    data class SharedImages(val uris: List<Uri>) : PendingLaunchAction()
    data class SharedPdf(val uri: Uri) : PendingLaunchAction()
}

object LaunchIntentParser {
    const val ACTION_QUICK_SCAN = "in.scankaro.app.action.QUICK_SCAN"
    const val ACTION_SCAN_ID = "in.scankaro.app.action.SCAN_ID"
    const val ACTION_IMPORT_TO_PDF = "in.scankaro.app.action.IMPORT_TO_PDF"

    private const val DEEP_LINK_SCHEME = "scankaro"
    private const val DEEP_LINK_HOST_DOC = "doc"
    private const val DEEP_LINK_HOST_ORG = "org"
    private val SAFE_ORG_CODE_REGEX = Regex("^[A-Za-z0-9_\\-:.]{0,96}$")

    fun parse(intent: Intent?): PendingLaunchAction? {
        if (intent == null) return null
        return when (intent.action) {
            ACTION_QUICK_SCAN -> PendingLaunchAction.QuickScan
            ACTION_SCAN_ID -> PendingLaunchAction.ScanIdCard
            ACTION_IMPORT_TO_PDF -> PendingLaunchAction.ImportToPdf

            Intent.ACTION_VIEW -> parseDeepLink(intent.data)

            Intent.ACTION_SEND -> {
                val uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                    ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
                    ?: return null
                val mime = intent.type.orEmpty().lowercase()
                when {
                    mime == "application/pdf" || uri.toString().lowercase().endsWith(".pdf") ->
                        PendingLaunchAction.SharedPdf(uri)
                    mime.startsWith("image/") || mime.isEmpty() ->
                        PendingLaunchAction.SharedImages(listOf(uri))
                    else -> null
                }
            }

            Intent.ACTION_SEND_MULTIPLE -> {
                val uris = IntentCompat.getParcelableArrayListExtra(
                    intent,
                    Intent.EXTRA_STREAM,
                    Uri::class.java
                )?.filterNotNull().orEmpty().ifEmpty {
                    val clip = intent.clipData
                    if (clip != null) {
                        (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).uri }
                    } else {
                        emptyList()
                    }
                }
                if (uris.isEmpty()) return null
                PendingLaunchAction.SharedImages(uris)
            }

            else -> null
        }
    }

    internal fun parseDeepLink(uri: Uri?): PendingLaunchAction? {
        if (uri == null) return null
        if (!uri.scheme.equals(DEEP_LINK_SCHEME, ignoreCase = true)) return null
        return when {
            uri.host.equals(DEEP_LINK_HOST_DOC, ignoreCase = true) -> {
                val idSegment = uri.pathSegments.firstOrNull()?.trim().orEmpty()
                val docId = idSegment.toLongOrNull()?.takeIf { it > 0L } ?: return null
                PendingLaunchAction.OpenDocument(docId)
            }
            uri.host.equals(DEEP_LINK_HOST_ORG, ignoreCase = true) -> {
                val rawCode = uri.getQueryParameter("code")?.trim().orEmpty()
                val safeCode = if (SAFE_ORG_CODE_REGEX.matches(rawCode)) rawCode else ""
                PendingLaunchAction.OrganizationActivation(prefillCode = safeCode)
            }
            else -> null
        }
    }
}
