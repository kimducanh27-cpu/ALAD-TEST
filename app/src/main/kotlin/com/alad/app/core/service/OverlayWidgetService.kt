package com.alad.app.core.service

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.alad.app.R
import com.alad.app.TransparentCaptureActivity
import com.alad.app.core.config.AppConstants
import com.alad.app.core.locale.LocaleHelper
import com.alad.app.data.repository.DubbingSessionRepository
import com.alad.app.data.repository.UserPreferencesRepository
import com.alad.app.presentation.components.AladTestTags
import com.alad.app.ui.theme.ALADTheme
import com.alad.app.ui.theme.AladMotion
import com.alad.app.ui.theme.LocalEditorialColors
import com.alad.app.ui.theme.MotionPolicy
import com.alad.app.ui.theme.rememberMotionPolicy
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.roundToInt

private data class OverlayAppearancePrefs(
    val themeMode: String = AppConstants.THEME_DARK,
    val accentPalette: String = AppConstants.ACCENT_QUIET_INK,
    val iconStyle: String = AppConstants.ICON_STYLE_TONAL,
    val appLocale: String = AppConstants.LOCALE_SYSTEM
)

class OverlayWidgetService : LifecycleService() {

    companion object {
        val isWidgetActive = MutableStateFlow(false)
    }

    private lateinit var windowManager: WindowManager
    private lateinit var preferencesRepository: UserPreferencesRepository
    private lateinit var controllerContainer: FrameLayout
    private lateinit var controllerComposeView: ComposeView
    private lateinit var subtitleComposeView: ComposeView
    private lateinit var dismissTargetComposeView: ComposeView

    private val overlayPrefsState = MutableStateFlow(OverlayAppearancePrefs())
    private val systemNightModeMaskState = MutableStateFlow(Configuration.UI_MODE_NIGHT_UNDEFINED)
    private val capsuleVisibleState = MutableStateFlow(false)
    private val subtitleVisibleState = MutableStateFlow(false)

    // Floating Pet runtime state
    private val dockSideState = MutableStateFlow(AppConstants.DEFAULT_OVERLAY_DOCK_SIDE)
    private val dockYFractionState = MutableStateFlow(AppConstants.DEFAULT_OVERLAY_DOCK_Y_FRACTION)
    private val isMenuExpandedState = MutableStateFlow(false)
    private val isDraggingState = MutableStateFlow(false)
    private val isOverDismissTargetState = MutableStateFlow(false)
    private val isIdleDimmedState = MutableStateFlow(false)
    private val isScreenInteractiveState = MutableStateFlow(true)
    private val interactionTickState = MutableStateFlow(0L)

    private var controllerParams: WindowManager.LayoutParams? = null
    private var subtitleParams: WindowManager.LayoutParams? = null
    private var dismissTargetParams: WindowManager.LayoutParams? = null

    private var isControllerViewAttached = false
    private var isSubtitleViewAttached = false
    private var isDismissTargetAttached = false
    private var isInitialDockApplied = false
    private var isClosing = false
    private var isScreenReceiverRegistered = false

