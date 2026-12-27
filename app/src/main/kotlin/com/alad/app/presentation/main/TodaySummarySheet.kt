package com.alad.app.presentation.main

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Podcasts
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.alad.app.R
import com.alad.app.core.config.AppConstants
import com.alad.app.core.locale.LocaleHelper
import com.alad.app.core.model.DailyUsageStats
import com.alad.app.core.usage.UsageCalculator
import com.alad.app.core.usage.UsageCostDisplayMode
import com.alad.app.presentation.components.AdaptivePair
import com.alad.app.presentation.components.AladTestTags
import com.alad.app.ui.theme.LocalEditorialColors
import com.alad.app.ui.theme.LocalSmoothPastelColors
import com.alad.app.ui.theme.rememberMotionPolicy
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodaySummarySheet(
    stats: DailyUsageStats,
    accountTier: String,
    apiKey: String,
    appLocale: String,
    isConnected: Boolean,
    onReadLiveStats: () -> DailyUsageStats,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val motionPolicy = rememberMotionPolicy()
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var displayedStats by remember(stats) { mutableStateOf(onReadLiveStats()) }

    LaunchedEffect(isConnected, stats) {
        displayedStats = onReadLiveStats()
        while (isConnected) {
            delay(1_000L)
            displayedStats = onReadLiveStats()
        }
    }

    val isVi = LocaleHelper.isVietnamese(context, appLocale)
    val dismissAnimated: () -> Unit = {
        if (motionPolicy.reducedMotion) {
            onDismiss()
        } else {
            scope.launch {
                runCatching { sheetState.hide() }
                onDismiss()
            }
        }
    }

    val smooth = LocalSmoothPastelColors.current
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        containerColor = smooth.card,
        contentColor = smooth.ink,
        tonalElevation = 0.dp
    ) {
        TodaySummarySheetContent(
            stats = displayedStats,
            accountTier = accountTier,
            apiKey = apiKey,
            isVietnamese = isVi,
            onClose = dismissAnimated,
            onOpenExternalUrl = { url ->
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }
            }
        )
    }
}

@Composable
fun TodaySummarySheetContent(
    stats: DailyUsageStats,
    accountTier: String,
    apiKey: String,
    isVietnamese: Boolean,
    onClose: () -> Unit,
    onOpenExternalUrl: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val config = LocalConfiguration.current
    val screenHeightDp = config.screenHeightDp
    val fontScale = config.fontScale
    val maxSheetHeightDp = if (screenHeightDp <= 620) {
        (screenHeightDp * 0.92f).dp
    } else {
        (screenHeightDp * 0.88f).dp
    }

    val display = UsageCalculator.resolveUsageDisplay(
        accountTier = accountTier,
        stats = stats,
        isVertexExpressKey = AppConstants.isVertexExpressKey(apiKey)
    )
    val isPaid = display.isPaidTier
    val durationText = UsageCalculator.formatDuration(stats.todaySeconds, isVietnamese)
    val tokensText = if (display.hasApiUsage) {
        stringResource(R.string.tokens_format, display.promptTokens, display.responseTokens)
    } else {
        stringResource(R.string.awaiting_api_usage)
    }

    val costText = when (display.costDisplayMode) {
        UsageCostDisplayMode.FREE_TIER -> stringResource(R.string.free_tier_cost)
        UsageCostDisplayMode.PAID_ESTIMATED_USD -> display.formattedUsd
        UsageCostDisplayMode.PAID_AWAITING_USAGE -> stringResource(R.string.awaiting_api_usage)
    }

    val externalUrl = display.externalUrl
    val externalLabel = stringResource(if (isPaid) R.string.billing_link else R.string.rate_limits_link)
    val showVertexHint = display.showVertexHint

    Column(
        modifier = modifier
            .testTag(AladTestTags.TODAY_SUMMARY_SHEET)
            .fillMaxWidth()
            .heightIn(max = maxSheetHeightDp)
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header Row
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.today_summary_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onClose,
                modifier = Modifier
                    .size(48.dp)
                    .testTag(AladTestTags.TODAY_SUMMARY_CLOSE_BTN)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.close),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // A1 Top Row: 2-column horizontal metric cards (stacks at extreme fontScale >= 1.7f)
        AdaptivePair(
            stack = fontScale >= 1.7f,
            first = { mod ->
                SummaryMetricCard(
                    icon = Icons.Default.Schedule,
                    label = stringResource(R.string.today_duration_label),
                    value = durationText,
                    valueTag = AladTestTags.TODAY_DURATION_VALUE,
                    modifier = mod
                )
            },
            second = { mod ->
                SummaryMetricCard(
                    icon = Icons.Default.Podcasts,
                    label = stringResource(R.string.today_sessions_label),
                    value = stats.todaySessions.toString(),
                    valueTag = AladTestTags.TODAY_SESSIONS_VALUE,
                    modifier = mod
                )
            }
        )

        // A1 Bottom Row: Full-width Token & Reference Cost card
        val editorial = LocalEditorialColors.current
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            border = BorderStroke(1.dp, editorial.outlineHairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (fontScale >= 1.5f) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = stringResource(R.string.today_usage_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = stringResource(if (isPaid) R.string.tier_paid_label else R.string.tier_free_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.today_usage_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = stringResource(if (isPaid) R.string.tier_paid_label else R.string.tier_free_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                // Reactive 429 Quota Badge
                if (display.showQuota429Badge) {
                    Row(
                        modifier = Modifier
                            .testTag(AladTestTags.TODAY_QUOTA_429_BADGE)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.errorContainer)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.quota_429_badge),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }

                // Key-Value Rows
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SummaryKeyValueRow(
                        label = stringResource(R.string.today_tokens_label),
                        value = tokensText,
                        valueTag = AladTestTags.TODAY_TOKENS_VALUE,
                        stacked = fontScale >= 1.5f
                    )
                    SummaryKeyValueRow(
                        label = stringResource(R.string.today_cost_label),
                        value = costText,
                        valueTag = AladTestTags.TODAY_COST_VALUE,
                        stacked = fontScale >= 1.5f
                    )
                }

                if (!isPaid) {
                    Text(
                        text = stringResource(R.string.free_tier_verify_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Text(
                    text = stringResource(R.string.ref_pricing_date, AppConstants.PRICING_EFFECTIVE_DATE),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag(AladTestTags.TODAY_PRICING_DATE)
                )

                FilledTonalButton(
                    onClick = { onOpenExternalUrl(externalUrl) },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .testTag(AladTestTags.TODAY_AISTUDIO_LINK)
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text(
                        text = externalLabel,
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }

                if (showVertexHint) {
                    Text(
                        text = stringResource(R.string.vertex_express_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Text(
            text = stringResource(R.string.midnight_reset_note),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun SummaryMetricCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    valueTag: String,
    modifier: Modifier = Modifier
) {
    val editorial = LocalEditorialColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, editorial.outlineHairline),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag(valueTag)
            )
        }
    }
}

@Composable
private fun SummaryKeyValueRow(
    label: String,
    value: String,
    valueTag: String,
    stacked: Boolean = false
) {
    if (stacked) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.testTag(valueTag)
            )
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.End,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .testTag(valueTag)
            )
        }
    }
}
