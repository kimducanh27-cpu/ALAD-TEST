package com.alad.app.presentation.main

import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.alad.app.R
import com.alad.app.core.config.AppConstants
import com.alad.app.core.model.ConnectionState
import com.alad.app.core.model.ErrorCategory
import com.alad.app.core.service.OverlayWidgetService
import com.alad.app.core.service.StartCoordinator
import com.alad.app.data.repository.UserPreferencesRepository
import com.alad.app.presentation.components.AdaptivePair
import com.alad.app.presentation.components.AladTestTags
import com.alad.app.ui.theme.AladMotion
import com.alad.app.ui.theme.LocalEditorialColors
import com.alad.app.ui.theme.LocalSmoothPastelColors
import com.alad.app.ui.theme.LocalIconStyle
import com.alad.app.ui.theme.MotionPolicy
import com.alad.app.ui.theme.rememberMotionPolicy
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

data class MainUiState(
    val connectionState: ConnectionState,
    val lastErrorCategory: ErrorCategory,
    val amplitude: Float,
    val liveSubtitleText: String,
    val liveSourceSubtitleText: String,
    val showDualSubtitles: Boolean,
    val selectedVoice: String,
    val selectedMode: String,
    val targetLang: String,
    val targetDialect: String,
    val dubbingVol: Float,
    val isDubbingMuted: Boolean,
    val originalVol: Float,
    val isOriginalMuted: Boolean,
    val isWidgetActive: Boolean,
    val canDrawOverlays: Boolean,
    val isAiSpeakingDucking: Boolean = false,
    val captureSilenceWarning: Boolean = false,
    val isCapturing: Boolean = false,
    val voiceClarityEqEnabled: Boolean = true,
    val inputBgmFilterEnabled: Boolean = false
)

private enum class MainActiveSheet { NONE, TODAY, LANGUAGE, DIALECT, MIXER }

