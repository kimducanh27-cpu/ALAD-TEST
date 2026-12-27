package com.alad.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.view.View
import android.view.ViewTreeObserver
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.alad.app.ui.theme.AladMotion
import com.alad.app.ui.theme.rememberMotionPolicy
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alad.app.core.config.AppConstants
import com.alad.app.core.diagnostics.GlobalDiagnosticBuffer
import com.alad.app.core.locale.LocaleHelper
import com.alad.app.core.model.ErrorCategory
import com.alad.app.core.service.StartCoordinator
import com.alad.app.data.repository.DailyStatsRepository
import com.alad.app.data.repository.UserPreferencesRepository
import com.alad.app.presentation.main.MainScreen
import com.alad.app.presentation.main.MainViewModel
import com.alad.app.presentation.main.MainViewModelFactory
import com.alad.app.presentation.settings.SettingsScreen
import com.alad.app.presentation.settings.SettingsViewModel
import com.alad.app.presentation.settings.SettingsViewModelFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ThemeAppearance(
    val themeMode: String = AppConstants.THEME_DARK,
    val accentPalette: String = AppConstants.ACCENT_QUIET_INK,
    val iconStyle: String = AppConstants.ICON_STYLE_TONAL
)

class MainActivity : AppCompatActivity() {

    private lateinit var preferencesRepository: UserPreferencesRepository
    private val appearanceState = MutableStateFlow<ThemeAppearance?>(null)
    private val pendingScreenFlow = MutableStateFlow<String?>(null)
    private val missingApiKeyEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            startCaptureDubbingService(result.resultCode, result.data!!)
        } else {
            GlobalDiagnosticBuffer.append("W", ErrorCategory.AUDIO.wireName, "Screen capture permission denied")
            Toast.makeText(this, getString(R.string.permission_capture_denied), Toast.LENGTH_SHORT).show()
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        val audioGranted = StartCoordinator.hasAudioPermission(this)
        val notificationsGranted = StartCoordinator.hasNotificationPermission(this)
        when {
            !audioGranted -> {
                GlobalDiagnosticBuffer.append("W", ErrorCategory.AUDIO.wireName, "RECORD_AUDIO permission denied")
                Toast.makeText(this, getString(R.string.permission_audio_required), Toast.LENGTH_SHORT).show()
            }
            !notificationsGranted -> {
                GlobalDiagnosticBuffer.append("W", ErrorCategory.AUDIO.wireName, "POST_NOTIFICATIONS permission denied")
                Toast.makeText(this, getString(R.string.permission_notifications_required), Toast.LENGTH_SHORT).show()
            }
            else -> launchScreenCapture()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        preferencesRepository = UserPreferencesRepository(applicationContext)
        DailyStatsRepository.init(applicationContext)

        // Single appearance collector + OnPreDrawListener gate to prevent startup theme flash
        lifecycleScope.launch {
            preferencesRepository.snapshotFlow
                .map { ThemeAppearance(it.themeMode, it.accentPalette, it.iconStyle) }
                .distinctUntilChanged()
                .collect { appearanceState.value = it }
        }
        val rootContentView = findViewById<View>(android.R.id.content)
        rootContentView.viewTreeObserver.addOnPreDrawListener(
            object : ViewTreeObserver.OnPreDrawListener {
                override fun onPreDraw(): Boolean {
                    if (appearanceState.value != null) {
                        rootContentView.viewTreeObserver.removeOnPreDrawListener(this)
                        return true
                    }
                    return false
                }
            }
        )

        // Reconcile Android 13+ OS per-app language changes back into DataStore so Services/Overlay stay synced
        LocaleHelper.readPlatformOverrideLocale()?.let { platformOverride ->
            lifecycleScope.launch(Dispatchers.IO) {
                val stored = preferencesRepository.appLocaleFlow.first()
                if (stored != platformOverride) {
                    preferencesRepository.updateAppLocale(platformOverride)
                }
            }
        }

        // Consume EXTRA_INITIAL_SCREEN only on fresh creation
        val initialScreenForCreate = if (savedInstanceState == null) {
            consumeInitialScreen(intent)
        } else {
            null
        }
        initialScreenForCreate?.let { pendingScreenFlow.value = it }

        setContent {
            var currentScreen by rememberSaveable {
                mutableStateOf(initialScreenForCreate ?: AppConstants.SCREEN_MAIN)
            }
            val pendingScreen by pendingScreenFlow.collectAsState()

            LaunchedEffect(pendingScreen) {
                if (pendingScreen != null) {
                    currentScreen = pendingScreen!!
                    pendingScreenFlow.value = null
                }
            }

            val appearance by appearanceState.collectAsState()
            val effectiveAppearance = appearance ?: ThemeAppearance()

            val motionPolicy = rememberMotionPolicy()
            val mainViewModel: MainViewModel = viewModel(
                factory = remember(preferencesRepository) { MainViewModelFactory(preferencesRepository) }
            )
            val settingsViewModel: SettingsViewModel = viewModel(
                factory = remember(preferencesRepository) { SettingsViewModelFactory(preferencesRepository) }
            )

            BackHandler(enabled = currentScreen == AppConstants.SCREEN_SETTINGS) {
                currentScreen = AppConstants.SCREEN_MAIN
            }

            com.alad.app.ui.theme.ALADTheme(
                themeMode = effectiveAppearance.themeMode,
                accentPalette = effectiveAppearance.accentPalette,
                iconStyle = effectiveAppearance.iconStyle
            ) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    AnimatedContent(
                        targetState = currentScreen,
                        transitionSpec = {
                            AladMotion.screenTransition(
                                forwardToSettings = targetState == AppConstants.SCREEN_SETTINGS,
                                policy = motionPolicy
                            )
                        },
                        label = "main_settings_transition"
                    ) { screen ->
                        when (screen) {
                            AppConstants.SCREEN_MAIN -> {
                                MainScreen(
                                    viewModel = mainViewModel,
                                    onNavigateToSettings = { currentScreen = AppConstants.SCREEN_SETTINGS },
                                    onConnectClicked = { handleStartRequested() },
                                    onDisconnectClicked = { stopDubbingService() },
                                    missingApiKeyEvents = missingApiKeyEvents
                                )
                            }

                            AppConstants.SCREEN_SETTINGS -> {
                                SettingsScreen(
                                    viewModel = settingsViewModel,
                                    onBack = { currentScreen = AppConstants.SCREEN_MAIN }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        DailyStatsRepository.refreshCurrentDayAsync()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeInitialScreen(intent)?.let { pendingScreenFlow.value = it }
    }

    private fun handleStartRequested() {
        lifecycleScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                preferencesRepository.readSnapshot()
            }
            if (!AppConstants.isValidApiKey(snapshot.apiKey)) {
                missingApiKeyEvents.tryEmit(Unit)
                return@launch
            }
            checkPermissionsAndConnect()
        }
    }

    private fun checkPermissionsAndConnect() {
        val missingPermissions = StartCoordinator.missingPermissions(this)
        if (missingPermissions.isEmpty()) {
            launchScreenCapture()
        } else {
            permissionLauncher.launch(missingPermissions.toTypedArray())
        }
    }

    private fun launchScreenCapture() {
        val mediaProjectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCaptureLauncher.launch(mediaProjectionManager.createScreenCaptureIntent())
    }

    private fun startCaptureDubbingService(resultCode: Int, data: Intent) {
        val intent = StartCoordinator.buildStartServiceIntent(
            context = this,
            resultCode = resultCode,
            data = data
        )
        runCatching {
            ContextCompat.startForegroundService(this, intent)
        }.onFailure { e ->
            GlobalDiagnosticBuffer.append("E", ErrorCategory.AUDIO.wireName, "startForegroundService failed: ${e.message}")
            Toast.makeText(this, getString(R.string.error_audio), Toast.LENGTH_SHORT).show()
        }
    }

    private fun stopDubbingService() {
        StartCoordinator.stopDubbingServiceSafely(this)
    }

    companion object {
        internal fun resolveInitialScreen(extraValue: String?): String? {
            return when (extraValue) {
                AppConstants.SCREEN_SETTINGS -> AppConstants.SCREEN_SETTINGS
                AppConstants.SCREEN_MAIN -> AppConstants.SCREEN_MAIN
                else -> null
            }
        }

        internal fun extractInitialScreen(intent: Intent?): String? {
            return resolveInitialScreen(intent?.getStringExtra(AppConstants.EXTRA_INITIAL_SCREEN))
        }

        internal fun consumeInitialScreen(intent: Intent?): String? {
            val screen = extractInitialScreen(intent)
            if (screen != null) {
                intent?.removeExtra(AppConstants.EXTRA_INITIAL_SCREEN)
            }
            return screen
        }
    }
}
