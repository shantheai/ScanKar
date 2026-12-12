package com.example.scanner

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

    fun shareFileToWhatsAppOrChooser(
        context: Context,
        uri: Uri,
        mimeType: String,
        title: String,
        chooserTitle: String
    ) {
        val wa = findInstalledWhatsApp(context)
        val baseIntent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (wa != null) {
                setPackage(wa.packageName)
            }
        }
        try {
            if (wa != null) {
                context.startActivity(baseIntent)
            } else {
                context.startActivity(Intent.createChooser(baseIntent, chooserTitle))
            }
        } catch (_: Exception) {
            val fallback = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, title)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(fallback, chooserTitle))
        }
    }

    fun shareFileSystemChooser(
        context: Context,
        uri: Uri,
        mimeType: String,
        title: String,
        chooserTitle: String
    ) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, chooserTitle))
    }

    fun openExportedFile(context: Context, uri: Uri, mimeType: String): Boolean {
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mimeType)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return try {
            context.startActivity(viewIntent)
            true
        } catch (_: Exception) {
            false
        }
    }
}
