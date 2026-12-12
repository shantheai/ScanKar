package com.example.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.security.PinLockManager
import com.example.ui.theme.ScanKaroTheme

@Composable
fun PinSetupDialog(
    onDismiss: () -> Unit,
    onPinCreated: (String) -> Unit
) {
    var firstPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var isConfirmStep by remember { mutableStateOf(false) }
    var mismatchError by remember { mutableStateOf(false) }

    val activePin = if (isConfirmStep) confirmPin else firstPin

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
        ) {
            PinPadContent(
                title = stringResource(
                    if (isConfirmStep) R.string.pin_confirm_title else R.string.pin_create_title
                ),
                subtitle = stringResource(
                    if (isConfirmStep) R.string.pin_confirm_subtitle else R.string.pin_create_subtitle
                ),
                enteredCount = activePin.length,
                errorText = if (mismatchError) stringResource(R.string.pin_mismatch_error) else null,
                onDigit = { digit ->
                    mismatchError = false
                    if (!isConfirmStep) {
                        val next = (firstPin + digit).take(PinLockManager.PIN_LENGTH)
                        firstPin = next
                        if (next.length == PinLockManager.PIN_LENGTH) {
                            isConfirmStep = true
                        }
                    } else {
                        val next = (confirmPin + digit).take(PinLockManager.PIN_LENGTH)
                        confirmPin = next
                        if (next.length == PinLockManager.PIN_LENGTH) {
                            if (next == firstPin) {
                                onPinCreated(next)
                            } else {
                                mismatchError = true
                                confirmPin = ""
                            }
                        }
                    }
                },
                onBackspace = {
                    mismatchError = false
                    if (!isConfirmStep) {
                        if (firstPin.isNotEmpty()) firstPin = firstPin.dropLast(1)
                    } else {
                        if (confirmPin.isNotEmpty()) confirmPin = confirmPin.dropLast(1)
                    }
                },
                onCancel = onDismiss
            )
        }
    }
}

@Composable
fun PinEntryDialog(
    title: String,
    subtitle: String,
    allowDismiss: Boolean,
    onVerifyPin: (String) -> Boolean,
    onUnlocked: () -> Unit,
    onDismiss: () -> Unit = {}
) {
    var enteredPin by remember { mutableStateOf("") }
    var wrongPinError by remember { mutableStateOf(false) }

    if (!allowDismiss) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                PinPadContent(
                    title = title,
                    subtitle = subtitle,
                    enteredCount = enteredPin.length,
                    errorText = if (wrongPinError) stringResource(R.string.pin_wrong_error) else null,
                    onDigit = { digit ->
                        wrongPinError = false
                        val next = (enteredPin + digit).take(PinLockManager.PIN_LENGTH)
                        enteredPin = next
                        if (next.length == PinLockManager.PIN_LENGTH) {
                            if (onVerifyPin(next)) {
                                onUnlocked()
                            } else {
                                wrongPinError = true
                                enteredPin = ""
                            }
                        }
                    },
                    onBackspace = {
                        wrongPinError = false
                        if (enteredPin.isNotEmpty()) enteredPin = enteredPin.dropLast(1)
                    },
                    onCancel = null
                )
            }
        }
    } else {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
            ) {
                PinPadContent(
                    title = title,
                    subtitle = subtitle,
                    enteredCount = enteredPin.length,
                    errorText = if (wrongPinError) stringResource(R.string.pin_wrong_error) else null,
                    onDigit = { digit ->
                        wrongPinError = false
                        val next = (enteredPin + digit).take(PinLockManager.PIN_LENGTH)
                        enteredPin = next
                        if (next.length == PinLockManager.PIN_LENGTH) {
                            if (onVerifyPin(next)) {
                                onUnlocked()
                            } else {
                                wrongPinError = true
                                enteredPin = ""
                            }
                        }
                    },
                    onBackspace = {
                        wrongPinError = false
                        if (enteredPin.isNotEmpty()) enteredPin = enteredPin.dropLast(1)
                    },
                    onCancel = onDismiss
                )
            }
        }
    }
}

@Composable
private fun PinPadContent(
    title: String,
    subtitle: String,
    enteredCount: Int,
    errorText: String?,
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit,
    onCancel: (() -> Unit)?
) {
    val ext = ScanKaroTheme.extendedColors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(CircleShape)
                .background(ext.badgeTealBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                tint = ext.badgeTealFg,
                modifier = Modifier.size(26.dp)
            )
        }

        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = ext.textMuted,
            textAlign = TextAlign.Center
        )

        // 4 PIN Dots
        Row(
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(vertical = 8.dp)
        ) {
            repeat(PinLockManager.PIN_LENGTH) { idx ->
                val filled = idx < enteredCount
                Box(
                    modifier = Modifier
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(if (filled) MaterialTheme.colorScheme.primary else ext.surfacePill)
                        .border(
                            width = 1.5.dp,
                            color = if (filled) MaterialTheme.colorScheme.primary else ext.border,
                            shape = CircleShape
                        )
                )
            }
        }

        if (errorText != null) {
            Text(
                text = errorText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center
            )
        } else {
            Spacer(modifier = Modifier.height(16.dp))
        }

        // Numeric Keypad
        val rows = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("", "0", "DEL")
        )
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            rows.forEach { row ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    row.forEach { key ->
                        when (key) {
                            "" -> Spacer(modifier = Modifier.size(64.dp))
                            "DEL" -> Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .clickable(onClick = onBackspace)
                                    .testTag("pin_key_backspace"),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.Backspace,
                                    contentDescription = stringResource(R.string.cd_backspace),
                                    tint = ext.textMuted
                                )
                            }
                            else -> Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(CircleShape)
                                    .background(ext.surfacePill)
                                    .clickable { onDigit(key) }
                                    .testTag("pin_key_$key"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = key,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }

        if (onCancel != null) {
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    }
}
