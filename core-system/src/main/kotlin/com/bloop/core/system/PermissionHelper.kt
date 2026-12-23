package com.bloop.core.system

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat

data class PermissionSnapshot(
    val notificationListener: Boolean,
    val accessibilityOverlay: Boolean,
    val drawOverApps: Boolean,
    val calendarRead: Boolean,
    val postNotifications: Boolean,
    val writeSettings: Boolean,
    val batteryUnrestricted: Boolean
) {
    val canShowIsland: Boolean get() = accessibilityOverlay || drawOverApps
    val coreReadyCount: Int
        get() = listOf(notificationListener, canShowIsland, postNotifications).count { it }
}

/**
 * Checks every Bloop permission safely and builds deep-link settings intents,
 * including OEM auto-start hints for Xiaomi/HyperOS, Samsung, OnePlus/Realme, and Vivo.
 */
object PermissionHelper {
    fun snapshot(context: Context): PermissionSnapshot = PermissionSnapshot(
        notificationListener = isNotificationListenerEnabled(context),
        accessibilityOverlay = isAccessibilityEnabled(context),
        drawOverApps = Settings.canDrawOverlays(context),
        calendarRead = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED,
        postNotifications = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
        writeSettings = Settings.System.canWrite(context),
        batteryUnrestricted = runCatching {
            (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
                .isIgnoringBatteryOptimizations(context.packageName)
        }.getOrDefault(false)
    )

    fun isNotificationListenerEnabled(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun isAccessibilityEnabled(context: Context): Boolean = runCatching {
        val enabled = Settings.Secure.getString(
            context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        enabled.contains(context.packageName, ignoreCase = true)
    }.getOrDefault(false)

    fun openNotificationListenerSettings(context: Context) {
        startSafe(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
    }

    fun openAccessibilitySettings(context: Context) {
        startSafe(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    fun openOverlaySettings(context: Context) {
        startSafe(
            context,
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}"))
        )
    }

    fun openBatteryOptimizationSettings(context: Context) {
        val direct = Intent(
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Uri.parse("package:${context.packageName}")
        )
        if (!startSafe(context, direct)) {
            startSafe(context, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }
    }

    fun openAppDetails(context: Context) {
        startSafe(
            context,
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
        )
    }

    fun oemBrandHint(): Pair<String, String> {
        val m = Build.MANUFACTURER.lowercase()
        return when {
            "xiaomi" in m || "redmi" in m || "poco" in m ->
                "Xiaomi / HyperOS" to "Enable Autostart, set Battery Saver to 'No restrictions', and lock Bloop in Recents."
            "oneplus" in m || "oppo" in m || "realme" in m ->
                "ColorOS / OxygenOS" to "Allow Background Activity + Auto-launch, and lock Bloop in Recents."
            "vivo" in m || "iqoo" in m ->
                "Vivo / FuntouchOS" to "Enable High Background Power Consumption and Autostart for Bloop."
            "samsung" in m ->
                "Samsung One UI" to "Set Battery to 'Unrestricted' and exclude Bloop from Sleeping Apps."
            else ->
                "Android (${Build.MANUFACTURER})" to "Disable battery optimization so Bloop stays alive around your cutout."
        }
    }

    fun openOemAutoStartBestEffort(context: Context) {
        val candidates = listOf(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
            ComponentName("com.samsung.android.lool", "com.samsung.android.sm.ui.battery.BatteryActivity")
        )
        for (cn in candidates) {
            if (startSafe(context, Intent().setComponent(cn))) return
        }
        openAppDetails(context)
    }

    private fun startSafe(context: Context, intent: Intent): Boolean = runCatching {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}
