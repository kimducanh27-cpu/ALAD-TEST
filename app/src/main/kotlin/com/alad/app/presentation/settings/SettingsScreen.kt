package com.alad.app.presentation.settings

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Feedback
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Mail
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alad.app.R
import com.alad.app.core.config.AppConstants
import com.alad.app.core.diagnostics.DiagnosticRingBuffer
import com.alad.app.core.diagnostics.GlobalDiagnosticBuffer
import com.alad.app.core.diagnostics.SupportEmailSpec
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.alad.app.core.locale.LocaleHelper
import com.alad.app.core.service.HyperOsFocusAdapter
import com.alad.app.core.service.StartCoordinator
import com.alad.app.data.repository.UserPreferencesRepository
import com.alad.app.presentation.components.AdaptivePair
import com.alad.app.presentation.components.AladTestTags
import com.alad.app.ui.theme.LocalEditorialColors
import com.alad.app.ui.theme.LocalSmoothPastelColors
import com.alad.app.ui.theme.LocalIconStyle
import com.alad.app.ui.theme.aladColorSchemeFor
import com.alad.app.ui.theme.resolveIsDarkTheme
import kotlinx.coroutines.launch

@SuppressLint("QueryPermissionsNeeded")
private fun canResolveSystemSettingsIntent(context: Context, intent: Intent): Boolean {
    return runCatching {
        intent.resolveActivity(context.packageManager) != null
    }.getOrDefault(false)
}

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onBack: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val baseUiState by viewModel.uiState.collectAsState()
    val targetLang by viewModel.targetLang.collectAsState()
    val lastErrorCategory by viewModel.lastErrorCategory.collectAsState()
    val lastQuotaHitEpochMs by viewModel.lastQuotaHitEpochMs.collectAsState()

    val effectiveLocale = LocaleHelper.effectiveLocaleTag(context, baseUiState.appLocale)
    val isVi = effectiveLocale == AppConstants.LOCALE_VI

    fun launchEmailOrOfferCopy(spec: SupportEmailSpec) {
        fun showCopySnackbar() {
            scope.launch {
                val res = snackbarHostState.showSnackbar(
                    message = context.getString(R.string.no_email_app_found),
                    actionLabel = context.getString(R.string.action_copy),
                    duration = SnackbarDuration.Long
                )
                if (res == SnackbarResult.ActionPerformed) {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText(spec.subject, spec.copyFallbackText))
                    snackbarHostState.showSnackbar(
                        message = context.getString(R.string.copied_to_clipboard),
                        duration = SnackbarDuration.Short
                    )
                }
            }
        }

        if (!spec.canLaunchMailClient) {
            showCopySnackbar()
            return
        }

        val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("mailto", spec.supportEmail, null)).apply {
            putExtra(Intent.EXTRA_SUBJECT, spec.subject)
            putExtra(Intent.EXTRA_TEXT, spec.body)
        }
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            showCopySnackbar()
        } catch (_: Exception) {
            showCopySnackbar()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                HyperOsFocusAdapter.invalidateFocusCache()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val promotionIntent = remember(context.packageName) {
        Intent(AppConstants.ACTION_PROMOTION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }
    }
    val canOpenPromotionSettings = remember(promotionIntent) {
        canResolveSystemSettingsIntent(context, promotionIntent)
    }

    fun openPromotionSettingsWithFallback() {
        try {
            context.startActivity(promotionIntent)
        } catch (_: ActivityNotFoundException) {
            val channelFallback = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                putExtra(Settings.EXTRA_CHANNEL_ID, AppConstants.CHANNEL_ID_LIVE_CAPSULE)
            }
            runCatching { context.startActivity(channelFallback) }.onFailure {
                val appNotifFallback = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                    putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                }
                runCatching { context.startActivity(appNotifFallback) }
            }
        } catch (_: Exception) {
            val appNotifFallback = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            }
            runCatching { context.startActivity(appNotifFallback) }
        }
    }

    val uiState = baseUiState.copy(
        appLocale = effectiveLocale,
        canOpenPromotionSettings = canOpenPromotionSettings
    )

    SettingsScreenContent(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onBack = onBack,
        onSelectThemeMode = viewModel::updateThemeMode,
        onSelectAccentPalette = viewModel::updateAccentPalette,
        onSelectIconStyle = viewModel::updateIconStyle,
        onSelectLocale = { localeTag ->
            viewModel.updateAppLocale(localeTag)
            LocaleHelper.applyAppLocale(localeTag)
        },
        onApiKeyChange = viewModel::updateApiKey,
        onOpenGetApiKey = {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(AppConstants.AI_STUDIO_APIKEY_URL)))
            }
        },
        onSelectModel = viewModel::updateSelectedModel,
        onSelectTier = viewModel::updateAccountTier,
        onSelectVoice = viewModel::updateVoicePersona,
        onToggleDualSubtitles = viewModel::updateShowDualSubtitles,
        onToggleLiveCapsule = viewModel::updateLiveCapsuleEnabled,
        onOpenPromotionSettings = ::openPromotionSettingsWithFallback,
        onSelectBgDuckingMode = viewModel::updateBgDuckingMode,
        onToggleVoiceClarityEq = viewModel::updateVoiceClarityEqEnabled,
        onToggleInputBgmFilter = viewModel::updateInputBgmFilterEnabled,
        onSelectMode = viewModel::updateDubbingMode,
        onFeedbackClick = {
            val spec = DiagnosticRingBuffer.buildFeedbackEmailSpec(
                supportEmail = AppConstants.SUPPORT_EMAIL,
                appVersion = AppConstants.APP_VERSION,
                isVietnamese = isVi
            )
            launchEmailOrOfferCopy(spec)
        },
        onReportBugClick = {
            val spec = DiagnosticRingBuffer.buildBugReportEmailSpec(
                supportEmail = AppConstants.SUPPORT_EMAIL,
                appVersion = AppConstants.APP_VERSION,
                platform = "android-sdk-${Build.VERSION.SDK_INT}",
                selectedModel = uiState.selectedModel,
                dubbingMode = uiState.dubbingMode,
                targetLang = targetLang,
                accountTier = uiState.accountTier,
                appLocale = effectiveLocale,
                errorCategory = lastErrorCategory,
                lastQuotaHitEpochMs = lastQuotaHitEpochMs,
                events = GlobalDiagnosticBuffer.snapshot(),
                activeApiKey = uiState.apiKey,
                isVietnamese = isVi
            )
            launchEmailOrOfferCopy(spec)
        }
    )
}