@Composable
fun MainScreen(
    viewModel: MainViewModel,
    onNavigateToSettings: () -> Unit,
    onConnectClicked: () -> Unit,
    onDisconnectClicked: () -> Unit,
    missingApiKeyEvents: Flow<Unit> = emptyFlow()
) {
    val connectionState by viewModel.connectionState.collectAsState()
    val lastErrorCategory by viewModel.lastErrorCategory.collectAsState()
    val amplitude by viewModel.audioAmplitude.collectAsState()
    val liveSubtitleText by viewModel.liveSubtitleText.collectAsState()
    val liveSourceSubtitleText by viewModel.liveSourceSubtitleText.collectAsState()
    val showDualSubtitles by viewModel.showDualSubtitles.collectAsState()
    val selectedVoice by viewModel.voicePersona.collectAsState()
    val selectedMode by viewModel.dubbingMode.collectAsState()
    val targetLang by viewModel.targetLang.collectAsState()
    val targetDialect by viewModel.targetDialect.collectAsState()
    val dubbingVol by viewModel.dubbingVolume.collectAsState()
    val isDubbingMuted by viewModel.isDubbingMuted.collectAsState()
    val originalVol by viewModel.originalVolumeRatio.collectAsState()
    val isOriginalMuted by viewModel.isOriginalMuted.collectAsState()
    val isWidgetActive by OverlayWidgetService.isWidgetActive.collectAsState()
    val dailyStats by viewModel.dailyStats.collectAsState()
    val accountTier by viewModel.accountTier.collectAsState()
    val apiKey by viewModel.apiKey.collectAsState()
    val appLocale by viewModel.appLocale.collectAsState()
    val isAiSpeakingDucking by viewModel.isAiSpeakingDucking.collectAsState()
    val captureSilenceWarning by viewModel.captureSilenceWarning.collectAsState()
    val isCapturing by viewModel.isCapturing.collectAsState()
    val voiceClarityEqEnabled by viewModel.voiceClarityEqEnabled.collectAsState()
    val inputBgmFilterEnabled by viewModel.inputBgmFilterEnabled.collectAsState()

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }
    var activeSheetName by rememberSaveable { mutableStateOf(MainActiveSheet.NONE.name) }
    val activeSheet = runCatching { MainActiveSheet.valueOf(activeSheetName) }.getOrDefault(MainActiveSheet.NONE)
    fun setActiveSheet(sheet: MainActiveSheet) {
        activeSheetName = sheet.name
    }
    var canDrawOverlays by remember { mutableStateOf(Settings.canDrawOverlays(context)) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canDrawOverlays = Settings.canDrawOverlays(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(missingApiKeyEvents) {
        missingApiKeyEvents.collect {
            val message = context.getString(R.string.api_key_missing_prompt)
            val actionLabel = context.getString(R.string.open_settings)
            val result = snackbarHostState.showSnackbar(
                message = message,
                actionLabel = actionLabel,
                withDismissAction = true,
                duration = SnackbarDuration.Short
            )
            if (result == SnackbarResult.ActionPerformed) {
                onNavigateToSettings()
            }
        }
    }

    val uiState = MainUiState(
        connectionState = connectionState,
        lastErrorCategory = lastErrorCategory,
        amplitude = amplitude,
        liveSubtitleText = liveSubtitleText,
        liveSourceSubtitleText = liveSourceSubtitleText,
        showDualSubtitles = showDualSubtitles,
        selectedVoice = selectedVoice,
        selectedMode = selectedMode,
        targetLang = targetLang,
        targetDialect = targetDialect,
        dubbingVol = dubbingVol,
        isDubbingMuted = isDubbingMuted,
        originalVol = originalVol,
        isOriginalMuted = isOriginalMuted,
        isWidgetActive = isWidgetActive,
        canDrawOverlays = canDrawOverlays,
        isAiSpeakingDucking = isAiSpeakingDucking,
        captureSilenceWarning = captureSilenceWarning,
        isCapturing = isCapturing,
        voiceClarityEqEnabled = voiceClarityEqEnabled,
        inputBgmFilterEnabled = inputBgmFilterEnabled
    )

    MainScreenContent(
        uiState = uiState,
        snackbarHostState = snackbarHostState,
        onOpenTodaySummary = {
            viewModel.refreshDailyStats()
            setActiveSheet(MainActiveSheet.TODAY)
        },
        onNavigateToSettings = onNavigateToSettings,
        onOpenLanguagePicker = { setActiveSheet(MainActiveSheet.LANGUAGE) },
        onOpenDialectPicker = { setActiveSheet(MainActiveSheet.DIALECT) },
        onOpenMixerSheet = { setActiveSheet(MainActiveSheet.MIXER) },
        onClearError = { viewModel.clearError() },
        onDubbingVolChange = viewModel::setDubbingVolume,
        onToggleDubbingMute = viewModel::toggleDubbingMute,
        onOriginalVolChange = viewModel::setOriginalVolumeRatio,
        onToggleOriginalMute = viewModel::toggleOriginalMute,
        onStartStopClick = {
            if (connectionState.isRunning) onDisconnectClicked() else onConnectClicked()
        },
        onToggleWidget = {
            val allowed = Settings.canDrawOverlays(context)
            canDrawOverlays = allowed
            if (!allowed) {
                StartCoordinator.launchOverlayPermissionSettings(context)
            } else {
                val intent = Intent(context, OverlayWidgetService::class.java)
                if (isWidgetActive) {
                    context.stopService(intent)
                } else {
                    runCatching { context.startService(intent) }
                }
            }
        },
        onRequestOverlayPermission = {
            StartCoordinator.launchOverlayPermissionSettings(context)
        }
    )

    when (activeSheet) {
        MainActiveSheet.TODAY -> {
            TodaySummarySheet(
                stats = dailyStats,
                accountTier = accountTier,
                apiKey = apiKey,
                appLocale = appLocale,
                isConnected = connectionState.isRunning,
                onReadLiveStats = { viewModel.getLiveDailyStats() },
                onDismiss = { setActiveSheet(MainActiveSheet.NONE) }
            )
        }

        MainActiveSheet.LANGUAGE -> {
            PickerBottomSheet(
                title = stringResource(R.string.target_dubbing_language),
                options = supportedLanguages.map { (code, label) -> PickerOption(code, label) },
                selectedValue = targetLang,
                searchable = true,
                searchPlaceholder = stringResource(R.string.select_language),
                onSelect = { code -> viewModel.updateTargetLang(code) },
                onDismiss = { setActiveSheet(MainActiveSheet.NONE) }
            )
        }

        MainActiveSheet.DIALECT -> {
            val baseLang = targetLang.substringBefore('-')
            val dialects = supportedDialects[baseLang].orEmpty()
            val standardLabel = stringResource(R.string.standard_dialect)
            val opts = buildList {
                add(PickerOption("", standardLabel))
                dialects.forEach { d -> add(PickerOption(d.code, d.displayName)) }
            }
            PickerBottomSheet(
                title = stringResource(R.string.target_dialect),
                subtitle = stringResource(R.string.select_dialect),
                options = opts,
                selectedValue = targetDialect,
                searchable = false,
                searchPlaceholder = stringResource(R.string.search_placeholder),
                onSelect = { code -> viewModel.updateTargetDialect(code) },
                onDismiss = { setActiveSheet(MainActiveSheet.NONE) }
            )
        }

        MainActiveSheet.MIXER -> {
            if (connectionState.isRunning) {
                LiveMixerBottomSheet(
                    dubbingVol = dubbingVol,
                    isDubbingMuted = isDubbingMuted,
                    originalVol = originalVol,
                    isOriginalMuted = isOriginalMuted,
                    lockOriginalFloor = isCapturing,
                    voiceClarityEqEnabled = voiceClarityEqEnabled,
                    inputBgmFilterEnabled = inputBgmFilterEnabled,
                    onDubbingVolChange = viewModel::setDubbingVolume,
                    onToggleDubbingMute = viewModel::toggleDubbingMute,
                    onOriginalVolChange = viewModel::setOriginalVolumeRatio,
                    onToggleOriginalMute = viewModel::toggleOriginalMute,
                    onToggleVoiceClarityEq = viewModel::updateVoiceClarityEqEnabled,
                    onToggleInputBgmFilter = viewModel::updateInputBgmFilterEnabled,
                    onDismiss = { setActiveSheet(MainActiveSheet.NONE) }
                )
            } else {
                setActiveSheet(MainActiveSheet.NONE)
            }
        }

        MainActiveSheet.NONE -> Unit
    }
}

@Composable
fun MainScreenContent(
    uiState: MainUiState,
    snackbarHostState: SnackbarHostState,
    onOpenTodaySummary: () -> Unit,
    onNavigateToSettings: () -> Unit,
    onOpenLanguagePicker: () -> Unit,
    onOpenDialectPicker: () -> Unit,
    onOpenMixerSheet: () -> Unit,
    onClearError: () -> Unit,
    onDubbingVolChange: (Float) -> Unit,
    onToggleDubbingMute: () -> Unit,
    onOriginalVolChange: (Float) -> Unit,
    onToggleOriginalMute: () -> Unit,
    onStartStopClick: () -> Unit,
    onToggleWidget: () -> Unit,
    onRequestOverlayPermission: () -> Unit
) {
    val config = LocalConfiguration.current
    val screenWidthDp = config.screenWidthDp
    val screenHeightDp = config.screenHeightDp
    val fontScale = config.fontScale
    val isCompactWidth = screenWidthDp < 360
    val isCompactHeight = screenHeightDp < 620
    val isLargeFont = fontScale >= 1.5f
    val useScrollableLayout = isLargeFont || screenHeightDp < 600
    val isRunning = uiState.connectionState.isRunning
    val editorial = LocalEditorialColors.current
    val motionPolicy = rememberMotionPolicy()

    val displayLang = supportedLanguages.find { it.first == uiState.targetLang }?.second ?: uiState.targetLang
    val compactLang = stripEmojiFlags(displayLang)
    val baseLang = uiState.targetLang.substringBefore('-')
    val availableDialects = supportedDialects[baseLang].orEmpty()
    val dialectObj = availableDialects.find { it.code.equals(uiState.targetDialect, ignoreCase = true) }
    val standardLabel = stringResource(R.string.standard_dialect)
    val compactDialect = dialectObj?.displayName?.let { stripEmojiFlags(it).substringBefore('(').trim() }
        ?.ifEmpty { standardLabel } ?: standardLabel

    val modeShortLabel = when (uiState.selectedMode) {
        UserPreferencesRepository.MODE_AUDIO_ONLY -> stringResource(R.string.mode_short_audio_only)
        UserPreferencesRepository.MODE_SUBTITLE_ONLY -> stringResource(R.string.mode_short_subtitle_only)
        else -> stringResource(R.string.mode_short_hybrid)
    }

    val dubVolText = if (uiState.isDubbingMuted) {
        stringResource(R.string.muted_label)
    } else {
        stringResource(R.string.percent_format, (uiState.dubbingVol * 100).toInt())
    }
    val origVolText = if (uiState.isOriginalMuted && !uiState.isCapturing) {
        stringResource(R.string.muted_label)
    } else {
        val rawPct = (uiState.originalVol * 100).toInt()
        val effectivePct = if (uiState.isCapturing) rawPct.coerceAtLeast(1) else rawPct
        stringResource(R.string.percent_format, effectivePct)
    }

    val smooth = LocalSmoothPastelColors.current
    Scaffold(
        containerColor = smooth.canvas,
        topBar = {
            EditorialMainTopBar(
                isRunning = isRunning,
                isCompactWidth = isCompactWidth,
                motionPolicy = motionPolicy,
                onOpenTodaySummary = onOpenTodaySummary,
                onNavigateToSettings = onNavigateToSettings
            )
        },
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState)
        },
        bottomBar = {
            EditorialStickyBottomDock(
                isRunning = isRunning,
                isDubbingMuted = uiState.isDubbingMuted,
                isWidgetActive = uiState.isWidgetActive,
                canDrawOverlays = uiState.canDrawOverlays,
                motionPolicy = motionPolicy,
                onToggleDubbingMute = onToggleDubbingMute,
                onStartStopClick = onStartStopClick,
                onToggleWidget = onToggleWidget
            )
        }
    ) { paddingValues ->
        val horizontalPad = if (isCompactWidth) 16.dp else 20.dp
        val bodyModifier = if (useScrollableLayout) {
            Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = horizontalPad, vertical = 12.dp)
        } else {
            Modifier
                .fillMaxSize()
                .padding(paddingValues)
                .padding(horizontal = horizontalPad, vertical = 12.dp)
        }

        Column(
            modifier = bodyModifier,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val stageDescription = stringResource(R.string.cd_live_stage)
            val stageModifier = if (useScrollableLayout) {
                Modifier
                    .fillMaxWidth()
                    .semantics { contentDescription = stageDescription }
            } else {
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .semantics { contentDescription = stageDescription }
            }

            Column(
                modifier = stageModifier,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                EditorialStatusCardRow(
                    connectionState = uiState.connectionState,
                    lastErrorCategory = uiState.lastErrorCategory,
                    isAiSpeakingDucking = uiState.isAiSpeakingDucking,
                    metaText = if (isRunning) {
                        "${uiState.selectedVoice} • $modeShortLabel"
                    } else {
                        stringResource(R.string.brand_subtitle)
                    },
                    hideMeta = isCompactWidth || fontScale >= 1.4f,
                    isLargeFont = fontScale >= 1.4f,
                    motionPolicy = motionPolicy,
                    onDismissError = onClearError
                )

                if (uiState.captureSilenceWarning) {
                    CaptureSilenceWarningBanner()
                }

                if (!useScrollableLayout) {
                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        val targetWaveHeight = when {
                            !isRunning -> maxHeight.coerceAtLeast(120.dp)
                            isCompactHeight -> 0.dp
                            else -> 52.dp
                        }
                        val animatedWaveHeight by animateDpAsState(
                            targetValue = targetWaveHeight,
                            animationSpec = AladMotion.waveformHeightSpec(motionPolicy),
                            label = "stage_wave_height"
                        )
                        val subtitleGap = if (isCompactHeight) 0.dp else 12.dp
                        val liveSubtitleHeight = (maxHeight - (if (isCompactHeight) 0.dp else 52.dp) - subtitleGap)
                            .coerceAtLeast(120.dp)

                        Column(modifier = Modifier.fillMaxSize()) {
                            if (animatedWaveHeight > 0.dp) {
                                Surface(
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, editorial.outlineHairline),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(animatedWaveHeight)
                                ) {
                                    EditorialDotWaveform(
                                        isConnected = isRunning,
                                        amplitude = uiState.amplitude,
                                        compact = isRunning,
                                        motionPolicy = motionPolicy,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(horizontal = 12.dp, vertical = 8.dp)
                                    )
                                }
                            }

                            AnimatedVisibility(
                                visible = isRunning,
                                enter = AladMotion.liveStageEnter(motionPolicy),
                                exit = AladMotion.liveStageExit(motionPolicy),
                                label = "live_subtitles_stage_visibility"
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    if (subtitleGap > 0.dp) {
                                        Spacer(modifier = Modifier.height(subtitleGap))
                                    }
                                    LiveSubtitlesStagePane(
                                        liveSubtitleText = uiState.liveSubtitleText,
                                        liveSourceSubtitleText = uiState.liveSourceSubtitleText,
                                        showDualSubtitles = uiState.showDualSubtitles,
                                        targetLang = uiState.targetLang,
                                        isCompactWidth = isCompactWidth,
                                        scrollable = true,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(liveSubtitleHeight)
                                    )
                                }
                            }
                        }
                    }
                } else {
                    val targetWaveHeight = when {
                        !isRunning -> 132.dp
                        isCompactHeight -> 0.dp
                        else -> 52.dp
                    }
                    val animatedWaveHeight by animateDpAsState(
                        targetValue = targetWaveHeight,
                        animationSpec = AladMotion.waveformHeightSpec(motionPolicy),
                        label = "stage_wave_height_scroll"
                    )
                    if (animatedWaveHeight > 0.dp) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, editorial.outlineHairline),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(animatedWaveHeight)
                        ) {
                            EditorialDotWaveform(
                                isConnected = isRunning,
                                amplitude = uiState.amplitude,
                                compact = isRunning,
                                motionPolicy = motionPolicy,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }

                    AnimatedVisibility(
                        visible = isRunning,
                        enter = AladMotion.liveStageEnter(motionPolicy),
                        exit = AladMotion.liveStageExit(motionPolicy),
                        label = "live_subtitles_stage_scroll_visibility"
                    ) {
                        LiveSubtitlesStagePane(
                            liveSubtitleText = uiState.liveSubtitleText,
                            liveSourceSubtitleText = uiState.liveSourceSubtitleText,
                            showDualSubtitles = uiState.showDualSubtitles,
                            targetLang = uiState.targetLang,
                            isCompactWidth = isCompactWidth,
                            scrollable = false,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 160.dp)
                        )
                    }
                }
            }

            // Tier 3 Controls: Language/Dialect + Mixer
            if (!isRunning) {
                AdaptivePair(
                    stack = isLargeFont,
                    first = { mod ->
                        EditorialPickerTileButton(
                            kicker = stringResource(R.string.language_tile_label),
                            codeBadge = uiState.targetLang.uppercase(),
                            value = compactLang,
                            enabled = true,
                            icon = Icons.Default.ArrowDropDown,
                            onClick = onOpenLanguagePicker,
                            modifier = mod
                        )
                    },
                    second = { mod ->
                        EditorialPickerTileButton(
                            kicker = stringResource(R.string.dialect_tile_label),
                            codeBadge = null,
                            value = compactDialect,
                            enabled = availableDialects.isNotEmpty(),
                            icon = Icons.Default.ArrowDropDown,
                            onClick = onOpenDialectPicker,
                            modifier = mod
                        )
                    }
                )

                AudioMixerCard(
                    dubbingVol = uiState.dubbingVol,
                    isDubbingMuted = uiState.isDubbingMuted,
                    originalVol = uiState.originalVol,
                    isOriginalMuted = uiState.isOriginalMuted,
                    lockOriginalFloor = false,
                    onDubbingVolChange = onDubbingVolChange,
                    onToggleDubbingMute = onToggleDubbingMute,
                    onOriginalVolChange = onOriginalVolChange,
                    onToggleOriginalMute = onToggleOriginalMute
                )
            } else {
                AdaptivePair(
                    stack = isLargeFont,
                    first = { mod ->
                        EditorialPickerTileButton(
                            kicker = stringResource(R.string.target_tile_label),
                            codeBadge = null,
                            value = "${uiState.targetLang.uppercase()} • $compactDialect",
                            enabled = true,
                            icon = Icons.Default.ArrowDropDown,
                            onClick = onOpenLanguagePicker,
                            modifier = mod
                        )
                    },
                    second = { mod ->
                        EditorialPickerTileButton(
                            kicker = stringResource(R.string.mixer_tile_label),
                            codeBadge = null,
                            value = "$dubVolText / $origVolText",
                            enabled = true,
                            icon = Icons.Default.Tune,
                            onClick = onOpenMixerSheet,
                            modifier = mod
                        )
                    }
                )
            }

            if (!uiState.canDrawOverlays) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, editorial.outlineHairline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(role = Role.Button, onClick = onRequestOverlayPermission)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.grant_permission_widget),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EditorialMainTopBar(
    isRunning: Boolean,
    isCompactWidth: Boolean,
    motionPolicy: MotionPolicy,
    onOpenTodaySummary: () -> Unit,
    onNavigateToSettings: () -> Unit
) {
    val editorial = LocalEditorialColors.current
    val horizontalPad = if (isCompactWidth) 16.dp else 20.dp
    val pillContainerColor by animateColorAsState(
        targetValue = if (isRunning) editorial.liveEmeraldContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        animationSpec = AladMotion.colorSpec(motionPolicy),
        label = "pill_container_color"
    )
    val pillBorderColor by animateColorAsState(
        targetValue = if (isRunning) editorial.liveEmerald.copy(alpha = 0.4f) else editorial.outlineHairline,
        animationSpec = AladMotion.colorSpec(motionPolicy),
        label = "pill_border_color"
    )
    val pillDotColor by animateColorAsState(
        targetValue = if (isRunning) editorial.liveEmeraldDot else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = AladMotion.colorSpec(motionPolicy),
        label = "pill_dot_color"
    )
    val pillTextColor by animateColorAsState(
        targetValue = if (isRunning) editorial.liveEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = AladMotion.colorSpec(motionPolicy),
        label = "pill_text_color"
    )

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .heightIn(min = 60.dp)
                .padding(horizontal = horizontalPad, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                if (!isCompactWidth) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, editorial.outlineHairline),
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_brand_mark),
                            contentDescription = stringResource(R.string.cd_logo),
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(5.dp)
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.brand_name),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    softWrap = false
                )

                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = pillContainerColor,
                    border = BorderStroke(1.dp, pillBorderColor)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(pillDotColor)
                        )
                        Text(
                            text = stringResource(if (isRunning) R.string.badge_live else R.string.badge_idle),
                            style = MaterialTheme.typography.labelSmall,
                            color = pillTextColor,
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                }
            }

            // Strictly 2 hairline icon buttons: Today Summary + Settings (48x48dp each)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                EditorialIconAction(
                    onClick = onOpenTodaySummary,
                    icon = Icons.Default.BarChart,
                    contentDescription = stringResource(R.string.cd_open_today_summary),
                    motionPolicy = motionPolicy,
                    modifier = Modifier.testTag(AladTestTags.TODAY_STATS_BTN)
                )
                EditorialIconAction(
                    onClick = onNavigateToSettings,
                    icon = Icons.Default.Settings,
                    contentDescription = stringResource(R.string.settings),
                    motionPolicy = motionPolicy,
                    modifier = Modifier.testTag(AladTestTags.SETTINGS_BTN)
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = editorial.outlineHairline)
    }
}

