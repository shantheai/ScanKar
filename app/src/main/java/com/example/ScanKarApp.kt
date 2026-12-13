package com.example

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.example.data.security.AppLockSessionManager
import com.example.ocr.OcrEngine
import com.example.scanner.BarcodeScannerEngine
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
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

    override fun onCreate() {
        super.onCreate()
        runCatching { PDFBoxResourceLoader.init(applicationContext) }

        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                appLockSessionManager.onAppForegrounded()
            }

            override fun onStop(owner: LifecycleOwner) {
                appLockSessionManager.onAppBackgrounded()
            }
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
