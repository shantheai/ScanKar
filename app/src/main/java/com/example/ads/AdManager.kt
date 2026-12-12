package com.example.ads

import android.app.Activity

/**
 * Deliberate stub interface for future monetization hooks.
 * No AdMob or third-party ad SDK is included in v0.0.1.
 */
interface AdManager {
    /** Called after a user exports a PDF document. */
    fun onPdfExported(activity: Activity?)

    /** Called after a scan session finishes and saves a document. */
    fun onScanCompleted(activity: Activity?)
}
