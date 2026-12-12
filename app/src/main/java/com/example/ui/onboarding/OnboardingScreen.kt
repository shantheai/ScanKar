package com.example.ui.onboarding

import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.os.LocaleListCompat
import com.example.R
import com.example.data.model.AppLanguage
import com.example.ui.theme.ScanKaroSpacing
import com.example.ui.theme.ScanKaroTheme
import kotlinx.coroutines.launch

private data class OnboardingPageData(
    val icon: ImageVector,
    val titleRes: Int,
    val bodyRes: Int,
    val showLanguagePicker: Boolean = false
)

@Composable
fun OnboardingScreen(
    currentLanguage: AppLanguage,
    onSelectLanguage: (AppLanguage) -> Unit,
    onComplete: () -> Unit
) {
    val pages = listOf(
        OnboardingPageData(
            icon = Icons.Outlined.DocumentScanner,
            titleRes = R.string.onboarding_title_1,
            bodyRes = R.string.onboarding_body_1,
            showLanguagePicker = true
        ),
        OnboardingPageData(
            icon = Icons.Outlined.TableChart,
            titleRes = R.string.onboarding_title_2,
            bodyRes = R.string.onboarding_body_2
        ),
        OnboardingPageData(
            icon = Icons.Outlined.Lock,
            titleRes = R.string.onboarding_title_3,
            bodyRes = R.string.onboarding_body_3
        )
    )

    val pagerState = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()
    val extended = ScanKaroTheme.extendedColors

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp)
                    .padding(horizontal = ScanKaroSpacing.xl, vertical = ScanKaroSpacing.lg),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    TextButton(
                        onClick = onComplete,
                        modifier = Modifier.testTag("onboarding_skip_button")
                    ) {
                        Text(stringResource(R.string.onboarding_skip))
                    }
                }

                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) { pageIndex ->
                    val page = pages[pageIndex]
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(vertical = ScanKaroSpacing.lg),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            modifier = Modifier
                                .size(112.dp)
                                .border(1.dp, extended.border, RoundedCornerShape(28.dp)),
                            shape = RoundedCornerShape(28.dp),
                            color = extended.surfaceAlt
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = page.icon,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(54.dp)
                                )
                            }
                        }

                        Spacer(Modifier.height(ScanKaroSpacing.xxl))

                        Text(
                            text = stringResource(page.titleRes),
                            style = MaterialTheme.typography.headlineMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            textAlign = TextAlign.Center
                        )

                        Spacer(Modifier.height(ScanKaroSpacing.md))

                        Text(
                            text = stringResource(page.bodyRes),
                            style = MaterialTheme.typography.bodyLarge,
                            color = extended.textMuted,
                            textAlign = TextAlign.Center
                        )

                        if (page.showLanguagePicker) {
                            Spacer(Modifier.height(ScanKaroSpacing.xl))
                            Text(
                                text = stringResource(R.string.onboarding_choose_language),
                                style = MaterialTheme.typography.labelMedium,
                                color = extended.textMuted
                            )
                            Spacer(Modifier.height(ScanKaroSpacing.sm))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.md),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilterChip(
                                    selected = currentLanguage == AppLanguage.ENGLISH || currentLanguage == AppLanguage.SYSTEM,
                                    onClick = {
                                        onSelectLanguage(AppLanguage.ENGLISH)
                                        AppCompatDelegate.setApplicationLocales(
                                            LocaleListCompat.forLanguageTags("en")
                                        )
                                    },
                                    label = { Text(stringResource(R.string.settings_lang_english)) },
                                    modifier = Modifier.testTag("onboarding_lang_en")
                                )
                                FilterChip(
                                    selected = currentLanguage == AppLanguage.HINDI,
                                    onClick = {
                                        onSelectLanguage(AppLanguage.HINDI)
                                        AppCompatDelegate.setApplicationLocales(
                                            LocaleListCompat.forLanguageTags("hi")
                                        )
                                    },
                                    label = { Text(stringResource(R.string.settings_lang_hindi)) },
                                    modifier = Modifier.testTag("onboarding_lang_hi")
                                )
                            }
                        }
                    }
                }

                // Page dots
                Row(
                    horizontalArrangement = Arrangement.spacedBy(ScanKaroSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(bottom = ScanKaroSpacing.xl)
                ) {
                    repeat(pages.size) { idx ->
                        val active = idx == pagerState.currentPage
                        Box(
                            modifier = Modifier
                                .height(8.dp)
                                .width(if (active) 24.dp else 8.dp)
                                .clip(CircleShape)
                                .background(
                                    if (active) MaterialTheme.colorScheme.primary
                                    else extended.border
                                )
                        )
                    }
                }

                val isLastPage = pagerState.currentPage == pages.lastIndex
                Button(
                    onClick = {
                        if (isLastPage) {
                            onComplete()
                        } else {
                            scope.launch {
                                pagerState.animateScrollToPage(pagerState.currentPage + 1)
                            }
                        }
                    },
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("onboarding_primary_button")
                ) {
                    Text(
                        text = if (isLastPage) {
                            stringResource(R.string.onboarding_get_started)
                        } else {
                            stringResource(R.string.onboarding_next)
                        },
                        style = MaterialTheme.typography.labelLarge
                    )
                    if (!isLastPage) {
                        Spacer(Modifier.width(ScanKaroSpacing.sm))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}
