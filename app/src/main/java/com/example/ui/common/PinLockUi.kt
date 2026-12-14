package com.example.ui.common

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.example.R
import com.example.data.security.PinLockManager
import com.example.ui.theme.ScanKaroTheme
import kotlinx.coroutines.delay

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PinSetupDialog(
    initialPinLength: Int = PinLockManager.DEFAULT_PIN_LENGTH,
    onDismiss: () -> Unit,
    onPinCreated: (String) -> Unit
) {
    val startLength = if (initialPinLength in PinLockManager.ALLOWED_PIN_LENGTHS) {
        initialPinLength
    } else {
        PinLockManager.DEFAULT_PIN_LENGTH
    }
    var selectedLength by remember { mutableIntStateOf(startLength) }
    var firstPin by remember { mutableStateOf("") }
    var confirmPin by remember { mutableStateOf("") }
    var isConfirmStep by remember { mutableStateOf(false) }
    var mismatchError by remember { mutableStateOf(false) }

    val activePin = if (isConfirmStep) confirmPin else firstPin

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            securePolicy = SecureFlagPolicy.SecureOn
        )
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
                pinLength = selectedLength,
                enteredCount = activePin.length,
                errorText = if (mismatchError) stringResource(R.string.pin_mismatch_error) else null,
                inputEnabled = true,
                isVerifying = false,
                headerContent = if (!isConfirmStep) {
                    {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            SingleChoiceSegmentedButtonRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("pin_length_selector")
                            ) {
                                SegmentedButton(
                                    selected = selectedLength == PinLockManager.PIN_LENGTH_6,
                                    onClick = {
                                        if (selectedLength != PinLockManager.PIN_LENGTH_6) {
                                            selectedLength = PinLockManager.PIN_LENGTH_6
                                            firstPin = ""
                                            confirmPin = ""
                                            mismatchError = false
                                        }
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                                    modifier = Modifier.testTag("pin_length_option_6")
                                ) {
                                    Text(
                                        text = stringResource(R.string.pin_length_6_recommended),
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1
                                    )
                                }
                                SegmentedButton(
                                    selected = selectedLength == PinLockManager.PIN_LENGTH_4,
                                    onClick = {
                                        if (selectedLength != PinLockManager.PIN_LENGTH_4) {
                                            selectedLength = PinLockManager.PIN_LENGTH_4
                                            firstPin = ""
                                            confirmPin = ""
                                            mismatchError = false
                                        }
                                    },
                                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                                    modifier = Modifier.testTag("pin_length_option_4")
                                ) {
                                    Text(
                                        text = stringResource(R.string.pin_length_4),
                                        style = MaterialTheme.typography.labelMedium,
                                        maxLines = 1
                                    )
                                }
                            }
                            if (selectedLength == PinLockManager.PIN_LENGTH_4) {
                                Text(
                                    text = stringResource(R.string.pin_length_4_warning),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.testTag("pin_length_4_warning")
                                )
                            }
                        }
                    }
                } else {
                    null
                },
                onDigit = { digit ->
                    mismatchError = false
                    if (!isConfirmStep) {
                        val next = (firstPin + digit).take(selectedLength)
                        firstPin = next
                        if (next.length == selectedLength) {
                            isConfirmStep = true
                        }
                    } else {
                        val next = (confirmPin + digit).take(selectedLength)
                        confirmPin = next
                        if (next.length == selectedLength) {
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
                onCancel = onDismiss,
                onBiometricClick = null
            )
        }
    }
}

