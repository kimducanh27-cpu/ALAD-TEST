package com.alad.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.alad.app.core.config.AppConstants
import com.alad.app.core.diagnostics.GlobalDiagnosticBuffer
import com.alad.app.core.locale.LocaleHelper
import com.alad.app.core.model.ErrorCategory
import com.alad.app.core.service.StartCoordinator
import com.alad.app.data.repository.UserPreferencesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TransparentCaptureActivity : ComponentActivity() {

    private lateinit var preferencesRepository: UserPreferencesRepository
    private val mainHandler = Handler(Looper.getMainLooper())
    private var finishFallbackRunnable: Runnable? = null

    @Volatile
    private var activeAppLocale: String = AppConstants.LOCALE_SYSTEM

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            startCaptureServiceAndAwaitStart(result.resultCode, result.data!!)
        } else {
            GlobalDiagnosticBuffer.append("W", ErrorCategory.AUDIO.wireName, "Overlay screen capture denied")
            showLocalizedToast(R.string.permission_capture_denied)
            finishSilently()
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        val audioGranted = StartCoordinator.hasAudioPermission(this)
        val notificationsGranted = StartCoordinator.hasNotificationPermission(this)
        when {
            !audioGranted -> {
                GlobalDiagnosticBuffer.append("W", ErrorCategory.AUDIO.wireName, "Overlay audio permission denied")
                showLocalizedToast(R.string.permission_audio_required)
                finishSilently()
            }
            !notificationsGranted -> {
                GlobalDiagnosticBuffer.append("W", ErrorCategory.AUDIO.wireName, "Overlay notifications permission denied")
                showLocalizedToast(R.string.permission_notifications_required)
                finishSilently()
            }
            else -> requestScreenCapture()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        preferencesRepository = UserPreferencesRepository(applicationContext)
        if (savedInstanceState == null) {
            runStartFlow()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        runStartFlow()
    }

    override fun onDestroy() {
        finishFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
        finishFallbackRunnable = null
        super.onDestroy()
    }

    private fun runStartFlow() {
        lifecycleScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                preferencesRepository.readSnapshot()
            }
            activeAppLocale = snapshot.appLocale
            if (!AppConstants.isValidApiKey(snapshot.apiKey)) {
                showLocalizedToast(R.string.api_key_missing_prompt)
                startActivity(buildSettingsRedirectIntent(this@TransparentCaptureActivity))
                finishSilently()
                return@launch
            }
            checkPermissionsAndProceed()
        }
    }

    private fun checkPermissionsAndProceed() {
        val missingPermissions = StartCoordinator.missingPermissions(this)
        if (missingPermissions.isEmpty()) {
            requestScreenCapture()
        } else {
            permissionLauncher.launch(missingPermissions.toTypedArray())
        }
    }

    private fun requestScreenCapture() {
        val mediaProjectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCaptureLauncher.launch(mediaProjectionManager.createScreenCaptureIntent())
    }

    private fun startCaptureServiceAndAwaitStart(resultCode: Int, data: Intent) {
        val receiver = createFinishReceiver()
        val intent = StartCoordinator.buildStartServiceIntent(
            context = this,
            resultCode = resultCode,
            data = data,
            startedReceiver = receiver
        )
        val started = runCatching {
            ContextCompat.startForegroundService(this, intent)
        }.onFailure { e ->
            GlobalDiagnosticBuffer.append("E", ErrorCategory.AUDIO.wireName, "Overlay startForegroundService failed: ${e.message}")
            showLocalizedToast(R.string.error_audio)
            finishSilently()
        }.isSuccess
        if (started) {
            scheduleFallbackFinish()
        }
    }

    private fun createFinishReceiver(): ResultReceiver {
        return object : ResultReceiver(mainHandler) {
            override fun onReceiveResult(resultCode: Int, resultData: Bundle?) {
                finishSilently()
            }
        }
    }

    private fun scheduleFallbackFinish() {
        finishFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
        val fallback = Runnable { finishSilently() }
        finishFallbackRunnable = fallback
        mainHandler.postDelayed(fallback, 1_500L)
    }

    private fun showLocalizedToast(stringResId: Int) {
        val localized = LocaleHelper.localizedContext(this, activeAppLocale)
        Toast.makeText(this, localized.getString(stringResId), Toast.LENGTH_SHORT).show()
    }

    private fun finishSilently() {
        finishFallbackRunnable?.let { mainHandler.removeCallbacks(it) }
        finishFallbackRunnable = null
        if (!isFinishing) {
            finish()
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    companion object {
        fun buildSettingsRedirectIntent(context: Context): Intent {
            return StartCoordinator.buildSettingsRedirectIntent(context)
        }
    }
}
