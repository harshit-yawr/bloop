package com.bloop.core.system

import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification

/**
 * Passive MediaSession anchor ONLY.
 *
 * Android requires a bound NotificationListenerService component to call
 * `MediaSessionManager.getActiveSessions(ComponentName)`. This service NEVER reads,
 * stores, cancels, suppresses, or plays sounds for any notification.
 * Keeping the existing class name preserves an already-granted music-control permission.
 */
class BloopNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        BloopSystemRegistry.ensureInitialized(applicationContext)
        BloopSystemRegistry.mediaBridge?.attachListener(this)
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        BloopSystemRegistry.mediaBridge?.detachListener()
        super.onListenerDisconnected()
        runCatching { requestRebind(ComponentName(this, BloopNotificationListener::class.java)) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        // Intentionally ignored — Bloop does not read or manage notifications.
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        // Intentionally ignored.
    }

    companion object {
        @Volatile var instance: BloopNotificationListener? = null
            private set

        fun sendPendingIntent(context: Context, pi: PendingIntent?): Boolean {
            pi ?: return false
            return runCatching {
                if (Build.VERSION.SDK_INT >= 36) {
                    val opts = ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS
                        ).toBundle()
                    pi.send(context, 0, null, null, null, null, opts)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    @Suppress("DEPRECATION")
                    val opts = ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                        ).toBundle()
                    pi.send(context, 0, null, null, null, null, opts)
                } else {
                    pi.send()
                }
                true
            }.getOrDefault(false)
        }
    }
}
