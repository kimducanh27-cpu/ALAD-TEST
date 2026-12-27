package com.alad.app.core.service

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.ResultReceiver
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.alad.app.MainActivity
import com.alad.app.core.config.AppConstants

object StartCoordinator {

    @SuppressLint("InlinedApi")
    fun requiredPermissions(sdkInt: Int = Build.VERSION.SDK_INT): List<String> {
        return buildList {
            add(Manifest.permission.RECORD_AUDIO)
            if (sdkInt >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    fun missingPermissions(context: Context): List<String> {
        return requiredPermissions().filter { permission ->
            ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasAudioPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("InlinedApi")
    fun hasNotificationPermission(context: Context, sdkInt: Int = Build.VERSION.SDK_INT): Boolean {
        if (sdkInt < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun buildStartServiceIntent(
        context: Context,
        resultCode: Int,
        data: Intent,
        startedReceiver: ResultReceiver? = null
    ): Intent {
        return Intent(context, AudioDubbingForegroundService::class.java).apply {
            action = AudioDubbingForegroundService.ACTION_START
            putExtra(AudioDubbingForegroundService.EXTRA_RESULT_CODE, resultCode)
            putExtra(AudioDubbingForegroundService.EXTRA_RESULT_DATA, data)
            if (startedReceiver != null) {
                putExtra(AudioDubbingForegroundService.EXTRA_STARTED_RECEIVER, startedReceiver)
            }
        }
    }

    fun buildStopServiceIntent(context: Context): Intent {
        return Intent(context, AudioDubbingForegroundService::class.java).apply {
            action = AudioDubbingForegroundService.ACTION_STOP
        }
    }

    fun stopDubbingServiceSafely(context: Context) {
        runCatching {
            context.startService(buildStopServiceIntent(context))
        }
    }

    fun buildSettingsRedirectIntent(context: Context): Intent {
        return Intent(context, MainActivity::class.java).apply {
            putExtra(AppConstants.EXTRA_INITIAL_SCREEN, AppConstants.SCREEN_SETTINGS)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
    }

    fun buildOverlayPermissionIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
    }

    fun launchOverlayPermissionSettings(context: Context): Boolean {
        return runCatching {
            context.startActivity(buildOverlayPermissionIntent(context))
            true
        }.getOrDefault(false)
    }
}