@Composable
fun SettingsScreenContent(
    uiState: SettingsUiState,
    snackbarHostState: SnackbarHostState,
    onBack: () -> Unit,
    onSelectThemeMode: (String) -> Unit,
    onSelectLocale: (String) -> Unit,
    onApiKeyChange: (String) -> Unit,
    onOpenGetApiKey: () -> Unit,
    onSelectModel: (String) -> Unit,
    onSelectTier: (String) -> Unit,
    onSelectVoice: (String) -> Unit,
    onToggleDualSubtitles: (Boolean) -> Unit,
    onSelectMode: (String) -> Unit,
    onFeedbackClick: () -> Unit,
    onReportBugClick: () -> Unit,
    onSelectAccentPalette: (String) -> Unit = {},
    onSelectIconStyle: (String) -> Unit = {},
    onToggleLiveCapsule: (Boolean) -> Unit = {},
    onOpenPromotionSettings: () -> Unit = {},
    onSelectBgDuckingMode: (String) -> Unit = {},
    onToggleVoiceClarityEq: (Boolean) -> Unit = {},
    onToggleInputBgmFilter: (Boolean) -> Unit = {}
) {
    val config = LocalConfiguration.current
    val fontScale = config.fontScale
    val screenWidthDp = config.screenWidthDp
    val stackPairs = fontScale >= 1.5f
    val stackSupport = fontScale >= 1.3f || screenWidthDp < 340
    val useFlowCards = fontScale >= 1.3f
    var apiKeyVisible by remember { mutableStateOf(false) }
    var apiKeyDraft by remember { mutableStateOf(uiState.apiKey) }
    var apiKeyFocused by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.apiKey) {
        if (!apiKeyFocused && uiState.apiKey != apiKeyDraft) {
            apiKeyDraft = uiState.apiKey
        }
    }
    val resolvedThemeMode = AppConstants.resolveThemeMode(uiState.themeMode)
    val isDark = resolveIsDarkTheme(resolvedThemeMode, isSystemInDarkTheme())
    val resolvedAccent = AppConstants.resolveAccentPalette(uiState.accentPalette, uiState.isDynamicColorSupported)
    val resolvedIconStyle = AppConstants.resolveIconStyle(uiState.iconStyle)

    val editorial = LocalEditorialColors.current
    val smooth = LocalSmoothPastelColors.current
    Scaffold(
        containerColor = smooth.canvas,
        topBar = {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .heightIn(min = 60.dp)
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.settings),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                HorizontalDivider(thickness = 1.dp, color = editorial.outlineHairline)
            }
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { paddingValues ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // 1. Appearance (Theme Cards + Accent Palettes + Icon Style + App Language)
            SectionHeader(stringResource(R.string.section_appearance))
            SettingsCard {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.theme_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(
                            when (resolvedThemeMode) {
                                AppConstants.THEME_LIGHT -> R.string.theme_desc_light
                                AppConstants.THEME_SYSTEM -> R.string.theme_desc_system
                                else -> R.string.theme_desc_dark
                            }
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                ThemeModeCardsPicker(
                    selectedThemeMode = resolvedThemeMode,
                    accentPalette = resolvedAccent,
                    useFlowLayout = useFlowCards,
                    onSelectThemeMode = onSelectThemeMode
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.accent_palette_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.accent_palette_desc),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AccentPalettePicker(
                    selectedPalette = resolvedAccent,
                    isDark = isDark,
                    isDynamicSupported = uiState.isDynamicColorSupported,
                    onSelectAccentPalette = onSelectAccentPalette
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.icon_style_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.icon_style_desc),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                IconStylePicker(
                    selectedIconStyle = resolvedIconStyle,
                    useFlowLayout = useFlowCards,
                    onSelectIconStyle = onSelectIconStyle
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.app_language_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.app_language_desc),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AdaptivePair(
                    stack = stackPairs,
                    first = { mod ->
                        val isSelected = uiState.appLocale == AppConstants.LOCALE_EN
                        SelectableOptionBox(
                            isSelected = isSelected,
                            onClick = { onSelectLocale(AppConstants.LOCALE_EN) },
                            modifier = mod.testTag(AladTestTags.SETTINGS_LOCALE_EN)
                        ) {
                            LocaleOptionRow(stringResource(R.string.locale_option_en), isSelected)
                        }
                    },
                    second = { mod ->
                        val isSelected = uiState.appLocale == AppConstants.LOCALE_VI
                        SelectableOptionBox(
                            isSelected = isSelected,
                            onClick = { onSelectLocale(AppConstants.LOCALE_VI) },
                            modifier = mod.testTag(AladTestTags.SETTINGS_LOCALE_VI)
                        ) {
                            LocaleOptionRow(stringResource(R.string.locale_option_vi), isSelected)
                        }
                    }
                )
            }

            // 2. Connection (API Key + Gemini Live Model + Account Tier)
            SectionHeader(stringResource(R.string.section_connection))

            // 2a. API Key Card
            SettingsCard {
                CardHeaderRow(
                    icon = Icons.Default.Key,
                    badgeBg = MaterialTheme.colorScheme.primaryContainer,
                    badgeTint = MaterialTheme.colorScheme.onPrimaryContainer,
                    title = stringResource(R.string.gemini_api_key),
                    subtitle = stringResource(R.string.api_key_subtitle)
                )

                val apiKeyAria = stringResource(R.string.gemini_api_key)
                OutlinedTextField(
                    value = apiKeyDraft,
                    onValueChange = { updated ->
                        apiKeyDraft = updated
                        onApiKeyChange(updated)
                    },
                    singleLine = true,
                    placeholder = { Text(stringResource(R.string.api_key_placeholder)) },
                    visualTransformation = if (apiKeyVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    shape = RoundedCornerShape(12.dp),
                    trailingIcon = {
                        IconButton(
                            onClick = { apiKeyVisible = !apiKeyVisible },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                imageVector = if (apiKeyVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = stringResource(if (apiKeyVisible) R.string.hide else R.string.show)
                            )
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { focusState ->
                            apiKeyFocused = focusState.isFocused
                            if (!focusState.isFocused && uiState.apiKey != apiKeyDraft) {
                                apiKeyDraft = uiState.apiKey
                            }
                        }
                        .semantics { contentDescription = apiKeyAria }
                )

                Text(
                    text = stringResource(R.string.api_key_guide),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                FilledTonalButton(
                    onClick = onOpenGetApiKey,
                    shape = CircleShape,
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                ) {
                    Text(
                        text = stringResource(R.string.get_api_key),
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
            }

            // 2b. S2S Gemini Live Model Card
            SettingsCard {
                CardHeaderRow(
                    icon = Icons.Default.Memory,
                    badgeBg = MaterialTheme.colorScheme.secondaryContainer,
                    badgeTint = MaterialTheme.colorScheme.onSecondaryContainer,
                    title = stringResource(R.string.model_title),
                    subtitle = stringResource(R.string.model_subtitle)
                )

                if (uiState.pendingModelSwitch) {
                    Row(
                        modifier = Modifier
                            .testTag(AladTestTags.SETTINGS_MODEL_PENDING_BADGE)
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.tertiaryContainer)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = stringResource(R.string.model_pending_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }

                val modelRows = listOf(
                    Triple(
                        AppConstants.MODEL_GEMINI_4_LIVE_TRANSLATE,
                        stringResource(R.string.model_default_tag),
                        stringResource(R.string.model_default_desc)
                    ),
                    Triple(
                        AppConstants.MODEL_GEMINI_3_5_LIVE_TRANSLATE_PREVIEW,
                        stringResource(R.string.model_legacy_tag),
                        stringResource(R.string.model_legacy_desc)
                    )
                )

                modelRows.forEach { (modelId, tag, desc) ->
                    val isSelected = uiState.selectedModel == modelId
                    val modelTag = if (modelId == AppConstants.MODEL_GEMINI_4_LIVE_TRANSLATE) {
                        AladTestTags.SETTINGS_MODEL_4
                    } else {
                        AladTestTags.SETTINGS_MODEL_3_5
                    }
                    ModelOptionCardRow(
                        modelId = modelId,
                        tag = tag,
                        desc = desc,
                        isSelected = isSelected,
                        testTag = modelTag,
                        onClick = { onSelectModel(modelId) }
                    )
                }
            }

            // 2c. Account Tier Card
            SettingsCard {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = stringResource(R.string.account_tier_title),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.account_tier_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                AdaptivePair(
                    stack = stackPairs,
                    first = { mod ->
                        val isSelected = uiState.accountTier == AppConstants.TIER_FREE
                        SelectableOptionBox(
                            isSelected = isSelected,
                            onClick = { onSelectTier(AppConstants.TIER_FREE) },
                            modifier = mod.testTag(AladTestTags.SETTINGS_TIER_FREE)
                        ) {
                            TierOptionBody(
                                title = stringResource(R.string.tier_free_label),
                                desc = stringResource(R.string.tier_free_desc),
                                isSelected = isSelected
                            )
                        }
                    },
                    second = { mod ->
                        val isSelected = uiState.accountTier == AppConstants.TIER_PAID
                        SelectableOptionBox(
                            isSelected = isSelected,
                            onClick = { onSelectTier(AppConstants.TIER_PAID) },
                            modifier = mod.testTag(AladTestTags.SETTINGS_TIER_PAID)
                        ) {
                            TierOptionBody(
                                title = stringResource(R.string.tier_paid_label),
                                desc = stringResource(R.string.tier_paid_desc),
                                isSelected = isSelected
                            )
                        }
                    }
                )
            }

            // 3. Voice Persona (2-column compact chip grid; stacks on large fontScale)
            SectionHeader(stringResource(R.string.section_voice))
            SettingsCard {
                CardHeaderRow(
                    icon = Icons.Default.RecordVoiceOver,
                    badgeBg = MaterialTheme.colorScheme.tertiaryContainer,
                    badgeTint = MaterialTheme.colorScheme.onTertiaryContainer,
                    title = stringResource(R.string.voice_persona),
                    subtitle = stringResource(R.string.voice_persona_desc)
                )

                val voices = listOf(
                    VoiceItem("Puck", stringResource(R.string.voice_name_puck), stringResource(R.string.voice_desc_puck), stringResource(R.string.voice_badge_puck)),
                    VoiceItem("Charon", stringResource(R.string.voice_name_charon), stringResource(R.string.voice_desc_charon), stringResource(R.string.voice_badge_charon)),
                    VoiceItem("Aoede", stringResource(R.string.voice_name_aoede), stringResource(R.string.voice_desc_aoede), stringResource(R.string.voice_badge_aoede)),
                    VoiceItem("Fenrir", stringResource(R.string.voice_name_fenrir), stringResource(R.string.voice_desc_fenrir), stringResource(R.string.voice_badge_fenrir)),
                    VoiceItem("Kore", stringResource(R.string.voice_name_kore), stringResource(R.string.voice_desc_kore), stringResource(R.string.voice_badge_kore))
                )

                if (stackPairs) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        voices.forEach { v ->
                            VoiceOptionChip(
                                voice = v,
                                isSelected = uiState.voicePersona == v.id,
                                onClick = { onSelectVoice(v.id) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        voices.chunked(2).forEach { pair ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(IntrinsicSize.Min),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pair.forEach { v ->
                                    VoiceOptionChip(
                                        voice = v,
                                        isSelected = uiState.voicePersona == v.id,
                                        onClick = { onSelectVoice(v.id) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .fillMaxHeight()
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 4. Display (Dual Live Subtitles)
            SectionHeader(stringResource(R.string.section_display))
            SettingsCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .toggleable(
                            value = uiState.showDualSubtitles,
                            role = Role.Switch,
                            onValueChange = onToggleDualSubtitles
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.dual_subtitles),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.dual_subtitles_desc),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = uiState.showDualSubtitles,
                        onCheckedChange = null
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .toggleable(
                            value = uiState.liveCapsuleEnabled,
                            role = Role.Switch,
                            onValueChange = onToggleLiveCapsule
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.live_capsule_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.live_capsule_desc),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = uiState.liveCapsuleEnabled,
                        onCheckedChange = null
                    )
                }

                if (uiState.canOpenPromotionSettings) {
                    FilledTonalButton(
                        onClick = onOpenPromotionSettings,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.live_capsule_permission_action),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }

            // 4c. Background Audio & Clarity Section (3B — placed AFTER dual-subtitles-switch)
            SectionHeader(stringResource(R.string.section_bg_audio))
            SettingsCard(modifier = Modifier.testTag(AladTestTags.BG_AUDIO_CARD)) {
                CardHeaderRow(
                    icon = Icons.Default.Equalizer,
                    badgeBg = MaterialTheme.colorScheme.tertiaryContainer,
                    badgeTint = MaterialTheme.colorScheme.onTertiaryContainer,
                    title = stringResource(R.string.bg_audio_title),
                    subtitle = stringResource(R.string.bg_audio_subtitle)
                )

                val isStaticDuck = AppConstants.resolveBgDuckingMode(uiState.bgDuckingMode) == AppConstants.BG_DUCK_STATIC_MIXER
                AdaptivePair(
                    stack = stackPairs,
                    first = { mod ->
                        val isSelected = !isStaticDuck
                        SelectableOptionBox(
                            isSelected = isSelected,
                            onClick = { onSelectBgDuckingMode(AppConstants.BG_DUCK_DYNAMIC_FOCUS) },
                            modifier = mod.testTag(AladTestTags.BG_DUCKING_OPTION_DYNAMIC)
                        ) {
                            TierOptionBody(
                                title = stringResource(R.string.bg_duck_dynamic_label),
                                desc = stringResource(R.string.bg_duck_dynamic_desc),
                                isSelected = isSelected
                            )
                        }
                    },
                    second = { mod ->
                        val isSelected = isStaticDuck
                        SelectableOptionBox(
                            isSelected = isSelected,
                            onClick = { onSelectBgDuckingMode(AppConstants.BG_DUCK_STATIC_MIXER) },
                            modifier = mod.testTag(AladTestTags.BG_DUCKING_OPTION_STATIC)
                        ) {
                            TierOptionBody(
                                title = stringResource(R.string.bg_duck_static_label),
                                desc = stringResource(R.string.bg_duck_static_desc),
                                isSelected = isSelected
                            )
                        }
                    }
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                val eqTitle = stringResource(R.string.voice_clarity_eq_title)
                Row(
                    modifier = Modifier
                        .testTag(AladTestTags.VOICE_CLARITY_EQ_SWITCH)
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .toggleable(
                            value = uiState.voiceClarityEqEnabled,
                            role = Role.Switch,
                            onValueChange = onToggleVoiceClarityEq
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = eqTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.voice_clarity_eq_desc),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = uiState.voiceClarityEqEnabled,
                        onCheckedChange = null
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                val gtcrnTitle = stringResource(R.string.input_bgm_filter_title)
                Row(
                    modifier = Modifier
                        .testTag(AladTestTags.INPUT_BGM_FILTER_SWITCH)
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .toggleable(
                            value = uiState.inputBgmFilterEnabled,
                            role = Role.Switch,
                            onValueChange = onToggleInputBgmFilter
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(vertical = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = gtcrnTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.input_bgm_filter_desc),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Switch(
                        checked = uiState.inputBgmFilterEnabled,
                        onCheckedChange = null
                    )
                }
            }

            // 5. Output Mode (3-column horizontal tiles; stacks at extreme fontScale)
            SectionHeader(stringResource(R.string.section_output))
            SettingsCard {
                CardHeaderRow(
                    icon = Icons.Default.Tune,
                    badgeBg = MaterialTheme.colorScheme.secondaryContainer,
                    badgeTint = MaterialTheme.colorScheme.onSecondaryContainer,
                    title = stringResource(R.string.dubbing_mode),
                    subtitle = stringResource(R.string.dubbing_mode_subtitle)
                )

                val modes = listOf(
                    Triple(UserPreferencesRepository.MODE_HYBRID, stringResource(R.string.mode_hybrid), Icons.Default.GraphicEq),
                    Triple(UserPreferencesRepository.MODE_AUDIO_ONLY, stringResource(R.string.mode_audio_only), Icons.AutoMirrored.Filled.VolumeUp),
                    Triple(UserPreferencesRepository.MODE_SUBTITLE_ONLY, stringResource(R.string.mode_subtitle_only), Icons.Default.Subtitles)
                )

                if (stackPairs) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        modes.forEach { (modeId, label, icon) ->
                            ModeTile(
                                label = label,
                                icon = icon,
                                isSelected = uiState.dubbingMode == modeId,
                                onClick = { onSelectMode(modeId) },
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        modes.forEach { (modeId, label, icon) ->
                            ModeTile(
                                label = label,
                                icon = icon,
                                isSelected = uiState.dubbingMode == modeId,
                                onClick = { onSelectMode(modeId) },
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                            )
                        }
                    }
                }
            }

            // 6. Support (Feedback + Report Bug)
            SectionHeader(stringResource(R.string.section_support))
            SettingsCard {
                CardHeaderRow(
                    icon = Icons.Default.Mail,
                    badgeBg = MaterialTheme.colorScheme.primaryContainer,
                    badgeTint = MaterialTheme.colorScheme.onPrimaryContainer,
                    title = stringResource(R.string.support_title),
                    subtitle = stringResource(R.string.support_subtitle)
                )

                AdaptivePair(
                    stack = stackSupport,
                    first = { mod ->
                        FilledTonalButton(
                            onClick = onFeedbackClick,
                            shape = CircleShape,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = mod
                                .testTag(AladTestTags.SETTINGS_FEEDBACK_BTN)
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Feedback,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.feedback_btn),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    },
                    second = { mod ->
                        FilledTonalButton(
                            onClick = onReportBugClick,
                            shape = CircleShape,
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                            modifier = mod
                                .testTag(AladTestTags.SETTINGS_REPORT_BTN)
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.BugReport,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.report_bug_btn),
                                style = MaterialTheme.typography.labelMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                )
            }

            // Live-Apply Footer (zero Save button!)
            Text(
                text = stringResource(R.string.changes_apply_immediately),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp)
            )
        }
    }
}

private data class VoiceItem(
    val id: String,
    val name: String,
    val desc: String,
    val badge: String
)

@Composable
private fun VoiceOptionChip(
    voice: VoiceItem,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    SelectableOptionBox(
        isSelected = isSelected,
        onClick = onClick,
        modifier = modifier
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = voice.name,
                style = MaterialTheme.typography.titleSmall,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )
            Text(
                text = voice.desc,
                style = MaterialTheme.typography.labelSmall,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 2
            )
            if (isSelected) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer
                ) {
                    Text(
                        text = voice.badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ModeTile(
    label: String,
    icon: ImageVector,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        border = if (isSelected) {
            BorderStroke(width = 1.dp, color = MaterialTheme.colorScheme.primary)
        } else {
            null
        },
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .semantics { selected = isSelected }
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 76.dp)
                .padding(8.dp)
        ) {
            if (isSelected) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(16.dp)
                )
            }
            Column(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(top = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    textAlign = TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, top = 6.dp)
    )
}

@Composable
private fun ModelOptionCardRow(
    modelId: String,
    tag: String,
    desc: String,
    isSelected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    SelectableOptionBox(
        isSelected = isSelected,
        onClick = onClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.surface
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    }
                ) {
                    Text(
                        text = tag,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onSurface
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Text(
                text = modelId.replace("-", "-\u200B"),
                style = MaterialTheme.typography.titleSmall,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                }
            )

            Text(
                text = desc,
                style = MaterialTheme.typography.labelSmall,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}

@Composable
private fun SettingsCard(
    modifier: Modifier = Modifier,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit
) {
    val editorial = LocalEditorialColors.current
    val smooth = LocalSmoothPastelColors.current
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = smooth.card,
        border = BorderStroke(1.dp, smooth.hairline),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = content
        )
    }
}

@Composable
private fun CardHeaderRow(
    icon: ImageVector,
    badgeBg: Color,
    badgeTint: Color,
    title: String,
    subtitle: String
) {
    val editorial = LocalEditorialColors.current
    val iconStyle = AppConstants.resolveIconStyle(LocalIconStyle.current)
    val effectiveBg = when (iconStyle) {
        AppConstants.ICON_STYLE_OUTLINED, AppConstants.ICON_STYLE_MINIMAL -> Color.Transparent
        else -> badgeBg
    }
    val effectiveBorder = when (iconStyle) {
        AppConstants.ICON_STYLE_OUTLINED -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline)
        AppConstants.ICON_STYLE_MINIMAL -> null
        else -> BorderStroke(1.dp, editorial.outlineHairline)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = effectiveBg,
            border = effectiveBorder,
            modifier = Modifier.size(40.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = badgeTint,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThemeModeCardsPicker(
    selectedThemeMode: String,
    accentPalette: String,
    useFlowLayout: Boolean,
    onSelectThemeMode: (String) -> Unit
) {
    data class ThemeCardOption(
        val mode: String,
        val labelRes: Int,
        val contentDescRes: Int,
        val tag: String
    )
    val options = listOf(
        ThemeCardOption(AppConstants.THEME_DARK, R.string.theme_mode_dark, R.string.cd_switch_dark, AladTestTags.SETTINGS_THEME_DARK),
        ThemeCardOption(AppConstants.THEME_LIGHT, R.string.theme_mode_light, R.string.cd_switch_light, AladTestTags.SETTINGS_THEME_LIGHT),
        ThemeCardOption(AppConstants.THEME_SYSTEM, R.string.theme_mode_system, R.string.theme_desc_system, AladTestTags.SETTINGS_THEME_SYSTEM)
    )

    if (useFlowLayout) {
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(AladTestTags.SETTINGS_THEME_TOGGLE),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            maxItemsInEachRow = 2
        ) {
            options.forEach { option ->
                ThemePreviewCard(
                    mode = option.mode,
                    label = stringResource(option.labelRes),
                    cardContentDesc = stringResource(option.contentDescRes),
                    accentPalette = accentPalette,
                    isSelected = selectedThemeMode == option.mode,
                    onClick = { onSelectThemeMode(option.mode) },
                    modifier = Modifier
                        .weight(1f)
                        .widthIn(min = 120.dp)
                        .testTag(option.tag)
                )
            }
        }
    } else {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(AladTestTags.SETTINGS_THEME_TOGGLE),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { option ->
                ThemePreviewCard(
                    mode = option.mode,
                    label = stringResource(option.labelRes),
                    cardContentDesc = stringResource(option.contentDescRes),
                    accentPalette = accentPalette,
                    isSelected = selectedThemeMode == option.mode,
                    onClick = { onSelectThemeMode(option.mode) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag(option.tag)
                )
            }
        }
    }
}

@Composable
private fun ThemePreviewCard(
    mode: String,
    label: String,
    cardContentDesc: String,
    accentPalette: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val editorial = LocalEditorialColors.current
    val darkScheme = remember(accentPalette) { aladColorSchemeFor(isDark = true, accentPalette = accentPalette) }
    val lightScheme = remember(accentPalette) { aladColorSchemeFor(isDark = false, accentPalette = accentPalette) }
    val cardBorder = if (isSelected) {
        BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, editorial.outlineHairline)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.surfaceContainerHighest
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        border = cardBorder,
        modifier = modifier
            .heightIn(min = 96.dp)
            .clip(RoundedCornerShape(14.dp))
            .semantics { contentDescription = cardContentDesc }
            .selectable(
                selected = isSelected,
                role = Role.RadioButton,
                onClick = onClick
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Miniature ALAD layout preview
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(
                        when (mode) {
                            AppConstants.THEME_LIGHT -> lightScheme.background
                            else -> darkScheme.background
                        }
                    )
            ) {
                if (mode == AppConstants.THEME_SYSTEM) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        ThemeMiniPreviewHalf(scheme = darkScheme, modifier = Modifier.weight(1f).fillMaxHeight())
                        ThemeMiniPreviewHalf(scheme = lightScheme, modifier = Modifier.weight(1f).fillMaxHeight())
                    }
                } else {
                    val scheme = if (mode == AppConstants.THEME_LIGHT) lightScheme else darkScheme
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(6.dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(22.dp)
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(scheme.onSurface.copy(alpha = 0.7f))
                            )
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(editorial.liveEmerald)
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(14.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(scheme.surfaceContainerHigh)
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(9.dp)
                                .clip(RoundedCornerShape(4.dp))
                                .background(scheme.primary)
                        )
                    }
                }

                if (isSelected) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(4.dp)
                            .size(16.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(11.dp)
                            )
                        }
                    }
                }
            }

            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp)
            )
        }
    }
}

@Composable
private fun ThemeMiniPreviewHalf(
    scheme: androidx.compose.material3.ColorScheme,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .background(scheme.background)
            .padding(5.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth(0.7f)
                .height(5.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(scheme.onSurface.copy(alpha = 0.7f))
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(scheme.surfaceContainerHigh)
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(scheme.primary)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccentPalettePicker(
    selectedPalette: String,
    isDark: Boolean,
    isDynamicSupported: Boolean,
    onSelectAccentPalette: (String) -> Unit
) {
    val editorial = LocalEditorialColors.current
    val palettes = buildList {
        add(AppConstants.ACCENT_QUIET_INK to R.string.accent_quiet_ink)
        add(AppConstants.ACCENT_TEAL to R.string.accent_teal)
        add(AppConstants.ACCENT_COBALT to R.string.accent_cobalt)
        add(AppConstants.ACCENT_AMBER to R.string.accent_amber)
        add(AppConstants.ACCENT_PLUM to R.string.accent_plum)
        if (isDynamicSupported) {
            add(AppConstants.ACCENT_DYNAMIC to R.string.accent_dynamic)
        }
    }

    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        palettes.forEach { (paletteKey, labelRes) ->
            val isSelected = selectedPalette == paletteKey
            val swatchColor = if (paletteKey == AppConstants.ACCENT_DYNAMIC) {
                MaterialTheme.colorScheme.primary
            } else {
                aladColorSchemeFor(isDark = isDark, accentPalette = paletteKey).primary
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (isSelected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                },
                border = if (isSelected) {
                    BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
                } else {
                    BorderStroke(1.dp, editorial.outlineHairline)
                },
                modifier = Modifier
                    .testTag("${AladTestTags.SETTINGS_ACCENT_PREFIX}$paletteKey")
                    .heightIn(min = 48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = { onSelectAccentPalette(paletteKey) }
                    )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (paletteKey == AppConstants.ACCENT_DYNAMIC) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = swatchColor,
                            modifier = Modifier.size(16.dp)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .background(swatchColor),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = null,
                                    tint = aladColorSchemeFor(isDark = isDark, accentPalette = paletteKey).onPrimary,
                                    modifier = Modifier.size(11.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = stringResource(labelRes),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun IconStylePicker(
    selectedIconStyle: String,
    useFlowLayout: Boolean,
    onSelectIconStyle: (String) -> Unit
) {
    val options = listOf(
        AppConstants.ICON_STYLE_TONAL to R.string.icon_style_tonal,
        AppConstants.ICON_STYLE_OUTLINED to R.string.icon_style_outlined,
        AppConstants.ICON_STYLE_MINIMAL to R.string.icon_style_minimal
    )

    if (useFlowLayout) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            maxItemsInEachRow = 2
        ) {
            options.forEach { (styleKey, labelRes) ->
                IconStyleOptionCard(
                    styleKey = styleKey,
                    label = stringResource(labelRes),
                    isSelected = selectedIconStyle == styleKey,
                    onClick = { onSelectIconStyle(styleKey) },
                    modifier = Modifier
                        .weight(1f)
                        .widthIn(min = 120.dp)
                        .testTag("${AladTestTags.SETTINGS_ICON_STYLE_PREFIX}$styleKey")
                )
            }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            options.forEach { (styleKey, labelRes) ->
                IconStyleOptionCard(
                    styleKey = styleKey,
                    label = stringResource(labelRes),
                    isSelected = selectedIconStyle == styleKey,
                    onClick = { onSelectIconStyle(styleKey) },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("${AladTestTags.SETTINGS_ICON_STYLE_PREFIX}$styleKey")
                )
            }
        }
    }
}

@Composable
private fun IconStyleOptionCard(
    styleKey: String,
    label: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val editorial = LocalEditorialColors.current
    val previewBg = when (styleKey) {
        AppConstants.ICON_STYLE_OUTLINED, AppConstants.ICON_STYLE_MINIMAL -> Color.Transparent
        else -> MaterialTheme.colorScheme.surfaceContainerHighest
    }
    val previewBorder = when (styleKey) {
        AppConstants.ICON_STYLE_OUTLINED -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.outline)
        AppConstants.ICON_STYLE_MINIMAL -> null
        else -> BorderStroke(1.dp, editorial.outlineHairline)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        border = if (isSelected) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            BorderStroke(1.dp, editorial.outlineHairline)
        },
        modifier = modifier
            .heightIn(min = 74.dp)
            .clip(RoundedCornerShape(14.dp))
            .selectable(
                selected = isSelected,
                role = Role.RadioButton,
                onClick = onClick
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = previewBg,
                border = previewBorder,
                modifier = Modifier.size(30.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Tune,
                        contentDescription = null,
                        tint = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (isSelected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SelectableOptionBox(
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val editorial = LocalEditorialColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.surfaceContainerHighest
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        border = BorderStroke(
            width = 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.onBackground else editorial.outlineHairline
        ),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .semantics { selected = isSelected }
            .clickable(role = Role.Button, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            content()
        }
    }
}

@Composable
private fun LocaleOptionRow(label: String, isSelected: Boolean) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = if (isSelected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (isSelected) {
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun TierOptionBody(title: String, desc: String, isSelected: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = if (isSelected) {
                MaterialTheme.colorScheme.onPrimaryContainer
            } else {
                MaterialTheme.colorScheme.onSurface
            }
        )
        Text(
            text = desc,
            style = MaterialTheme.typography.labelSmall,
            color = if (isSelected) {
                MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
    }
}
