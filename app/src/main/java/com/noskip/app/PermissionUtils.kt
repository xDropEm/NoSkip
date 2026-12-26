package com.noskip.app

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import androidx.core.content.ContextCompat

data class PermissionCheck(
    val calendar: Boolean,
    val camera: Boolean,
    val notifications: Boolean,
    val exactAlarms: Boolean,
    val fullScreenIntent: Boolean,
    val overlay: Boolean,
    val accessibility: Boolean,
    val batteryOptimization: Boolean
) {
    val allGranted: Boolean
        get() = calendar && camera && notifications && exactAlarms &&
            fullScreenIntent && overlay && accessibility && batteryOptimization

    val grantedCount: Int
        get() = listOf(
            calendar, camera, notifications, exactAlarms,
            fullScreenIntent, overlay, accessibility, batteryOptimization
        ).count { it }
}

object PermissionUtils {
    private const val TAG = "NoSkipPermissions"

    fun check(context: Context): PermissionCheck {
        val alarmManager = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as PowerManager
        val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

        return PermissionCheck(
            calendar = hasRuntime(context, Manifest.permission.READ_CALENDAR),
            camera = hasRuntime(context, Manifest.permission.CAMERA),
            notifications = Build.VERSION.SDK_INT < 33 ||
                hasRuntime(context, Manifest.permission.POST_NOTIFICATIONS),
            exactAlarms = Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                alarmManager.canScheduleExactAlarms(),
            fullScreenIntent = Build.VERSION.SDK_INT < 34 ||
                notificationManager.canUseFullScreenIntent(),
            overlay = Settings.canDrawOverlays(context),
            accessibility = isAccessibilityServiceEnabled(context),
            batteryOptimization = powerManager.isIgnoringBatteryOptimizations(context.packageName)
        )
    }

    private fun hasRuntime(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val expected = ComponentName(
            context.packageName,
            "com.noskip.app.lock.NoSkipAccessibilityService"
        )
        val enabled = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabled)
        while (splitter.hasNext()) {
            val component = ComponentName.unflattenFromString(splitter.next())
            if (component == expected) return true
        }
        return false
    }

    fun openExactAlarmSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
            Uri.parse("package:${context.packageName}")
        )
        startSafely(context, intent, Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
    }

    fun openFullScreenIntentSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= 34) {
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                Uri.parse("package:${context.packageName}")
            )
            startSafely(context, intent, Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        } else {
            openAppDetails(context)
        }
    }

    fun openOverlaySettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        )
        startSafely(context, intent, Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
    }

    fun openAccessibilitySettings(context: Context) {
        startSafely(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), Settings.ACTION_SETTINGS)
    }

    fun openBatteryOptimizationSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        )
        startSafely(context, intent, Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    }

    fun openAppDetails(context: Context) {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        )
        startSafely(context, intent, null)
    }

    private fun startSafely(context: Context, intent: Intent, fallbackAction: String?) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "Settings activity not found: ${intent.action}", e)
            if (fallbackAction != null) {
                try {
                    val fallback = if (fallbackAction == Settings.ACTION_APPLICATION_DETAILS_SETTINGS) {
                        Intent(
                            fallbackAction,
                            Uri.parse("package:${context.packageName}")
                        )
                    } else {
                        Intent(fallbackAction)
                    }
                    fallback.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(fallback)
                } catch (ignored: ActivityNotFoundException) {
                    Log.w(TAG, "Fallback settings activity not found: $fallbackAction")
                }
            }
        }
    }
}
