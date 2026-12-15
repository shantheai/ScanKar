package com.example.ui.common

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Badge
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.data.model.BarcodeDetection
import com.example.data.model.BarcodeKind
import com.example.ui.theme.ScanKaroSpacing
import com.example.ui.theme.ScanKaroTheme

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickScanActionsSheet(
    allowGalleryImport: Boolean,
    onDismiss: () -> Unit,
    onImportPhotos: () -> Unit,
    onStartIdCard: () -> Unit,
    onScanBarcode: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = ScanKaroSpacing.lg)
        ) {
            Text(
                text = stringResource(R.string.quick_actions_title),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            if (allowGalleryImport) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.action_import_photos)) },
                    supportingContent = { Text(stringResource(R.string.quick_action_import_sub)) },
                    leadingContent = {
                        Icon(
                            imageVector = Icons.Default.PhotoLibrary,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    },
                    modifier = Modifier
                        .clickable {
                            onDismiss()
                            onImportPhotos()
                        }
                        .testTag("quick_action_import")
                )
            }

            ListItem(
                headlineContent = { Text(stringResource(R.string.quick_action_id_card)) },
                supportingContent = { Text(stringResource(R.string.quick_action_id_card_sub)) },
                leadingContent = {
                    Icon(
                        imageVector = Icons.Default.Badge,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                modifier = Modifier
                    .clickable {
                        onDismiss()
                        onStartIdCard()
                    }
                    .testTag("quick_action_id_card")
            )

            ListItem(
                headlineContent = { Text(stringResource(R.string.quick_action_qr_scan)) },
                supportingContent = { Text(stringResource(R.string.quick_action_qr_scan_sub)) },
                leadingContent = {
                    Icon(
                        imageVector = Icons.Default.QrCodeScanner,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                },
                modifier = Modifier
                    .clickable {
                        onDismiss()
                        onScanBarcode()
                    }
                    .testTag("quick_action_qr")
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IdCardCaptureSheet(
    onDismiss: () -> Unit,
    onCreateIdSheet: (frontUri: Uri, backUri: Uri, title: String?) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var frontUri by remember { mutableStateOf<Uri?>(null) }
    var backUri by remember { mutableStateOf<Uri?>(null) }
    var cardTitle by remember { mutableStateOf("") }
    val extended = ScanKaroTheme.extendedColors

    val frontPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) frontUri = uri }

    val backPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) backUri = uri }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(ScanKaroSpacing.md)
        ) {
            Text(
                text = stringResource(R.string.id_card_sheet_title),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = stringResource(R.string.id_card_sheet_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = extended.textMuted
            )

            // Always-visible label above input (Hindi-safe)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.id_card_name_label),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                OutlinedTextField(
                    value = cardTitle,
                    onValueChange = { cardTitle = it },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.id_card_name_placeholder)) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("id_card_title_input")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.md)
            ) {
                IdCardSideSlot(
                    label = stringResource(R.string.id_card_front_label),
                    uri = frontUri,
                    onClick = {
                        frontPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("id_card_pick_front")
                )
                IdCardSideSlot(
                    label = stringResource(R.string.id_card_back_label),
                    uri = backUri,
                    onClick = {
                        backPicker.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                        )
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("id_card_pick_back")
                )
            }

            Spacer(Modifier.height(4.dp))

            Button(
                onClick = {
                    val f = frontUri
                    val b = backUri
                    if (f != null && b != null) {
                        onCreateIdSheet(f, b, cardTitle.trim().takeIf { it.isNotEmpty() })
                        onDismiss()
                    }
                },
                enabled = frontUri != null && backUri != null,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .testTag("id_card_create_button")
            ) {
                Text(stringResource(R.string.id_card_create_cta))
            }

            Spacer(Modifier.height(ScanKaroSpacing.md))
        }
    }
}