    private var subtitleHideJob: Job? = null
    private var controllerCloseJob: Job? = null
    private var snapJob: Job? = null
    private var idleDimJob: Job? = null

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractiveState.value = false
                    idleDimJob?.cancel()
                }
                Intent.ACTION_SCREEN_ON -> {
                    isScreenInteractiveState.value = true
                    recordPetInteraction()
                }
            }
        }
    }

    private val savedStateRegistryOwner by lazy { ServiceSavedStateRegistryOwner(this) }
    private val viewModelStoreOwner by lazy { ServiceViewModelStoreOwner() }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        return START_NOT_STICKY
    }

    @SuppressLint("ClickableViewAccessibility", "RtlHardcoded")
    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            isWidgetActive.value = false
            stopSelf()
            return
        }

        isWidgetActive.value = true
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        preferencesRepository = UserPreferencesRepository(applicationContext)

        systemNightModeMaskState.value = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager
        isScreenInteractiveState.value = powerManager?.isInteractive ?: true

        val layoutFlag = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        val density = resources.displayMetrics.density
        val initialBounds = computeSafeAreaBounds()
        val petSizePx = (OverlayEdgeSnap.PET_SIZE_DP * density).roundToInt()

        controllerParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.RIGHT
            x = computeEdgeInsetPx(AppConstants.DEFAULT_OVERLAY_DOCK_SIDE, initialBounds)
            y = OverlayEdgeSnap.yPxForFraction(
                AppConstants.DEFAULT_OVERLAY_DOCK_Y_FRACTION,
                initialBounds,
                petSizePx
            )
        }

        subtitleParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            x = 0
            // 112dp clears the navigation bar and MainScreen bottom CTA bar across densities
            y = (112f * density).toInt()
        }

        dismissTargetParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            x = 0
            y = (36f * density).toInt()
        }

        controllerComposeView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                OverlayLocalizedThemeHost {
                    val isCapsuleVisible by capsuleVisibleState.collectAsState()
                    val dockSide by dockSideState.collectAsState()
                    val isMenuExpanded by isMenuExpandedState.collectAsState()
                    val isDragging by isDraggingState.collectAsState()
                    val isIdleDimmed by isIdleDimmedState.collectAsState()
                    val isScreenInteractive by isScreenInteractiveState.collectAsState()

                    AladFloatingPet(
                        visible = isCapsuleVisible,
                        dockSide = dockSide,
                        isMenuExpanded = isMenuExpanded,
                        isDragging = isDragging,
                        isIdleDimmed = isIdleDimmed,
                        isScreenInteractive = isScreenInteractive,
                        onExitFinished = { stopSelf() },
                        onToggleMenu = {
                            recordPetInteraction()
                            val next = !isMenuExpandedState.value
                            isMenuExpandedState.value = next
                            updateGestureExclusionRects()
                        },
                        onSwitchDockSide = {
                            recordPetInteraction()
                            switchDockSideProgrammatically()
                        },
                        onToggleDubbing = { isCurrentlyRunning ->
                            recordPetInteraction()
                            if (isCurrentlyRunning) {
                                StartCoordinator.stopDubbingServiceSafely(this@OverlayWidgetService)
                            } else {
                                val intent = Intent(this@OverlayWidgetService, TransparentCaptureActivity::class.java).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                runCatching { startActivity(intent) }
                            }
                        },
                        onToggleMutePersist = { newMuted ->
                            recordPetInteraction()
                            lifecycleScope.launch {
                                runCatching { preferencesRepository.updateDubbingMuted(newMuted) }
                            }
                        },
                        onClose = { requestCloseController() }
                    )
                }
            }
        }
        controllerContainer = createDragInterceptContainer().apply {
            // Start INVISIBLE until DataStore delivers saved dock position (0 initial jump)
            visibility = View.INVISIBLE
            addView(
                controllerComposeView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            )
            setViewTreeLifecycleOwner(this@OverlayWidgetService)
            setViewTreeSavedStateRegistryOwner(savedStateRegistryOwner)
            setViewTreeViewModelStoreOwner(viewModelStoreOwner)
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                updateGestureExclusionRects()
            }
        }
        controllerComposeView.setViewTreeLifecycleOwner(this)
        controllerComposeView.setViewTreeSavedStateRegistryOwner(savedStateRegistryOwner)
        controllerComposeView.setViewTreeViewModelStoreOwner(viewModelStoreOwner)

        subtitleComposeView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            visibility = View.GONE
            setContent {
                OverlayLocalizedThemeHost {
                    val isSubtitleShown by subtitleVisibleState.collectAsState()
                    val isPetDragging by isDraggingState.collectAsState()
                    FloatingCinemaSubtitles(
                        visible = isSubtitleShown,
                        isPetDragging = isPetDragging,
                        onExitFinished = { finalizeSubtitleHidden() },
                        onDrag = { dx, dy ->
                            subtitleParams?.let { p ->
                                p.x = p.x + dx.toInt()
                                p.y = (p.y - dy.toInt()).coerceAtLeast(20)
                                runCatching { windowManager.updateViewLayout(subtitleComposeView, p) }
                            }
                        },
                        onDismiss = {
                            DubbingSessionRepository.setSubtitleOverlayVisibility(false)
                        }
                    )
                }
            }
        }
        subtitleComposeView.setViewTreeLifecycleOwner(this)
        subtitleComposeView.setViewTreeSavedStateRegistryOwner(savedStateRegistryOwner)
        subtitleComposeView.setViewTreeViewModelStoreOwner(viewModelStoreOwner)

        dismissTargetComposeView = ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            visibility = View.GONE
            setContent {
                OverlayLocalizedThemeHost {
                    val highlighted by isOverDismissTargetState.collectAsState()
                    FloatingDismissTarget(isHighlighted = highlighted)
                }
            }
        }
        dismissTargetComposeView.setViewTreeLifecycleOwner(this)
        dismissTargetComposeView.setViewTreeSavedStateRegistryOwner(savedStateRegistryOwner)
        dismissTargetComposeView.setViewTreeViewModelStoreOwner(viewModelStoreOwner)

        val controllerAdded = runCatching {
            windowManager.addView(controllerContainer, controllerParams)
        }.onFailure { e ->
            android.util.Log.e("OverlayWidgetService", "Error attaching controller view", e)
        }.isSuccess

        if (!controllerAdded) {
            isWidgetActive.value = false
            stopSelf()
            return
        }
        isControllerViewAttached = true

        try {
            windowManager.addView(subtitleComposeView, subtitleParams)
            isSubtitleViewAttached = true
        } catch (e: Exception) {
            android.util.Log.e("OverlayWidgetService", "Error attaching subtitle view", e)
        }

        try {
            windowManager.addView(dismissTargetComposeView, dismissTargetParams)
            isDismissTargetAttached = true
        } catch (e: Exception) {
            android.util.Log.e("OverlayWidgetService", "Error attaching dismiss target view", e)
        }

        val screenFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }
        runCatching {
            ContextCompat.registerReceiver(this, screenStateReceiver, screenFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
            isScreenReceiverRegistered = true
        }

        // Single snapshotFlow collector for Theme, Accent, IconStyle, App Language, and initial Dock position
        lifecycleScope.launch {
            preferencesRepository.snapshotFlow.collect { snapshot ->
                overlayPrefsState.value = OverlayAppearancePrefs(
                    themeMode = snapshot.themeMode,
                    accentPalette = snapshot.accentPalette,
                    iconStyle = snapshot.iconStyle,
                    appLocale = snapshot.appLocale
                )
                if (!isInitialDockApplied && !isClosing) {
                    isInitialDockApplied = true
                    val side = AppConstants.resolveOverlayDockSide(snapshot.overlayDockSide)
                    val yFrac = AppConstants.resolveOverlayDockYFraction(snapshot.overlayDockYFraction)
                    dockSideState.value = side
                    dockYFractionState.value = yFrac
                    applyDockedPosition(side, yFrac)
                    if (isControllerViewAttached && !isClosing) {
                        controllerContainer.visibility = View.VISIBLE
                        capsuleVisibleState.value = true
                        updateGestureExclusionRects()
                    }
                }
            }
        }

        // Idle auto-dim timer (10s -> alpha 0.65f when idle & interactive)
        lifecycleScope.launch {
            combine(
                DubbingSessionRepository.isDubbingRunning,
                isDraggingState,
                isMenuExpandedState,
                isScreenInteractiveState,
                interactionTickState
            ) { isRunning, isDragging, isExpanded, isInteractive, _ ->
                !isRunning && !isDragging && !isExpanded && isInteractive
            }.collect { canAutoDim ->
                idleDimJob?.cancel()
                idleDimJob = null
                if (!canAutoDim) {
                    isIdleDimmedState.value = false
                } else {
                    isIdleDimmedState.value = false
                    idleDimJob = lifecycleScope.launch {
                        delay(OverlayEdgeSnap.IDLE_DIM_AFTER_MS)
                        if (!isClosing &&
                            !DubbingSessionRepository.isDubbingRunning.value &&
                            !isDraggingState.value &&
                            !isMenuExpandedState.value &&
                            isScreenInteractiveState.value
                        ) {
                            isIdleDimmedState.value = true
                        }
                    }
                }
            }
        }

        lifecycleScope.launch {
            combine(
                DubbingSessionRepository.isDubbingRunning,
                DubbingSessionRepository.isSubtitleOverlayVisible
            ) { isRunning, isVisible ->
                isRunning && isVisible
            }.collect { shouldShowSubtitles ->
                if (!isSubtitleViewAttached) return@collect
                subtitleParams?.let { params ->
                    if (shouldShowSubtitles) {
                        subtitleHideJob?.cancel()
                        subtitleHideJob = null
                        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        subtitleComposeView.visibility = View.VISIBLE
                        runCatching { windowManager.updateViewLayout(subtitleComposeView, params) }
                        subtitleVisibleState.value = true
                    } else {
                        // Attach FLAG_NOT_TOUCHABLE immediately so the exiting overlay never blocks touches
                        params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        runCatching { windowManager.updateViewLayout(subtitleComposeView, params) }
                        subtitleVisibleState.value = false

                        subtitleHideJob?.cancel()
                        if (!AladMotion.areSystemAnimatorsEnabled() || subtitleComposeView.visibility != View.VISIBLE) {
                            subtitleComposeView.visibility = View.GONE
                        } else {
                            subtitleHideJob = lifecycleScope.launch {
                                delay(AladMotion.DURATION_MICRO_MS.toLong() + 60L)
                                finalizeSubtitleHidden()
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        systemNightModeMaskState.value = newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK
        snapJob?.cancel()
        snapJob = null
        if (isInitialDockApplied && !isClosing && !isDraggingState.value) {
            applyDockedPosition(dockSideState.value, dockYFractionState.value)
            updateGestureExclusionRects()
        }
    }

    private fun recordPetInteraction() {
        isIdleDimmedState.value = false
        interactionTickState.value = SystemClock.elapsedRealtime()
    }

    private fun computeContainerSizePx(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val dm = resources.displayMetrics
            dm.widthPixels to dm.heightPixels
        }
    }

    private fun computeSafeAreaBounds(): SafeAreaBounds {
        val density = resources.displayMetrics.density
        val marginPx = (OverlayEdgeSnap.SAFE_EDGE_MARGIN_DP * density).roundToInt()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = windowManager.currentWindowMetrics
            val rect = metrics.bounds
            val insets = metrics.windowInsets.getInsetsIgnoringVisibility(
                WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout()
            )
            SafeAreaBounds(
                left = insets.left + marginPx,
                top = insets.top + marginPx,
                right = (rect.width() - insets.right - marginPx).coerceAtLeast(insets.left + marginPx),
                bottom = (rect.height() - insets.bottom - marginPx).coerceAtLeast(insets.top + marginPx)
            )
        } else {
            val dm = resources.displayMetrics
            val rootInsets = if (isControllerViewAttached && ::controllerContainer.isInitialized) {
                controllerContainer.rootWindowInsets
            } else {
                null
            }
            @Suppress("DEPRECATION")
            val topInset = maxOf(
                rootInsets?.systemWindowInsetTop ?: (24f * density).roundToInt(),
                rootInsets?.displayCutout?.safeInsetTop ?: 0
            )
            @Suppress("DEPRECATION")
            val bottomInset = maxOf(
                rootInsets?.systemWindowInsetBottom ?: (48f * density).roundToInt(),
                rootInsets?.displayCutout?.safeInsetBottom ?: 0
            )
            SafeAreaBounds(
                left = marginPx,
                top = topInset + marginPx,
                right = (dm.widthPixels - marginPx).coerceAtLeast(marginPx),
                bottom = (dm.heightPixels - bottomInset - marginPx).coerceAtLeast(topInset + marginPx)
            )
        }
    }

    private fun computeEdgeInsetPx(side: String, bounds: SafeAreaBounds): Int {
        val (containerWidth, _) = computeContainerSizePx()
        return if (AppConstants.resolveOverlayDockSide(side) == AppConstants.OVERLAY_DOCK_RIGHT) {
            (containerWidth - bounds.right).coerceAtLeast(0)
        } else {
            bounds.left.coerceAtLeast(0)
        }
    }

    @SuppressLint("RtlHardcoded")
    private fun applyDockedPosition(side: String, yFraction: Float) {
        val params = controllerParams ?: return
        if (!isControllerViewAttached || isClosing) return
        val bounds = computeSafeAreaBounds()
        val petSizePx = (OverlayEdgeSnap.PET_SIZE_DP * resources.displayMetrics.density).roundToInt()
        val resolvedSide = AppConstants.resolveOverlayDockSide(side)
        params.gravity = Gravity.TOP or if (resolvedSide == AppConstants.OVERLAY_DOCK_RIGHT) {
            Gravity.RIGHT
        } else {
            Gravity.LEFT
        }
        params.x = computeEdgeInsetPx(resolvedSide, bounds)
        params.y = OverlayEdgeSnap.yPxForFraction(yFraction, bounds, petSizePx)
        runCatching { windowManager.updateViewLayout(controllerContainer, params) }
    }

    private fun switchDockSideProgrammatically() {
        snapJob?.cancel()
        snapJob = null
        isMenuExpandedState.value = false
        val nextSide = if (dockSideState.value == AppConstants.OVERLAY_DOCK_RIGHT) {
            AppConstants.OVERLAY_DOCK_LEFT
        } else {
            AppConstants.OVERLAY_DOCK_RIGHT
        }
        val yFrac = dockYFractionState.value
        dockSideState.value = nextSide
        applyDockedPosition(nextSide, yFrac)
        updateGestureExclusionRects()
        lifecycleScope.launch {
            runCatching { preferencesRepository.updateOverlayDock(nextSide, yFrac) }
        }
    }

    private fun updateGestureExclusionRects() {
        if (!isControllerViewAttached || !::controllerContainer.isInitialized) return
        val shouldExclude = !isClosing &&
            !isDraggingState.value &&
            !isMenuExpandedState.value &&
            controllerContainer.visibility == View.VISIBLE &&
            controllerContainer.width > 0 &&
            controllerContainer.height > 0
        controllerContainer.systemGestureExclusionRects = if (shouldExclude) {
            listOf(Rect(0, 0, controllerContainer.width, controllerContainer.height))
        } else {
            emptyList()
        }
    }

    private fun isPointInDismissTarget(rawX: Float, rawY: Float): Boolean {
        if (!isDismissTargetAttached || !::dismissTargetComposeView.isInitialized) return false
        if (dismissTargetComposeView.visibility != View.VISIBLE) return false
        val loc = IntArray(2)
        dismissTargetComposeView.getLocationOnScreen(loc)
        val w = dismissTargetComposeView.width
        val h = dismissTargetComposeView.height
        if (w <= 0 || h <= 0) return false
        // Generous 16dp forgiving hit halo around the 56x56dp target
        val pad = (16f * resources.displayMetrics.density).roundToInt()
        return OverlayEdgeSnap.isPointInsideRect(
            rawX = rawX,
            rawY = rawY,
            left = loc[0] - pad,
            top = loc[1] - pad,
            right = loc[0] + w + pad,
            bottom = loc[1] + h + pad
        )
    }

    @SuppressLint("ClickableViewAccessibility", "RtlHardcoded")
    private fun createDragInterceptContainer(): FrameLayout {
        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop.toFloat()
        return object : FrameLayout(this) {
            private var downRawX = 0f
            private var downRawY = 0f
            private var dragStartX = 0
            private var dragStartY = 0
            private var isDraggingGesture = false
            private var velocityTracker: VelocityTracker? = null

            private fun addVelocityMovement(event: MotionEvent) {
                velocityTracker?.let { vt ->
                    val screenEvent = MotionEvent.obtain(event).apply {
                        setLocation(event.rawX, event.rawY)
                    }
                    vt.addMovement(screenEvent)
                    screenEvent.recycle()
                }
            }

            private fun beginDrag(params: WindowManager.LayoutParams) {
                isDraggingGesture = true
                snapJob?.cancel()
                snapJob = null
                isMenuExpandedState.value = false
                isDraggingState.value = true
                updateGestureExclusionRects()
                if (isDismissTargetAttached && ::dismissTargetComposeView.isInitialized) {
                    dismissTargetComposeView.visibility = View.VISIBLE
                }

                // Atomic RIGHT -> LEFT gravity conversion (0-frame jump)
                val (containerWidth, _) = computeContainerSizePx()
                val viewW = width.takeIf { it > 0 }
                    ?: (OverlayEdgeSnap.PET_SIZE_DP * resources.displayMetrics.density).roundToInt()
                if ((params.gravity and Gravity.HORIZONTAL_GRAVITY_MASK) == Gravity.RIGHT) {
                    params.x = OverlayEdgeSnap.rightGravityXToLeftGravityX(
                        rightInsetX = params.x,
                        containerWidthPx = containerWidth,
                        viewWidthPx = viewW
                    )
                    params.gravity = Gravity.TOP or Gravity.LEFT
                }
                dragStartX = params.x
                dragStartY = params.y
            }

            private fun updateDragPosition(params: WindowManager.LayoutParams, event: MotionEvent) {
                val dx = event.rawX - downRawX
                val dy = event.rawY - downRawY
                val (containerWidth, containerHeight) = computeContainerSizePx()
                val petPx = (OverlayEdgeSnap.PET_SIZE_DP * resources.displayMetrics.density).roundToInt()
                params.x = (dragStartX + dx.roundToInt()).coerceIn(0, (containerWidth - petPx).coerceAtLeast(0))
                params.y = (dragStartY + dy.roundToInt()).coerceIn(0, (containerHeight - petPx).coerceAtLeast(0))
                if (isControllerViewAttached && !isClosing) {
                    runCatching { windowManager.updateViewLayout(this, params) }
                }
                isOverDismissTargetState.value = isPointInDismissTarget(event.rawX, event.rawY)
            }

            private fun finishDrag(params: WindowManager.LayoutParams, event: MotionEvent) {
                val vt = velocityTracker
                velocityTracker = null
                val wasDragging = isDraggingGesture
                isDraggingGesture = false

                if (!wasDragging) {
                    vt?.recycle()
                    return
                }

                val vx = if (vt != null) {
                    vt.computeCurrentVelocity(1000)
                    val v = vt.xVelocity
                    vt.recycle()
                    v
                } else {
                    0f
                }

                val droppedOnDismiss = event.actionMasked == MotionEvent.ACTION_UP &&
                    isPointInDismissTarget(event.rawX, event.rawY)
                isOverDismissTargetState.value = false
                isDraggingState.value = false
                if (isDismissTargetAttached && ::dismissTargetComposeView.isInitialized) {
                    dismissTargetComposeView.visibility = View.GONE
                }

                if (droppedOnDismiss) {
                    requestCloseController()
                    return
                }

                val bounds = computeSafeAreaBounds()
                val density = resources.displayMetrics.density
                val petPx = (OverlayEdgeSnap.PET_SIZE_DP * density).roundToInt()
                val target = OverlayEdgeSnap.computeSnapTarget(
                    currentX = params.x.toFloat(),
                    currentY = params.y.toFloat(),
                    velocityXPxPerSec = vx,
                    density = density,
                    bounds = bounds,
                    petSizePx = petPx
                )
                animateSnapToEdge(target)
            }

            override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
                val params = controllerParams ?: return false
                if (isClosing) return false
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> {
                        recordPetInteraction()
                        downRawX = event.rawX
                        downRawY = event.rawY
                        isDraggingGesture = false
                        velocityTracker?.recycle()
                        velocityTracker = VelocityTracker.obtain()
                        addVelocityMovement(event)
                        return false
                    }

                    MotionEvent.ACTION_MOVE -> {
                        addVelocityMovement(event)
                        val dx = event.rawX - downRawX
                        val dy = event.rawY - downRawY
                        if (!isDraggingGesture && hypot(dx.toDouble(), dy.toDouble()) > touchSlop) {
                            beginDrag(params)
                            updateDragPosition(params, event)
                            return true
                        }
                        return isDraggingGesture
                    }

                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        velocityTracker?.recycle()
                        velocityTracker = null
                        isDraggingGesture = false
                        return false
                    }
                }
                return false
            }

            override fun onTouchEvent(event: MotionEvent): Boolean {
                val params = controllerParams ?: return false
                if (isClosing) return false
                when (event.actionMasked) {
                    MotionEvent.ACTION_MOVE -> {
                        addVelocityMovement(event)
                        if (isDraggingGesture) {
                            updateDragPosition(params, event)
                            return true
                        }
                    }

                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        finishDrag(params, event)
                        return true
                    }
                }
                return super.onTouchEvent(event)
            }
        }
    }

    @SuppressLint("RtlHardcoded")
    private fun animateSnapToEdge(target: SnapTarget) {
        val params = controllerParams ?: return
        snapJob?.cancel()
        snapJob = null

        val startX = params.x
        val startY = params.y
        val durationMs = if (AladMotion.areSystemAnimatorsEnabled()) {
            AladMotion.DURATION_EDGE_SNAP_MS.toLong()
        } else {
            0L
        }

        snapJob = lifecycleScope.launch {
            if (durationMs > 0L) {
                val startTime = SystemClock.uptimeMillis()
                while (true) {
                    if (isClosing || !isControllerViewAttached) return@launch
                    val elapsed = SystemClock.uptimeMillis() - startTime
                    val t = (elapsed.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                    // Fast-out-slow-in ease-out cubic
                    val eased = 1f - (1f - t) * (1f - t) * (1f - t)
                    params.x = (startX + (target.xPx - startX) * eased).roundToInt()
                    params.y = (startY + (target.yPx - startY) * eased).roundToInt()
                    runCatching { windowManager.updateViewLayout(controllerContainer, params) }
                    if (t >= 1f) break
                    delay(16L)
                }
            }

            if (isClosing || !isControllerViewAttached) return@launch
            dockSideState.value = target.side
            dockYFractionState.value = target.yFraction
            applyDockedPosition(target.side, target.yFraction)
            updateGestureExclusionRects()
            recordPetInteraction()
            runCatching { preferencesRepository.updateOverlayDock(target.side, target.yFraction) }
        }
    }

    @Composable
    private fun OverlayLocalizedThemeHost(content: @Composable () -> Unit) {
        val prefs by overlayPrefsState.collectAsState()
        val nightModeMask by systemNightModeMaskState.collectAsState()
        val localizedCtx = remember(prefs.appLocale, nightModeMask) {
            LocaleHelper.localizedContext(
                base = this@OverlayWidgetService,
                appLocale = prefs.appLocale,
                nightModeMask = nightModeMask
            )
        }
        val systemDarkOverride = when (nightModeMask) {
            Configuration.UI_MODE_NIGHT_YES -> true
            Configuration.UI_MODE_NIGHT_NO -> false
            else -> null
        }
        CompositionLocalProvider(
            LocalContext provides localizedCtx,
            LocalConfiguration provides localizedCtx.resources.configuration
        ) {
            ALADTheme(
                themeMode = prefs.themeMode,
                accentPalette = prefs.accentPalette,
                iconStyle = prefs.iconStyle,
                systemDarkOverride = systemDarkOverride,
                content = content
            )
        }
    }

    private fun finalizeSubtitleHidden() {
        if (!subtitleVisibleState.value && isSubtitleViewAttached && ::subtitleComposeView.isInitialized) {
            subtitleComposeView.visibility = View.GONE
        }
    }

    private fun requestCloseController() {
        isClosing = true
        snapJob?.cancel()
        snapJob = null
        idleDimJob?.cancel()
        idleDimJob = null
        isMenuExpandedState.value = false
        isDraggingState.value = false
        isOverDismissTargetState.value = false
        if (isDismissTargetAttached && ::dismissTargetComposeView.isInitialized) {
            dismissTargetComposeView.visibility = View.GONE
        }
        controllerParams?.let { params ->
            params.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
            if (isControllerViewAttached && ::controllerContainer.isInitialized) {
                runCatching { windowManager.updateViewLayout(controllerContainer, params) }
            }
        }
        updateGestureExclusionRects()
        capsuleVisibleState.value = false
        if (!AladMotion.areSystemAnimatorsEnabled()) {
            stopSelf()
        } else {
            controllerCloseJob?.cancel()
            controllerCloseJob = lifecycleScope.launch {
                delay(AladMotion.DURATION_MICRO_MS.toLong() + 60L)
                stopSelf()
            }
        }
    }

    override fun onDestroy() {
        isClosing = true
        super.onDestroy()
        snapJob?.cancel()
        idleDimJob?.cancel()
        subtitleHideJob?.cancel()
        controllerCloseJob?.cancel()
        if (isScreenReceiverRegistered) {
            runCatching { unregisterReceiver(screenStateReceiver) }
            isScreenReceiverRegistered = false
        }
        isWidgetActive.value = false
        if (isControllerViewAttached && ::controllerContainer.isInitialized) {
            runCatching { windowManager.removeView(controllerContainer) }
            isControllerViewAttached = false
        }
        if (isSubtitleViewAttached && ::subtitleComposeView.isInitialized) {
            runCatching { windowManager.removeView(subtitleComposeView) }
            isSubtitleViewAttached = false
        }
        if (isDismissTargetAttached && ::dismissTargetComposeView.isInitialized) {
            runCatching { windowManager.removeView(dismissTargetComposeView) }
            isDismissTargetAttached = false
        }
        viewModelStoreOwner.viewModelStore.clear()
    }
}

