package com.bloop.core.system

import android.app.ActivityOptions
import android.app.Notification
import com.bloop.core.data.BloopSettings
import com.bloop.core.data.keepsAndroidCopy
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

    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    private val recentChildren = mutableMapOf<String, Long>()
    private val summaryKeys = mutableMapOf<String, String>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        BloopSystemRegistry.ensureInitialized(applicationContext)
        BloopSystemRegistry.mediaBridge?.attachListener(this)
        refreshActiveNotifications()
    }

    override fun onListenerDisconnected() {
        handler.removeCallbacksAndMessages(null)
        recentChildren.clear()
        summaryKeys.clear()
        if (instance === this) instance = null
        BloopSystemRegistry.mediaBridge?.detachListener()
        super.onListenerDisconnected()
        // Android still checks the user's notification-access grant before rebinding.
        runCatching { requestRebind(android.content.ComponentName(this, BloopNotificationListener::class.java)) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        sbn ?: return
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) {
            // Some apps post only a summary. Wait for a matching child before deciding.
            val group = sbn.groupKey
            handler.postDelayed({
                val active = runCatching { getActiveNotifications(arrayOf(sbn.key)) }.getOrNull()
                    ?.firstOrNull() ?: return@postDelayed
                if (active.postTime != sbn.postTime) return@postDelayed
                if (System.currentTimeMillis() - (recentChildren[group] ?: 0L) < 2000L) return@postDelayed
                if (isMessageSummary(active)) {
                    summaryKeys[group] = active.key
                    receive(active, summary = true)
                }
            }, 350L)
            return
        }
        receive(sbn)
    }

    private fun receive(sbn: StatusBarNotification, summary: Boolean = false) {
        val hub = BloopSystemRegistry.ensureInitialized(applicationContext)
        val settings = hub.repository.store.current
        val parsed = NotificationParser.parse(applicationContext, sbn, settings, allowSummary = summary) ?: return
        val now = System.currentTimeMillis()
        if (!summary && sbn.isGroup) {
            recentChildren.entries.removeIf { now - it.value > 2000L }
            recentChildren[sbn.groupKey] = now
            summaryKeys.remove(sbn.groupKey)?.let { hub.eventBus.removeByKey(it) }
        }
        // Reused thread keys are normal. Suppress only reposts of the acted-on version.
        actedKeys.entries.removeIf { now - it.value > ACTED_COOLDOWN_MS }
        if (sbn.postTime <= (actedKeys[sbn.key] ?: -1L)) return
        actedKeys.remove(sbn.key)
        if (parsed is NotificationParser.ParsedNotification.Blocked) {
            hub.repository.recordNotificationStat("blocked")
            if (settings.cancelBlockedSystemNotifications && sbn.isClearable) {
                runCatching { cancelNotification(sbn.key) }
            }
            return
        }
        hub.deviceMonitor.refreshScreenState()
        dispatchParsed(hub.eventBus, parsed)
        val device = hub.eventBus.state.value.device
        // Decide before writing statistics to disk. Never remove Android delivery while locked.
        val intercept = shouldIntercept(parsed) && shouldKeepInIslandOnly(
            settings, device, sbn.packageName, sbn.isClearable,
            hub.canDisplayNotifications?.invoke() == true, now - sbn.postTime
        )
        if (device.canPreviewNotifications && shouldPlayNotifChime(parsed) && !summary) {
            // An audible Android copy already owns the sound. Never layer a second chime.
            val nativeSound = !intercept && runCatching {
                val rank = Ranking()
                currentRanking.getRanking(sbn.key, rank) && rank.channel?.sound != null &&
                    rank.importance >= android.app.NotificationManager.IMPORTANCE_DEFAULT
            }.getOrDefault(sbn.packageName == "com.whatsapp")
            if (!nativeSound) {
                val result = runCatching { hub.soundAndHaptics.playNotifChime() }.getOrNull()
                if (result == null || result == BloopSoundAndHaptics.ChimeResult.FAILED) {
                    recordFreshStat(hub, parsed)
                    return
                }
            }
        }
        if (intercept && !summary) suppressSystemCopy(sbn.key)
        recordFreshStat(hub, parsed)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        val key = sbn?.key ?: return
        summaryKeys.remove(sbn.groupKey, key)
        // If Bloop itself canceled this system notification to intercept it, keep it alive in Bloop!
        val suppressedAt = suppressedKeys.remove(key)
        if (suppressedAt != null) {
            if (System.currentTimeMillis() - suppressedAt < SUPPRESS_TTL_MS) return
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
        runCatching { cancelNotification(key) }.onFailure { suppressedKeys.remove(key) }
    }

    private fun pruneSuppressed() {
        val cutoff = System.currentTimeMillis() - SUPPRESS_TTL_MS
        suppressedKeys.entries.removeIf { it.value < cutoff }
    }

    private fun refreshActiveNotifications() {
        val hub = BloopSystemRegistry.ensureInitialized(applicationContext)
        val list = runCatching { activeNotifications }.getOrNull() ?: return
        val settings = hub.repository.store.current
        hub.deviceMonitor.refreshScreenState()
        // Rebuild the inbox without cancelling notifications or chiming on reconnect.
        val groups = list.filter { it.isGroup && it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0 }
            .mapTo(mutableSetOf()) { it.groupKey }
        list.forEach { sbn ->
            val summary = sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0
            if (summary && (sbn.groupKey in groups || !isMessageSummary(sbn))) return@forEach
            if (summary) summaryKeys[sbn.groupKey] = sbn.key
            val parsed = NotificationParser.parse(applicationContext, sbn, settings, allowSummary = summary) ?: return@forEach
            if (parsed is NotificationParser.ParsedNotification.Blocked) {
                if (settings.cancelBlockedSystemNotifications && sbn.isClearable) {
                    runCatching { cancelNotification(sbn.key) }
                }
                return@forEach
            }
            dispatchParsed(hub.eventBus, parsed)
        }
    }

    private fun isMessageSummary(sbn: StatusBarNotification): Boolean =
        sbn.notification.category == Notification.CATEGORY_MESSAGE ||
            sbn.notification.extras.containsKey(Notification.EXTRA_MESSAGES) ||
            sbn.notification.extras.containsKey(Notification.EXTRA_TEXT_LINES) ||
            sbn.notification.channelId.orEmpty().contains("direct", true)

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

internal fun shouldKeepInIslandOnly(
    settings: BloopSettings, device: DeviceStatus, packageName: String,
    clearable: Boolean, overlayReady: Boolean, ageMs: Long
): Boolean = !settings.keepsAndroidCopy(packageName) &&
    clearable && overlayReady && device.canPreviewNotifications && settings.islandEnabled &&
    ageMs in -1000L..10000L && device.foregroundPackage !in settings.privacyBlocklistPackages