@Composable
private fun IdCardSideSlot(
    label: String,
    uri: Uri?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extended = ScanKaroTheme.extendedColors
    OutlinedCard(
        onClick = onClick,
        border = BorderStroke(
            width = if (uri != null) 2.dp else 1.dp,
            color = if (uri != null) extended.success else extended.border
        ),
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(ScanKaroSpacing.sm),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(85.6f / 54.0f)
                    .clip(RoundedCornerShape(8.dp)),
                contentAlignment = Alignment.Center
            ) {
                if (uri != null) {
                    AsyncImage(
                        model = uri,
                        contentDescription = label,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Surface(
                        color = extended.surfaceAlt,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Badge,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(32.dp)
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (uri != null) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = extended.success,
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BarcodeResultsBottomSheet(
    detections: List<BarcodeDetection>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val extended = ScanKaroTheme.extendedColors
    val copiedToast = stringResource(R.string.toast_copied)
    var pendingUnsafeUri by remember { mutableStateOf<Uri?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                text = stringResource(R.string.barcode_results_title),
                style = MaterialTheme.typography.titleLarge
            )
            Spacer(Modifier.height(ScanKaroSpacing.sm))

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(ScanKaroSpacing.md),
                modifier = Modifier.fillMaxWidth()
            ) {
                items(detections) { item ->
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = extended.surfaceAlt,
                        border = BorderStroke(1.dp, extended.border),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(ScanKaroSpacing.md),
                            verticalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm)
                        ) {
                            Text(
                                text = item.formatLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = item.displayValue,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("QR", item.rawValue))
                                        Toast.makeText(context, copiedToast, Toast.LENGTH_SHORT).show()
                                    },
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.testTag("barcode_copy_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.viewer_ocr_copy))
                                }

                                if (item.kind != BarcodeKind.TEXT) {
                                    Button(
                                        onClick = {
                                            val uri = when (item.kind) {
                                                BarcodeKind.PHONE ->
                                                    if (item.rawValue.startsWith("tel:", ignoreCase = true)) Uri.parse(item.rawValue)
                                                    else Uri.parse("tel:${item.rawValue}")
                                                BarcodeKind.EMAIL ->
                                                    if (item.rawValue.startsWith("mailto:", ignoreCase = true)) Uri.parse(item.rawValue)
                                                    else Uri.parse("mailto:${item.rawValue}")
                                                else -> Uri.parse(item.rawValue)
                                            }
                                            if (isSafeBarcodeUriScheme(uri)) {
                                                try {
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                                                } catch (_: Exception) {
                                                    Toast.makeText(context, item.rawValue, Toast.LENGTH_SHORT).show()
                                                }
                                            } else {
                                                pendingUnsafeUri = uri
                                            }
                                        },
                                        shape = MaterialTheme.shapes.small,
                                        modifier = Modifier.testTag("barcode_open_button")
                                    ) {
                                        Icon(
                                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.action_open))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(ScanKaroSpacing.md))
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.End)
            ) {
                Text(stringResource(R.string.action_close))
            }
            Spacer(Modifier.height(ScanKaroSpacing.sm))
        }
    }

    pendingUnsafeUri?.let { unsafeUri ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingUnsafeUri = null },
            title = { Text(stringResource(R.string.barcode_external_scheme_title)) },
            text = {
                Text(
                    text = stringResource(R.string.barcode_external_scheme_msg, unsafeUri.toString()),
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingUnsafeUri = null
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, unsafeUri))
                        } catch (_: Exception) {
                            Toast.makeText(context, unsafeUri.toString(), Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.testTag("barcode_unsafe_confirm_btn")
                ) {
                    Text(stringResource(R.string.action_open))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingUnsafeUri = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

internal fun isSafeBarcodeUriScheme(uri: Uri): Boolean {
    val scheme = uri.scheme?.lowercase(java.util.Locale.ROOT) ?: return false
    return scheme in SAFE_BARCODE_SCHEMES
}

private val SAFE_BARCODE_SCHEMES = setOf("http", "https", "tel", "mailto", "upi", "sms")