@Composable
fun FloatingControllerCapsule(
    onDrag: (Float, Float) -> Unit,
    onClose: () -> Unit,
    onToggleMutePersist: (Boolean) -> Unit,
    onToggle: (Boolean) -> Unit,
    visible: Boolean = true,
    onExitFinished: () -> Unit = {}
) {
    val isRunning by DubbingSessionRepository.isDubbingRunning.collectAsState()
    val isSubtitleVisible by DubbingSessionRepository.isSubtitleOverlayVisible.collectAsState()
    val isDubbingMuted by DubbingSessionRepository.isDubbingMuted.collectAsState()
    val amplitude by DubbingSessionRepository.audioAmplitude.collectAsState()
    val motionPolicy = rememberMotionPolicy()
    val transitionState = remember { MutableTransitionState(false) }

    LaunchedEffect(visible) {
        transitionState.targetState = visible
    }
    LaunchedEffect(transitionState.isIdle, transitionState.currentState, visible) {
        if (!visible && transitionState.isIdle && !transitionState.currentState) {
            onExitFinished()
        }
    }

    AnimatedVisibility(
        visibleState = transitionState,
        enter = AladMotion.overlayEnter(motionPolicy),
        exit = AladMotion.overlayExit(motionPolicy),
        label = "overlay_capsule_visibility"
    ) {
        FloatingControllerCapsuleContent(
            isRunning = isRunning,
            isDubbingMuted = isDubbingMuted,
            isSubtitleVisible = isSubtitleVisible,
            amplitude = amplitude,
            motionPolicy = motionPolicy,
            onDrag = onDrag,
            onToggleRun = { onToggle(isRunning) },
            onToggleMute = {
                DubbingSessionRepository.toggleDubbingMute()
                onToggleMutePersist(DubbingSessionRepository.isDubbingMuted.value)
            },
            onToggleSubtitles = { DubbingSessionRepository.toggleSubtitleOverlayVisibility() },
            onClose = onClose
        )
    }
}

