package com.example.ads

import android.app.Activity
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Deliberate no-op implementation of [AdManager].
 * TODO: Replace with ad SDK implementation in a future release when monetization is enabled.
 */
@Singleton
class NoOpAdManager @Inject constructor() : AdManager {
    override fun onPdfExported(activity: Activity?) {
        // Intentional no-op stub
    }

    override fun onScanCompleted(activity: Activity?) {
        // Intentional no-op stub
    }
}
