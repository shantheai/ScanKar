package com.example.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.repository.DocumentOcrProgress
import com.example.ui.theme.ScanKaroSpacing
import com.example.ui.theme.ScanKaroTheme
import com.example.ui.tools.ToolOperationProgress

/**
 * PERF-01 & ENG-02: Compact determinate progress banner with Cancel affordance for long-running
 * target-KB compression and document-level OCR operations.
 */
@Composable
fun ToolOperationProgressBanner(
    progress: ToolOperationProgress?,
    isBusy: Boolean,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (progress == null) {
        if (isBusy) {
            val workingCd = stringResource(R.string.a11y_working)
            LinearProgressIndicator(
                modifier = modifier
                    .fillMaxWidth()
                    .semantics {
                        contentDescription = workingCd
                        liveRegion = LiveRegionMode.Polite
                    },
                color = MaterialTheme.colorScheme.primary
            )
        }
        return
    }

    val label = when (progress) {
        is ToolOperationProgress.TargetKb -> stringResource(
            R.string.tool_progress_compressing,
            (progress.progress.tierIndex + 1).coerceAtMost(progress.progress.totalTiers.coerceAtLeast(1)),
            progress.progress.totalTiers.coerceAtLeast(1),
            progress.progress.pagesDone.coerceAtLeast(0),
            progress.progress.totalPages.coerceAtLeast(1)
        )
        is ToolOperationProgress.DocumentOcr -> stringResource(
            R.string.tool_progress_ocr,
            progress.progress.currentPage.coerceAtLeast(1),
            progress.progress.totalPages.coerceAtLeast(1)
        )
    }

    val fraction = when (progress) {
        is ToolOperationProgress.TargetKb -> {
            val totalSteps = (progress.progress.totalTiers.coerceAtLeast(1) * progress.progress.totalPages.coerceAtLeast(1))
            val completedSteps = progress.progress.tierIndex * progress.progress.totalPages.coerceAtLeast(1) +
                progress.progress.pagesDone.coerceAtLeast(0)
            (completedSteps.toFloat() / totalSteps.toFloat()).coerceIn(0.05f, 1f)
        }
        is ToolOperationProgress.DocumentOcr -> {
            (progress.progress.currentPage.toFloat() / progress.progress.totalPages.coerceAtLeast(1).toFloat())
                .coerceIn(0.05f, 1f)
        }
    }

    DeterminateCancellableProgressCard(
        label = label,
        fraction = fraction,
        onCancel = onCancel,
        modifier = modifier
    )
}

@Composable
fun DocumentOcrProgressBanner(
    progress: DocumentOcrProgress,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val label = stringResource(
        R.string.tool_progress_ocr,
        progress.currentPage.coerceAtLeast(1),
        progress.totalPages.coerceAtLeast(1)
    )
    val fraction = (progress.currentPage.toFloat() / progress.totalPages.coerceAtLeast(1).toFloat())
        .coerceIn(0.05f, 1f)

    DeterminateCancellableProgressCard(
        label = label,
        fraction = fraction,
        onCancel = onCancel,
        modifier = modifier
    )
}

@Composable
private fun DeterminateCancellableProgressCard(
    label: String,
    fraction: Float,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val extended = ScanKaroTheme.extendedColors
    Surface(
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, extended.border),
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = ScanKaroSpacing.lg, vertical = ScanKaroSpacing.sm)
            .testTag("operation_progress_banner")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ScanKaroSpacing.md, vertical = ScanKaroSpacing.sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier.testTag("operation_progress_cancel_button")
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
            Spacer(Modifier.height(4.dp))
            LinearProgressIndicator(
                progress = { fraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        contentDescription = label
                        liveRegion = LiveRegionMode.Polite
                    },
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