@Composable
fun FloatingControllerCapsuleContent(
    isRunning: Boolean,
    isDubbingMuted: Boolean,
    isSubtitleVisible: Boolean,
    amplitude: Float,
    onDrag: (Float, Float) -> Unit = { _, _ -> },
    onToggleRun: () -> Unit = {},
    onToggleMute: () -> Unit = {},
    onToggleSubtitles: () -> Unit = {},
    onClose: () -> Unit = {},
    motionPolicy: MotionPolicy = rememberMotionPolicy()
) {
    val haptic = LocalHapticFeedback.current
    val pulseScale = if (AladMotion.shouldRunLoop(isActive = isRunning, policy = motionPolicy)) {
        val infiniteTransition = rememberInfiniteTransition(label = "overlay_pulse")
        infiniteTransition.animateFloat(
            initialValue = 0.85f,
            targetValue = 1.15f,
            animationSpec = AladMotion.overlayEqPulseSpec(),
            label = "overlay_pulse_scale"
        ).value
    } else {
        1f
    }

    val editorial = LocalEditorialColors.current
    val capsuleBorderColor by animateColorAsState(
        targetValue = if (isRunning) editorial.liveEmerald.copy(alpha = 0.5f) else editorial.outlineHairline,
        animationSpec = AladMotion.colorSpec(motionPolicy),
        label = "overlay_capsule_border"
    )
    val toggleContainerColor by animateColorAsState(
        targetValue = if (isRunning) editorial.dangerStopCta else MaterialTheme.colorScheme.primary,
        animationSpec = AladMotion.colorSpec(motionPolicy),
        label = "overlay_toggle_container"
    )
    val toggleContentColor by animateColorAsState(
        targetValue = if (isRunning) editorial.onDangerStopCta else MaterialTheme.colorScheme.onPrimary,
        animationSpec = AladMotion.colorSpec(motionPolicy),
        label = "overlay_toggle_content"
    )
    val controllerDesc = stringResource(R.string.cd_overlay_controller)
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            width = 1.dp,
            color = capsuleBorderColor
        ),
        shadowElevation = 8.dp,
        modifier = Modifier
            .semantics { contentDescription = controllerDesc }
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDrag(dragAmount.x, dragAmount.y)
                }
            }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            FilledTonalIconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onToggleRun()
                },
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = toggleContainerColor,
                    contentColor = toggleContentColor
                ),
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = if (isRunning) Icons.Default.Stop else Icons.Default.PlayArrow,
                    contentDescription = stringResource(if (isRunning) R.string.btn_stop else R.string.btn_start),
                    modifier = Modifier.size(22.dp)
                )
            }

            if (isRunning) {
                // 3-Bar M3 Equalizer
                val ampFactor = (amplitude * 1.5f).coerceIn(0.2f, 1f)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.padding(horizontal = 4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height((6 + 10 * ampFactor * pulseScale).coerceIn(4f, 20f).dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(editorial.liveEmerald)
                    )
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height((8 + 12 * ampFactor * (2f - pulseScale)).coerceIn(4f, 22f).dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(editorial.liveEmerald)
                    )
                    Box(
                        modifier = Modifier
                            .width(3.dp)
                            .height((5 + 8 * ampFactor * pulseScale).coerceIn(4f, 18f).dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(editorial.liveEmerald)
                    )
                }

                val muteStateDesc = stringResource(if (isDubbingMuted) R.string.muted_label else R.string.state_on)
                FilledTonalIconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleMute()
                    },
                    colors = if (isDubbingMuted) {
                        IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer
                        )
                    } else {
                        IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .semantics {
                            selected = isDubbingMuted
                            stateDescription = muteStateDesc
                        }
                ) {
                    Icon(
                        imageVector = if (isDubbingMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = stringResource(R.string.cd_toggle_mute),
                        modifier = Modifier.size(20.dp)
                    )
                }

                val subtitleStateDesc = stringResource(if (isSubtitleVisible) R.string.state_on else R.string.state_off)
                FilledTonalIconButton(
                    onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleSubtitles()
                    },
                    colors = if (isSubtitleVisible) {
                        IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = editorial.liveEmeraldContainer,
                            contentColor = editorial.liveEmerald
                        )
                    } else {
                        IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .semantics {
                            selected = isSubtitleVisible
                            stateDescription = subtitleStateDesc
                        }
                ) {
                    Icon(
                        imageVector = if (isSubtitleVisible) Icons.Default.Subtitles else Icons.Default.VisibilityOff,
                        contentDescription = stringResource(R.string.cd_toggle_subtitles),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            FilledTonalIconButton(
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onClose()
                },
                colors = IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = stringResource(R.string.cd_close_widget),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun FloatingCinemaSubtitles(
    onDrag: (Float, Float) -> Unit,
    onDismiss: () -> Unit,
    visible: Boolean = true,
    isPetDragging: Boolean = false,
    onExitFinished: () -> Unit = {}
) {
    val liveSubtitleText by DubbingSessionRepository.overlaySubtitleText.collectAsState()
    val liveSourceSubtitleText by DubbingSessionRepository.overlaySourceSubtitleText.collectAsState()
    val showDualSubtitles by DubbingSessionRepository.showDualSubtitles.collectAsState()
    val isGeminiReady by DubbingSessionRepository.isGeminiReady.collectAsState()
    val motionPolicy = rememberMotionPolicy()
    val transitionState = remember { MutableTransitionState(false) }

    LaunchedEffect(visible) {
        transitionState.targetState = visible
    }
    LaunchedEffect(transitionState.isIdle, transitionState.currentState, visible) {
        if (!visible && transitionState.isIdle && !transitionState.currentState) {
            onExitFinished()
        }
    }

    AnimatedVisibility(
        visibleState = transitionState,
        enter = AladMotion.overlayEnter(motionPolicy),
        exit = AladMotion.overlayExit(motionPolicy),
        label = "overlay_subtitles_visibility"
    ) {
        FloatingCinemaSubtitlesContent(
            liveSubtitleText = liveSubtitleText,
            liveSourceSubtitleText = liveSourceSubtitleText,
            showDualSubtitles = showDualSubtitles,
            isGeminiReady = isGeminiReady,
            isPetDragging = isPetDragging,
            motionPolicy = motionPolicy,
            onDrag = onDrag,
            onDismiss = onDismiss
        )
    }
}

@Composable
fun FloatingCinemaSubtitlesContent(
    liveSubtitleText: String,
    liveSourceSubtitleText: String,
    showDualSubtitles: Boolean,
    isGeminiReady: Boolean,
    isPetDragging: Boolean = false,
    motionPolicy: MotionPolicy = rememberMotionPolicy(),
    onDrag: (Float, Float) -> Unit = { _, _ -> },
    onDismiss: () -> Unit = {}
) {
    val editorial = LocalEditorialColors.current
    val headerLabel = stringResource(R.string.overlay_subtitles_header)
    val hasContent = liveSubtitleText.isNotEmpty() ||
        (showDualSubtitles && liveSourceSubtitleText.isNotEmpty())
    val dragDimAlpha by animateFloatAsState(
        targetValue = if (isPetDragging) OverlayEdgeSnap.SUBTITLE_DRAG_ALPHA else 1f,
        animationSpec = AladMotion.colorSpec(motionPolicy),
        label = "subtitle_pet_drag_alpha"
    )

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, editorial.outlineHairline),
        shadowElevation = 8.dp,
        modifier = Modifier
            .alpha(dragDimAlpha)
            .padding(horizontal = 12.dp)
            .widthIn(min = 260.dp, max = 340.dp)
            .semantics { contentDescription = headerLabel }
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onDrag(dragAmount.x, dragAmount.y)
                }
            }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                if (isGeminiReady) {
                                    editorial.liveEmeraldDot
                                } else {
                                    MaterialTheme.colorScheme.outline
                                }
                            )
                    )
                    Text(
                        text = headerLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isGeminiReady) {
                            editorial.liveEmerald
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }

                FilledTonalIconButton(
                    onClick = onDismiss,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.cd_hide_subtitles),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            if (hasContent) {
                if (showDualSubtitles && liveSourceSubtitleText.isNotEmpty()) {
                    Text(
                        text = liveSourceSubtitleText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (liveSubtitleText.isNotEmpty()) {
                    Text(
                        text = liveSubtitleText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            } else {
                Text(
                    text = stringResource(R.string.subtitles_waiting),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
