package com.example.scanner

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build

enum class WhatsAppTarget(val packageName: String) {
    WHATSAPP("com.whatsapp"),
    WHATSAPP_BUSINESS("com.whatsapp.w4b")
}

object ShareIntentHelper {

    fun findInstalledWhatsApp(context: Context): WhatsAppTarget? {
        return WhatsAppTarget.entries.firstOrNull { target ->
            isPackageInstalled(context, target.packageName)
        }
    }

    private fun isPackageInstalled(context: Context, packageName: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun buildSendIntent(
        uri: Uri,
        mimeType: String,
        title: String,
        targetPackage: String? = null
    ): Intent = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_SUBJECT, title)
        clipData = ClipData.newRawUri(title, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (targetPackage != null) {
            setPackage(targetPackage)
        }
    }

    private fun launchSafely(context: Context, intent: Intent): Boolean {
        if (context !is Activity) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun shareFileToWhatsAppOrChooser(
        context: Context,
        uri: Uri,
        mimeType: String,
        title: String,
        chooserTitle: String
    ): Boolean {
        val wa = findInstalledWhatsApp(context)
        if (wa != null) {
            val waIntent = buildSendIntent(uri, mimeType, title, targetPackage = wa.packageName)
            if (launchSafely(context, waIntent)) {
                return true
            }
        }
        return shareFileSystemChooser(context, uri, mimeType, title, chooserTitle)
    }

    fun shareFileSystemChooser(
        context: Context,
        uri: Uri,
        mimeType: String,
        title: String,
        chooserTitle: String
    ): Boolean {
        val baseIntent = buildSendIntent(uri, mimeType, title)
        val chooser = Intent.createChooser(baseIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return launchSafely(context, chooser)
    }

    fun openExportedFile(context: Context, uri: Uri, mimeType: String): Boolean {
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            clipData = ClipData.newRawUri("Document", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return launchSafely(context, viewIntent)
    }
}