@Composable
fun PinEntryDialog(
    title: String,
    subtitle: String,
    expectedPinLength: Int = PinLockManager.PIN_LENGTH_4,
    allowDismiss: Boolean = true,
    errorMessage: String? = null,
    lockoutRemainingSeconds: Long = 0L,
    isVerifying: Boolean = false,
    onLockoutExpired: () -> Unit = {},
    onBiometricClick: (() -> Unit)? = null,
    onDismiss: () -> Unit = {},
    onSubmitPin: (String) -> Unit
) {
    val pinLength = if (expectedPinLength in PinLockManager.ALLOWED_PIN_LENGTHS) {
        expectedPinLength
    } else {
        PinLockManager.PIN_LENGTH_4
    }
    var enteredPin by remember(pinLength) { mutableStateOf("") }
    var liveLockoutSeconds by remember(lockoutRemainingSeconds) {
        mutableLongStateOf(lockoutRemainingSeconds.coerceAtLeast(0L))
    }

    LaunchedEffect(lockoutRemainingSeconds) {
        liveLockoutSeconds = lockoutRemainingSeconds.coerceAtLeast(0L)
        while (liveLockoutSeconds > 0L) {
            delay(1_000L)
            liveLockoutSeconds = (liveLockoutSeconds - 1L).coerceAtLeast(0L)
            if (liveLockoutSeconds == 0L) {
                onLockoutExpired()
            }
        }
    }

    val effectiveErrorText = if (liveLockoutSeconds > 0L) {
        stringResource(R.string.pin_lockout_error, liveLockoutSeconds)
    } else {
        errorMessage
    }
    val inputEnabled = !isVerifying && liveLockoutSeconds == 0L
    val effectiveBiometricClick = if (inputEnabled) onBiometricClick else null

    if (!allowDismiss) {
        // Consume system Back on full-screen App Lock surface so it cannot be dismissed
        BackHandler(enabled = true) {}
        Surface(
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier
                .fillMaxSize()
                .testTag("app_lock_overlay")
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                PinPadContent(
                    title = title,
                    subtitle = subtitle,
                    pinLength = pinLength,
                    enteredCount = enteredPin.length,
                    errorText = effectiveErrorText,
                    inputEnabled = inputEnabled,
                    isVerifying = isVerifying,
                    onDigit = { digit ->
                        if (!inputEnabled) return@PinPadContent
                        val next = (enteredPin + digit).take(pinLength)
                        if (next.length == pinLength) {
                            enteredPin = ""
                            onSubmitPin(next)
                        } else {
                            enteredPin = next
                        }
                    },
                    onBackspace = {
                        if (!inputEnabled) return@PinPadContent
                        if (enteredPin.isNotEmpty()) enteredPin = enteredPin.dropLast(1)
                    },
                    onCancel = null,
                    onBiometricClick = effectiveBiometricClick
                )
            }
        }
    } else {
        Dialog(
            onDismissRequest = onDismiss,
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                securePolicy = SecureFlagPolicy.SecureOn
            )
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
                    pinLength = pinLength,
                    enteredCount = enteredPin.length,
                    errorText = effectiveErrorText,
                    inputEnabled = inputEnabled,
                    isVerifying = isVerifying,
                    onDigit = { digit ->
                        if (!inputEnabled) return@PinPadContent
                        val next = (enteredPin + digit).take(pinLength)
                        if (next.length == pinLength) {
                            enteredPin = ""
                            onSubmitPin(next)
                        } else {
                            enteredPin = next
                        }
                    },
                    onBackspace = {
                        if (!inputEnabled) return@PinPadContent
                        if (enteredPin.isNotEmpty()) enteredPin = enteredPin.dropLast(1)
                    },
                    onCancel = onDismiss,
                    onBiometricClick = effectiveBiometricClick
                )
            }
        }
    }
}

@Composable
private fun PinPadContent(
    title: String,
    subtitle: String,
    pinLength: Int = PinLockManager.PIN_LENGTH_4,
    enteredCount: Int,
    errorText: String?,
    inputEnabled: Boolean,
    isVerifying: Boolean,
    headerContent: (@Composable () -> Unit)? = null,
    onDigit: (String) -> Unit,
    onBackspace: () -> Unit,
    onCancel: (() -> Unit)?,
    onBiometricClick: (() -> Unit)?
) {
    val ext = ScanKaroTheme.extendedColors
    val dotsDescription = stringResource(
        R.string.cd_pin_dots_progress,
        enteredCount,
        pinLength
    )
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
            if (isVerifying) {
                CircularProgressIndicator(
                    modifier = Modifier.size(24.dp),
                    strokeWidth = 2.5.dp,
                    color = ext.badgeTealFg
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Lock,
                    contentDescription = null,
                    tint = ext.badgeTealFg,
                    modifier = Modifier.size(26.dp)
                )
            }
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

        headerContent?.invoke()

        // PIN Dots with TalkBack progress semantics (4 or 6 digits)
        Row(
            horizontalArrangement = Arrangement.spacedBy(if (pinLength >= 6) 12.dp else 16.dp),
            modifier = Modifier
                .padding(vertical = 8.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = dotsDescription
                }
        ) {
            repeat(pinLength) { idx ->
                val filled = idx < enteredCount
                Box(
                    modifier = Modifier
                        .size(if (pinLength >= 6) 14.dp else 16.dp)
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
                textAlign = TextAlign.Center,
                modifier = Modifier.testTag("pin_error_message")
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
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.alpha(if (inputEnabled) 1f else 0.45f)
        ) {
            rows.forEach { row ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    row.forEach { key ->
                        when (key) {
                            "" -> Spacer(modifier = Modifier.size(64.dp))
                            "DEL" -> {
                                val backspaceLabel = stringResource(R.string.cd_backspace)
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(CircleShape)
                                        .clickable(
                                            enabled = inputEnabled,
                                            role = Role.Button,
                                            onClickLabel = backspaceLabel,
                                            onClick = onBackspace
                                        )
                                        .semantics { contentDescription = backspaceLabel }
                                        .testTag("pin_key_backspace"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Backspace,
                                        contentDescription = null,
                                        tint = ext.textMuted
                                    )
                                }
                            }
                            else -> {
                                val digitLabel = stringResource(R.string.cd_pin_digit, key)
                                Box(
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(CircleShape)
                                        .background(ext.surfacePill)
                                        .clickable(
                                            enabled = inputEnabled,
                                            role = Role.Button,
                                            onClickLabel = digitLabel,
                                            onClick = { onDigit(key) }
                                        )
                                        .semantics { contentDescription = digitLabel }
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
        }

        if (onBiometricClick != null) {
            OutlinedButton(
                onClick = onBiometricClick,
                enabled = inputEnabled,
                modifier = Modifier.testTag("pin_biometric_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Fingerprint,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.pin_use_biometric))
            }
        }

        if (onCancel != null) {
            TextButton(onClick = onCancel) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    }
}
