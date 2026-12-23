package com.bloop.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.WindowManager
import com.bloop.core.system.AlarmReceiver
import com.bloop.core.system.BloopSystemRegistry

/**
 * Fallback TYPE_APPLICATION_OVERLAY foreground service used when Accessibility overlay isn't enabled.
 * Provides silent low-priority keep-alive notification with Summon + Drank quick actions.
 */
class OverlayForegroundService : Service() {
    private var controller: OverlayController? = null

    override fun onCreate() {
        super.onCreate()
        activeInstance = this
        createChannel()
        val notif = buildKeepAliveNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
        // Always call startForeground() BEFORE stopping self on Android 12–16!
        val hub = BloopSystemRegistry.ensureInitialized(applicationContext)
        if (BloopAccessibilityService.instance != null) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return
        }
        if (Settings.canDrawOverlays(this)) {
            controller = OverlayController(
                context = this,
                hub = hub,
                windowType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            ).also { it.start() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SUMMON -> BloopSystemRegistry.current?.onSummonToggleRequested?.invoke()
            ACTION_STOP -> stopSelf()
        }
        return START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        val hub = BloopSystemRegistry.ensureInitialized(applicationContext)
        if (hub.repository.store.current.islandEnabled &&
            !com.bloop.core.system.PermissionHelper.isAccessibilityEnabled(applicationContext) &&
            Settings.canDrawOverlays(applicationContext)
        ) {
            val am = getSystemService(Context.ALARM_SERVICE) as? android.app.AlarmManager
            val pi = PendingIntent.getBroadcast(
                applicationContext,
                7199,
                Intent(applicationContext, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_RESTART_OVERLAY),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            runCatching {
                am?.setAndAllowWhileIdle(
                    android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP,
                    android.os.SystemClock.elapsedRealtime() + 1200L,
                    pi
                )
            }
        }
    }

    override fun onDestroy() {
        if (activeInstance === this) activeInstance = null
        controller?.stop()
        controller = null
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        controller?.onConfigurationChanged()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun createChannel() {
        val mgr = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val ch = NotificationChannel(CHANNEL_ID, "Bloop Island Status", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Keeps Bloop responsive in the background"
            setShowBadge(false)
        }
        mgr.createNotificationChannel(ch)
    }

    private fun buildKeepAliveNotification(): Notification {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        val summonPi = PendingIntent.getService(
            this, 1,
            Intent(this, OverlayForegroundService::class.java).setAction(ACTION_SUMMON),
            flags
        )
        val drankPi = PendingIntent.getBroadcast(
            this, 2,
            Intent(this, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_CONFIRM_WATER),
            flags
        )
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bloop_status)
            .setContentTitle("Bloop is resting nearby")
            .setContentText("Tap Summon to bring Bloop onto your screen")
            .setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Summon", summonPi).build())
            .addAction(Notification.Action.Builder(null, "Drank water", drankPi).build())
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "bloop_keep_alive"
        private const val NOTIF_ID = 4201
        const val ACTION_SUMMON = "com.bloop.overlay.SUMMON"
        const val ACTION_STOP = "com.bloop.overlay.STOP"

        @Volatile private var activeInstance: OverlayForegroundService? = null

        fun start(context: Context) {
            if (BloopAccessibilityService.instance != null ||
                com.bloop.core.system.PermissionHelper.isAccessibilityEnabled(context) ||
                !Settings.canDrawOverlays(context)
            ) return
            val i = Intent(context, OverlayForegroundService::class.java)
            runCatching { context.startForegroundService(i) }
        }

        fun stop(context: Context) {
            val inst = activeInstance
            if (inst != null) {
                inst.controller?.stop()
                inst.controller = null
                runCatching { inst.stopForeground(STOP_FOREGROUND_REMOVE) }
                inst.stopSelf()
            } else {
                runCatching { context.stopService(Intent(context, OverlayForegroundService::class.java)) }
            }
        }
    }
}
