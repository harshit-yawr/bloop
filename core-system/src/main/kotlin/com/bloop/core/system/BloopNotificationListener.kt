package com.bloop.core.system

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.ConcurrentHashMap

/**
 * On-device NotificationListenerService feeding Bloop's Super-Deck (Chats, Gmail T1, Calls, OTP,
 * Deliveries, Maps, Alarms). When interceptSystemNotifications is enabled, clearable chats,
 * emails, OTPs and alerts are pulled out of the system shade into Bloop while staying alive
 * in RAM until the user reads, replies, or dismisses them.
 */
class BloopNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        BloopSystemRegistry.ensureInitialized(applicationContext)
        BloopSystemRegistry.mediaBridge?.attachListener(this)
        refreshActiveNotifications()
    }

    override fun onListenerDisconnected() {
        if (instance === this) instance = null
        BloopSystemRegistry.mediaBridge?.detachListener()
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        val hub = BloopSystemRegistry.ensureInitialized(applicationContext)
        val settings = hub.repository.store.current

        // If a package has intercepted notifications, also clear its ghost group summary banner.
        val notif = sbn.notification
        val isSummary = notif != null && (notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        if (isSummary && settings.interceptSystemNotifications && sbn.packageName in interceptedPackages) {
            suppressSystemCopy(sbn.key)
            return
        }

        val parsed = NotificationParser.parse(applicationContext, sbn, settings) ?: return
        // Ignore stale echo updates right after user replied/read/dismissed this notification from Bloop!
        val actedAt = actedKeys[sbn.key]
        if (actedAt != null) {
            if (System.currentTimeMillis() - actedAt < ACTED_COOLDOWN_MS) return
            actedKeys.remove(sbn.key)
        }
        if (parsed is NotificationParser.ParsedNotification.Blocked) {
            hub.repository.recordNotificationStat("blocked")
            if (settings.cancelBlockedSystemNotifications && sbn.isClearable) {
                runCatching { cancelNotification(sbn.key) }
            }
            return
        }
        dispatchParsed(hub.eventBus, parsed)
        recordFreshStat(hub, parsed)

        // Play Bloop's soft 2-note pixel notification chime for fresh arrivals (never calls/alarms/progress!)
        if (shouldPlayNotifChime(parsed)) {
            hub.soundAndHaptics.playNotifChime()
        }

        if (settings.interceptSystemNotifications && sbn.isClearable && shouldIntercept(parsed)) {
            interceptedPackages.add(sbn.packageName)
            suppressSystemCopy(sbn.key)
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val key = sbn?.key ?: return
        // If Bloop itself canceled this system notification to intercept it, keep it alive in Bloop!
        val suppressedAt = suppressedKeys[key]
        if (suppressedAt != null) {
            if (System.currentTimeMillis() - suppressedAt < SUPPRESS_TTL_MS) return
            suppressedKeys.remove(key)
        }
        BloopSystemRegistry.eventBus?.removeByKey(key)
    }

    private fun shouldPlayNotifChime(parsed: NotificationParser.ParsedNotification): Boolean = when (parsed) {
        is NotificationParser.ParsedNotification.Chat,
        is NotificationParser.ParsedNotification.Email,
        is NotificationParser.ParsedNotification.General,
        is NotificationParser.ParsedNotification.OtpAndExtra -> true
        is NotificationParser.ParsedNotification.Call,
        is NotificationParser.ParsedNotification.Alarm,
        is NotificationParser.ParsedNotification.Nav,
        is NotificationParser.ParsedNotification.Progress,
        is NotificationParser.ParsedNotification.Blocked -> false
    }

    private fun recordFreshStat(hub: BloopSystemHub, parsed: NotificationParser.ParsedNotification) {
        when (parsed) {
            is NotificationParser.ParsedNotification.Chat -> hub.repository.recordNotificationStat("chats")
            is NotificationParser.ParsedNotification.Email -> hub.repository.recordNotificationStat("emails")
            is NotificationParser.ParsedNotification.General -> hub.repository.recordNotificationStat("alerts")
            is NotificationParser.ParsedNotification.OtpAndExtra -> {
                hub.repository.recordNotificationStat("otps")
                parsed.extra?.let { recordFreshStat(hub, it) }
            }
            is NotificationParser.ParsedNotification.Blocked -> hub.repository.recordNotificationStat("blocked")
            else -> Unit
        }
    }

    private fun shouldIntercept(parsed: NotificationParser.ParsedNotification): Boolean = when (parsed) {
        is NotificationParser.ParsedNotification.Call,
        is NotificationParser.ParsedNotification.Alarm,
        is NotificationParser.ParsedNotification.Nav,
        is NotificationParser.ParsedNotification.Progress,
        is NotificationParser.ParsedNotification.Blocked -> false
        is NotificationParser.ParsedNotification.Chat,
        is NotificationParser.ParsedNotification.Email,
        is NotificationParser.ParsedNotification.General,
        is NotificationParser.ParsedNotification.OtpAndExtra -> true
    }

    private fun suppressSystemCopy(key: String) {
        pruneSuppressed()
        suppressedKeys[key] = System.currentTimeMillis()
        runCatching { cancelNotification(key) }
    }

    private fun pruneSuppressed() {
        val cutoff = System.currentTimeMillis() - SUPPRESS_TTL_MS
        suppressedKeys.entries.removeIf { it.value < cutoff }
    }

    private fun refreshActiveNotifications() {
        val hub = BloopSystemRegistry.ensureInitialized(applicationContext)
        val list = runCatching { activeNotifications }.getOrNull() ?: return
        val settings = hub.repository.store.current
        // Pass 1: parse & intercept real child notifications
        list.forEach { sbn ->
            val parsed = NotificationParser.parse(applicationContext, sbn, settings) ?: return@forEach
            if (parsed is NotificationParser.ParsedNotification.Blocked) {
                if (settings.cancelBlockedSystemNotifications && sbn.isClearable) {
                    runCatching { cancelNotification(sbn.key) }
                }
                return@forEach
            }
            dispatchParsed(hub.eventBus, parsed)
            if (settings.interceptSystemNotifications && sbn.isClearable && shouldIntercept(parsed)) {
                interceptedPackages.add(sbn.packageName)
                suppressSystemCopy(sbn.key)
            }
        }
        // Pass 2: clear orphaned GROUP_SUMMARY icons for packages we intercepted
        if (settings.interceptSystemNotifications) {
            list.forEach { sbn ->
                val isSummary = sbn.notification != null && (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0
                if (isSummary && sbn.isClearable && sbn.packageName in interceptedPackages) {
                    suppressSystemCopy(sbn.key)
                }
            }
        }
    }

    private fun dispatchParsed(bus: IslandEventBus, parsed: NotificationParser.ParsedNotification) {
        when (parsed) {
            is NotificationParser.ParsedNotification.Call -> bus.setCall(parsed.event)
            is NotificationParser.ParsedNotification.Alarm -> bus.setAlarm(parsed.event)
            is NotificationParser.ParsedNotification.Nav -> bus.setNav(parsed.event)
            is NotificationParser.ParsedNotification.Progress -> bus.setProgress(parsed.event)
            is NotificationParser.ParsedNotification.Chat -> bus.upsertChat(parsed.event)
            is NotificationParser.ParsedNotification.Email -> bus.upsertEmail(parsed.event)
            is NotificationParser.ParsedNotification.General -> bus.upsertAlert(parsed.event)
            is NotificationParser.ParsedNotification.OtpAndExtra -> {
                bus.setOtp(parsed.otp)
                parsed.extra?.let { dispatchParsed(bus, it) }
            }
            is NotificationParser.ParsedNotification.Blocked -> Unit
        }
    }

    companion object {
        private const val SUPPRESS_TTL_MS = 30 * 60_000L
        private const val ACTED_COOLDOWN_MS = 12_000L
        private val suppressedKeys = ConcurrentHashMap<String, Long>()
        private val actedKeys = ConcurrentHashMap<String, Long>()
        private val interceptedPackages = ConcurrentHashMap.newKeySet<String>()

        @Volatile var instance: BloopNotificationListener? = null
            private set

        fun dismissNotification(key: String) {
            suppressedKeys.remove(key)
            actedKeys[key] = System.currentTimeMillis()
            runCatching { instance?.cancelNotification(key) }
            BloopSystemRegistry.eventBus?.removeByKey(key)
        }

        fun clearAfterAction(key: String) {
            suppressedKeys.remove(key)
            actedKeys[key] = System.currentTimeMillis()
            runCatching { instance?.cancelNotification(key) }
            BloopSystemRegistry.eventBus?.removeByKey(key)
        }

        fun clearSeenForPackage(packageName: String) {
            runCatching {
                val active = instance?.activeNotifications ?: return@runCatching
                active.forEach { sbn ->
                    if (sbn.packageName == packageName && sbn.isClearable &&
                        sbn.notification?.category != Notification.CATEGORY_CALL &&
                        sbn.notification?.category != Notification.CATEGORY_ALARM
                    ) {
                        suppressedKeys.remove(sbn.key)
                    }
                }
            }
            BloopSystemRegistry.eventBus?.clearSeenForPackage(packageName)
        }

        fun sendAction(context: Context, action: NotificationActionRef?): Boolean {
            val pi = action?.intent ?: return false
            return sendPendingIntent(context, pi)
        }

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

        fun sendInlineReply(context: Context, action: NotificationActionRef?, replyText: String): Boolean {
            val clean = replyText.trim()
            val remote = action?.remoteInput ?: return false
            val pi = action.intent
            if (clean.isEmpty()) return false
            return runCatching {
                val fillIn = Intent()
                val bundle = Bundle().apply { putCharSequence(remote.resultKey, clean) }
                RemoteInput.addResultsToIntent(arrayOf(remote), fillIn, bundle)
                pi.send(context, 0, fillIn)
                true
            }.getOrDefault(false)
        }
    }
}
