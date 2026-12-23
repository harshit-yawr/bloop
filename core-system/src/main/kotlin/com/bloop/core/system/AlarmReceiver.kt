package com.bloop.core.system

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.service.notification.NotificationListenerService

/**
 * Handles periodic water checks, focus timer checks, overlay restart after Recents swipe,
 * and boot-completed recovery.
 */
class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        val ctx = context?.applicationContext ?: return
        val hub = BloopSystemRegistry.ensureInitialized(ctx)
        when (intent?.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                hub.timerEngine.restoreIfActive()
                hub.refreshContext()
                if (PermissionHelper.isNotificationListenerEnabled(ctx)) {
                    runCatching {
                        NotificationListenerService.requestRebind(
                            ComponentName(ctx, BloopNotificationListener::class.java)
                        )
                    }
                }
                tryRestartOverlayFallback(ctx, hub)
            }
            ACTION_RESTART_OVERLAY -> {
                tryRestartOverlayFallback(ctx, hub)
            }
            ACTION_CHECK_WATER -> {
                hub.timerEngine.evaluateWaterDue()
            }
            ACTION_CONFIRM_WATER -> {
                hub.timerEngine.confirmWater()
            }
        }
    }

    private fun tryRestartOverlayFallback(ctx: Context, hub: BloopSystemHub) {
        if (!hub.repository.store.current.islandEnabled) return
        if (PermissionHelper.isAccessibilityEnabled(ctx)) return
        if (!Settings.canDrawOverlays(ctx)) return
        val serviceIntent = Intent().setClassName(ctx.packageName, "com.bloop.overlay.OverlayForegroundService")
        runCatching { ctx.startForegroundService(serviceIntent) }
    }

    companion object {
        const val ACTION_CHECK_WATER = "com.bloop.action.CHECK_WATER"
        const val ACTION_CONFIRM_WATER = "com.bloop.action.CONFIRM_WATER"
        const val ACTION_RESTART_OVERLAY = "com.bloop.action.RESTART_OVERLAY"
    }
}
