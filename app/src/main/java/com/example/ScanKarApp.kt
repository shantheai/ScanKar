package com.example

import android.app.Activity
import android.app.Application
import android.os.Bundle
import com.example.data.security.AppLockSessionManager
import com.example.ocr.OcrEngine
import com.example.scanner.BarcodeScannerEngine
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class ScanKarApp : Application() {

    @Inject
    lateinit var appLockSessionManager: AppLockSessionManager

    @Inject
    lateinit var ocrEngine: OcrEngine

    @Inject
    lateinit var barcodeScannerEngine: BarcodeScannerEngine

    private var startedActivities = 0

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityStarted(activity: Activity) {
                if (!activity.isChangingConfigurations) {
                    startedActivities++
                }
            }

            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivityStopped(activity: Activity) {
                if (!activity.isChangingConfigurations) {
                    startedActivities = (startedActivities - 1).coerceAtLeast(0)
                    if (startedActivities == 0) {
                        appLockSessionManager.lockSession()
                    }
                }
            }

            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN || level >= TRIM_MEMORY_RUNNING_LOW) {
            runCatching { ocrEngine.close() }
            runCatching { barcodeScannerEngine.close() }
        }
    }
}