@Composable
private fun EditorialIconAction(
    onClick: () -> Unit,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    contentColor: Color = MaterialTheme.colorScheme.onBackground,
    borderColor: Color = LocalEditorialColors.current.outlineHairline,
    preserveSemanticFill: Boolean = false,
    motionPolicy: MotionPolicy = rememberMotionPolicy()
) {
    val iconStyle = AppConstants.resolveIconStyle(LocalIconStyle.current)
    val styledContainerColor = if (preserveSemanticFill) {
        containerColor
    } else {
        when (iconStyle) {
            AppConstants.ICON_STYLE_OUTLINED, AppConstants.ICON_STYLE_MINIMAL -> Color.Transparent
            else -> containerColor
        }
    }
    val styledBorderColor = if (preserveSemanticFill) {
        borderColor
    } else {
        when (iconStyle) {
            AppConstants.ICON_STYLE_OUTLINED -> MaterialTheme.colorScheme.outline
            AppConstants.ICON_STYLE_MINIMAL -> Color.Transparent
            else -> borderColor
        }
    }
    val styledBorderWidth = if (!preserveSemanticFill && iconStyle == AppConstants.ICON_STYLE_OUTLINED) {
        1.5.dp
    } else {
        1.dp
    }

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (enabled && isPressed && motionPolicy.shouldAnimate) AladMotion.PRESS_SCALE else 1f,
        animationSpec = AladMotion.pressScaleSpec(motionPolicy),
        label = "icon_action_press_scale"
    )
    val animatedContainerColor by animateColorAsState(
        targetValue = styledContainerColor,
        animationSpec = AladMotion.colorSpec(motionPolicy),
        label = "icon_action_container_color"
    )
    val animatedBorderColor by animateColorAsState(
        targetValue = styledBorderColor,
        animationSpec = AladMotion.colorSpec(motionPolicy),
        label = "icon_action_border_color"
    )
    val animatedContentColor by animateColorAsState(
        targetValue = if (enabled) contentColor else contentColor.copy(alpha = 0.4f),
        animationSpec = AladMotion.colorSpec(motionPolicy),
        label = "icon_action_content_color"
    )

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = animatedContainerColor,
        border = if (!preserveSemanticFill && iconStyle == AppConstants.ICON_STYLE_MINIMAL) {
            null
        } else {
            BorderStroke(styledBorderWidth, animatedBorderColor)
        },
        modifier = modifier
            .size(48.dp)
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(RoundedCornerShape(14.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = LocalIndication.current,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick
            )
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = animatedContentColor,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun EditorialStatusCardRow(
    connectionState: ConnectionState,
    lastErrorCategory: ErrorCategory,
    isAiSpeakingDucking: Boolean,
    metaText: String,
    hideMeta: Boolean,
    isLargeFont: Boolean,
    motionPolicy: MotionPolicy,
    onDismissError: () -> Unit
) {
    val editorial = LocalEditorialColors.current
    val isRunning = connectionState.isRunning
    val isError = connectionState == ConnectionState.ERROR && lastErrorCategory != ErrorCategory.NONE

    val containerColor by animateColorAsState(
        targetValue = when {
            isError -> MaterialTheme.colorScheme.errorContainer
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        },
        animationSpec = AladMotion.colorSpec(motionPolicy),
        label = "status_container_color"
    )
    val borderColor by animateColorAsState(
        targetValue = when {
            isError -> editorial.dangerStopCta.copy(alpha = 0.55f)
            isRunning -> editorial.liveEmerald.copy(alpha = 0.45f)
            else -> editorial.outlineHairline
        },
        animationSpec = AladMotion.colorSpec(motionPolicy),
        label = "status_border_color"
    )
    val contentColor = when {
        isError -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSurface
    }
    val dotColor by animateColorAsState(
        targetValue = when {
            isRunning -> editorial.liveEmeraldDot
            isError -> editorial.dangerStopCta
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        animationSpec = AladMotion.colorSpec(motionPolicy),
        label = "status_dot_color"
    )

    val statusText = when (connectionState) {
        ConnectionState.READY -> stringResource(R.string.status_connected)
        ConnectionState.CONNECTING -> stringResource(R.string.status_connecting)
        ConnectionState.RECONNECTING -> stringResource(R.string.status_reconnecting)
        ConnectionState.ERROR -> stringResource(R.string.status_error)
        ConnectionState.IDLE -> stringResource(R.string.status_disconnected)
    }

    val errorPillText = when (lastErrorCategory) {
        ErrorCategory.QUOTA_429 -> stringResource(R.string.error_429_quota)
        ErrorCategory.AUTH -> stringResource(R.string.error_auth)
        ErrorCategory.PROTOCOL_1007 -> stringResource(R.string.error_1007_protocol)
        ErrorCategory.NETWORK -> stringResource(R.string.error_network)
        ErrorCategory.AUDIO -> stringResource(R.string.error_audio)
        ErrorCategory.NONE -> ""
    }

    val systemStatusLabel = stringResource(R.string.system_status)
    val dismissLabel = stringResource(R.string.action_dismiss_error)
    val clickMod = if (isError) {
        Modifier
            .heightIn(min = 48.dp)
            .clickable(
                role = Role.Button,
                onClickLabel = dismissLabel,
                onClick = onDismissError
            )
    } else {
        Modifier
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .testTag(AladTestTags.STATUS_CARD)
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .semantics {
                contentDescription = "$systemStatusLabel: $statusText"
            }
            .then(clickMod)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor,
                maxLines = if (isLargeFont) 2 else 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            if (isAiSpeakingDucking) {
                InlineStatusPill(
                    text = stringResource(R.string.ai_ducking_badge),
                    containerColor = editorial.liveEmeraldContainer,
                    contentColor = editorial.onLiveEmeraldContainer,
                    modifier = Modifier.testTag(AladTestTags.AI_DUCKING_INDICATOR)
                )
            }
            if (isError && errorPillText.isNotEmpty()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = editorial.dangerStopCta,
                    modifier = Modifier
                        .testTag(AladTestTags.STATUS_ERROR_BADGE)
                        .semantics { liveRegion = LiveRegionMode.Polite }
                ) {
                    Text(
                        text = errorPillText,
                        style = MaterialTheme.typography.labelSmall,
                        color = editorial.onDangerStopCta,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            } else if (!hideMeta) {
                Text(
                    text = metaText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun InlineStatusPill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
        modifier = modifier
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun CaptureSilenceWarningBanner() {
    val editorial = LocalEditorialColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        border = BorderStroke(1.dp, editorial.dangerStopCta.copy(alpha = 0.45f)),
        modifier = Modifier
            .testTag(AladTestTags.CAPTURE_SILENCE_WARNING_BANNER)
            .fillMaxWidth()
            .semantics { liveRegion = LiveRegionMode.Polite }
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = stringResource(R.string.capture_silence_warning),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
        }
    }
}

@Composable
private fun LiveSubtitlesStagePane(
    liveSubtitleText: String,
    liveSourceSubtitleText: String,
    showDualSubtitles: Boolean,
    targetLang: String,
    isCompactWidth: Boolean,
    modifier: Modifier = Modifier,
    scrollable: Boolean = true
) {
    val editorial = LocalEditorialColors.current
    val hasSubtitles = liveSubtitleText.isNotEmpty() ||
        (showDualSubtitles && liveSourceSubtitleText.isNotEmpty())

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, editorial.outlineHairline),
        modifier = modifier
    ) {
        val contentModifier = if (scrollable) {
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp)
        } else {
            Modifier
                .fillMaxWidth()
                .padding(16.dp)
        }
        Column(
            modifier = contentModifier,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(editorial.liveEmeraldDot)
                    )
                    Text(
                        text = stringResource(R.string.live_subtitles).uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = editorial.liveEmerald
                    )
                }
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, editorial.outlineHairline)
                ) {
                    Text(
                        text = targetLang.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }

            if (hasSubtitles) {
                if (showDualSubtitles && liveSourceSubtitleText.isNotEmpty()) {
                    Text(
                        text = liveSourceSubtitleText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (liveSubtitleText.isNotEmpty()) {
                    Text(
                        text = liveSubtitleText,
                        style = if (isCompactWidth) {
                            MaterialTheme.typography.bodyMedium
                        } else {
                            MaterialTheme.typography.bodyLarge
                        },
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.subtitles_waiting),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun EditorialPickerTileButton(
    kicker: String,
    codeBadge: String?,
    value: String,
    enabled: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val editorial = LocalEditorialColors.current
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, editorial.outlineHairline),
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = kicker,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (codeBadge != null) {
                        Text(
                            text = codeBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1
                        )
                    }
                }
                Text(
                    text = value,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (enabled) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
fun AudioMixerCard(
    dubbingVol: Float,
    isDubbingMuted: Boolean,
    originalVol: Float,
    isOriginalMuted: Boolean,
    onDubbingVolChange: (Float) -> Unit,
    onToggleDubbingMute: () -> Unit,
    onOriginalVolChange: (Float) -> Unit,
    onToggleOriginalMute: () -> Unit,
    modifier: Modifier = Modifier,
    lockOriginalFloor: Boolean = false
) {
    val haptic = LocalHapticFeedback.current
    val editorial = LocalEditorialColors.current
    val effectiveOriginalMuted = isOriginalMuted && !lockOriginalFloor
    val effectiveOriginalVol = if (lockOriginalFloor) originalVol.coerceAtLeast(0.01f) else originalVol

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, editorial.outlineHairline),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            MixerRow(
                label = stringResource(R.string.mixer_ai_voice),
                sliderAria = stringResource(R.string.dubbed_voice_volume),
                value = dubbingVol,
                isMuted = isDubbingMuted,
                activeColor = MaterialTheme.colorScheme.onBackground,
                muteAria = stringResource(if (isDubbingMuted) R.string.cd_unmute_dubbing else R.string.cd_mute_dubbing),
                muteEnabled = true,
                minSliderValue = 0f,
                onValueChange = onDubbingVolChange,
                onToggleMute = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onToggleDubbingMute()
                }
            )
            MixerRow(
                label = stringResource(R.string.mixer_original),
                sliderAria = stringResource(R.string.original_media_volume),
                value = effectiveOriginalVol,
                isMuted = effectiveOriginalMuted,
                activeColor = MaterialTheme.colorScheme.onSurfaceVariant,
                muteAria = stringResource(if (effectiveOriginalMuted) R.string.cd_unmute_original else R.string.cd_mute_original),
                muteEnabled = !lockOriginalFloor,
                minSliderValue = if (lockOriginalFloor) 0.01f else 0f,
                onValueChange = { next ->
                    onOriginalVolChange(if (lockOriginalFloor) next.coerceAtLeast(0.01f) else next)
                },
                onToggleMute = {
                    if (!lockOriginalFloor) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleOriginalMute()
                    }
                }
            )
            if (lockOriginalFloor) {
                Text(
                    text = stringResource(R.string.capture_floor_hint),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun MixerRow(
    label: String,
    sliderAria: String,
    value: Float,
    isMuted: Boolean,
    activeColor: Color,
    muteAria: String,
    muteEnabled: Boolean = true,
    minSliderValue: Float = 0f,
    onValueChange: (Float) -> Unit,
    onToggleMute: () -> Unit
) {
    val valueText = if (isMuted) {
        stringResource(R.string.muted_label)
    } else {
        val pct = (value * 100).toInt()
        val displayPct = if (minSliderValue > 0f) pct.coerceAtLeast(1) else pct
        stringResource(R.string.percent_format, displayPct)
    }
    val stackLabel = LocalConfiguration.current.fontScale >= 1.4f

    if (stackLabel) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isMuted) MaterialTheme.colorScheme.error else activeColor
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MixerSliderAndMute(
                    sliderAria = sliderAria,
                    stateDesc = valueText,
                    value = value,
                    minSliderValue = minSliderValue,
                    isMuted = isMuted,
                    muteEnabled = muteEnabled,
                    activeColor = activeColor,
                    muteAria = muteAria,
                    onValueChange = onValueChange,
                    onToggleMute = onToggleMute
                )
            }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.width(64.dp)) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isMuted) MaterialTheme.colorScheme.error else activeColor,
                    maxLines = 1
                )
            }

            MixerSliderAndMute(
                sliderAria = sliderAria,
                stateDesc = valueText,
                value = value,
                minSliderValue = minSliderValue,
                isMuted = isMuted,
                muteEnabled = muteEnabled,
                activeColor = activeColor,
                muteAria = muteAria,
                onValueChange = onValueChange,
                onToggleMute = onToggleMute
            )
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.MixerSliderAndMute(
    sliderAria: String,
    stateDesc: String,
    value: Float,
    minSliderValue: Float,
    isMuted: Boolean,
    muteEnabled: Boolean,
    activeColor: Color,
    muteAria: String,
    onValueChange: (Float) -> Unit,
    onToggleMute: () -> Unit
) {
    val editorial = LocalEditorialColors.current
    Slider(
        value = value.coerceIn(minSliderValue, 1f),
        onValueChange = onValueChange,
        valueRange = minSliderValue..1f,
        colors = SliderDefaults.colors(
            thumbColor = activeColor,
            activeTrackColor = activeColor,
            inactiveTrackColor = editorial.outlineHairline
        ),
        modifier = Modifier
            .weight(1f)
            .semantics {
                contentDescription = sliderAria
                stateDescription = stateDesc
            }
    )

    EditorialIconAction(
        onClick = onToggleMute,
        enabled = muteEnabled,
        icon = if (isMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
        contentDescription = muteAria,
        containerColor = if (isMuted) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        contentColor = if (isMuted) {
            MaterialTheme.colorScheme.onErrorContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        borderColor = if (isMuted) editorial.dangerStopCta.copy(alpha = 0.45f) else editorial.outlineHairline,
        modifier = Modifier.semantics {
            selected = isMuted
            stateDescription = stateDesc
        }
    )
}

@Composable
private fun EditorialStickyBottomDock(
    isRunning: Boolean,
    isDubbingMuted: Boolean,
    isWidgetActive: Boolean,
    canDrawOverlays: Boolean,
    motionPolicy: MotionPolicy,
    onToggleDubbingMute: () -> Unit,
    onStartStopClick: () -> Unit,
    onToggleWidget: () -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val editorial = LocalEditorialColors.current
    val isLargeFont = LocalConfiguration.current.fontScale >= 1.5f
    var lastCtaClickMs by remember { mutableLongStateOf(0L) }
    val ctaInteractionSource = remember { MutableInteractionSource() }
    val isCtaPressed by ctaInteractionSource.collectIsPressedAsState()
    val ctaScale by animateFloatAsState(
        targetValue = if (isCtaPressed && motionPolicy.shouldAnimate) AladMotion.PRESS_SCALE else 1f,
        animationSpec = AladMotion.pressScaleSpec(motionPolicy),
        label = "cta_press_scale"
    )
    val smooth = LocalSmoothPastelColors.current
    val ctaContainerColor by animateColorAsState(
        targetValue = if (isRunning) editorial.dangerStopCta else smooth.primaryPill,
        animationSpec = AladMotion.colorSpec(motionPolicy),
        label = "cta_container_color"
    )
    val ctaContentColor by animateColorAsState(
        targetValue = if (isRunning) editorial.onDangerStopCta else smooth.onPrimaryPill,
        animationSpec = AladMotion.colorSpec(motionPolicy),
        label = "cta_content_color"
    )

    Surface(
        color = smooth.card,
        tonalElevation = 0.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            HorizontalDivider(thickness = 1.dp, color = smooth.hairline)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                EditorialIconAction(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleDubbingMute()
                    },
                    icon = if (isDubbingMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                    contentDescription = stringResource(
                        if (isDubbingMuted) R.string.cd_unmute_dubbing else R.string.cd_mute_dubbing
                    ),
                    containerColor = if (isDubbingMuted) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    contentColor = if (isDubbingMuted) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onBackground
                    },
                    borderColor = if (isDubbingMuted) editorial.dangerStopCta.copy(alpha = 0.5f) else editorial.outlineHairline,
                    preserveSemanticFill = isDubbingMuted,
                    motionPolicy = motionPolicy
                )

                Button(
                    onClick = {
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastCtaClickMs < 300L) return@Button
                        lastCtaClickMs = now
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onStartStopClick()
                    },
                    interactionSource = ctaInteractionSource,
                    shape = RoundedCornerShape(999.dp),
                    elevation = ButtonDefaults.buttonElevation(
                        defaultElevation = 0.dp,
                        pressedElevation = 0.dp,
                        focusedElevation = 0.dp,
                        hoveredElevation = 0.dp
                    ),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = ctaContainerColor,
                        contentColor = ctaContentColor
                    ),
                    contentPadding = PaddingValues(
                        horizontal = if (isLargeFont) 12.dp else 18.dp,
                        vertical = if (isLargeFont) 8.dp else 12.dp
                    ),
                    modifier = Modifier
                        .testTag(AladTestTags.START_STOP_BTN)
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .graphicsLayer {
                            scaleX = ctaScale
                            scaleY = ctaScale
                        }
                ) {
                    AnimatedContent(
                        targetState = isRunning,
                        transitionSpec = { AladMotion.ctaContentTransform(motionPolicy) },
                        label = "cta_state_content"
                    ) { running ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (running) Icons.Default.Stop else Icons.Default.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(if (isLargeFont) 4.dp else 8.dp))
                            Text(
                                text = stringResource(if (running) R.string.btn_stop else R.string.btn_start),
                                style = if (isLargeFont) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge,
                                textAlign = TextAlign.Center,
                                maxLines = 2
                            )
                        }
                    }
                }

                val widgetStateDesc = stringResource(if (isWidgetActive) R.string.state_on else R.string.state_off)
                val widgetContentDesc = "${stringResource(R.string.floating_widget)} — ${stringResource(R.string.enable_overlay)}"
                EditorialIconAction(
                    onClick = onToggleWidget,
                    icon = if (isWidgetActive) Icons.Default.PictureInPictureAlt else Icons.Default.Layers,
                    contentDescription = null,
                    containerColor = if (isWidgetActive) {
                        editorial.liveEmeraldContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerLow
                    },
                    contentColor = when {
                        isWidgetActive -> editorial.liveEmerald
                        canDrawOverlays -> MaterialTheme.colorScheme.onBackground
                        else -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                    },
                    borderColor = if (isWidgetActive) {
                        editorial.liveEmerald.copy(alpha = 0.5f)
                    } else {
                        editorial.outlineHairline
                    },
                    preserveSemanticFill = isWidgetActive,
                    motionPolicy = motionPolicy,
                    modifier = Modifier
                        .testTag(AladTestTags.WIDGET_SWITCH)
                        .semantics {
                            selected = isWidgetActive
                            stateDescription = widgetStateDesc
                            contentDescription = widgetContentDesc
                        }
                )
            }
        }
    }
}

private fun stripEmojiFlags(raw: String): String {
    val sb = StringBuilder(raw.length)
    var i = 0
    while (i < raw.length) {
        val cp = raw.codePointAt(i)
        val count = Character.charCount(cp)
        val isRegionalIndicator = cp in 0x1F1E6..0x1F1FF
        val isGlobeOrFlag = cp == 0x1F30D || cp == 0x1F30E || cp == 0x1F3F4 || cp in 0xE0020..0xE007F
        if (!isRegionalIndicator && !isGlobeOrFlag) {
            sb.appendCodePoint(cp)
        }
        i += count
    }
    return sb.toString().trim()
}
