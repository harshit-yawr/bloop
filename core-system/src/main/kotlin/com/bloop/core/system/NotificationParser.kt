package com.bloop.core.system

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Icon
import android.os.Build
import android.service.notification.StatusBarNotification
import com.bloop.core.data.BloopSettings

/**
 * Universal notification classifier turning raw StatusBarNotification objects into typed
 * Bloop Super-Deck items (Calls, Alarms, OTPs, Maps Nav, Deliveries/Downloads, Chats, Gmail T1, Alerts).
 */
object NotificationParser {
    private val EMAIL_PACKAGES = setOf(
        "com.google.android.gm",
        "com.microsoft.office.outlook",
        "com.readdle.spark",
        "ch.protonmail.android",
        "com.yahoo.mobile.client.android.mail"
    )

    private val CHAT_PACKAGES = setOf(
        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",
        "org.telegram.plus",
        "com.instagram.android",
        "com.instagram.lite",
        "com.google.android.apps.messaging",
        "com.samsung.android.messaging",
        "com.discord",
        "com.slack",
        "com.snapchat.android",
        "com.facebook.orca"
    )

    private val NAV_PACKAGES = setOf(
        "com.google.android.apps.maps",
        "com.waze"
    )

    private val PROGRESS_HINTS = listOf(
        "zomato", "swiggy", "blinkit", "zepto", "uber", "ola", "rapido",
        "download", "upload", "install", "chrome", "vending"
    )

    // System/persistent hotspot & infrastructure packages to exclude from noisy alert cards
    private val SYSTEM_NOISE_PACKAGES = setOf(
        "android",
        "com.android.systemui",
        "com.android.settings",
        "com.oplus.wirelesssettings",
        "com.coloros.wirelesssettings",
        "com.oplus.safecenter"
    )

    sealed interface ParsedNotification {
        data class Call(val event: CallEvent) : ParsedNotification
        data class Alarm(val event: AlarmEvent) : ParsedNotification
        data class OtpAndExtra(val otp: OtpEvent, val extra: ParsedNotification?) : ParsedNotification
        data class Nav(val event: NavEvent) : ParsedNotification
        data class Progress(val event: ProgressEvent) : ParsedNotification
        data class Chat(val event: ChatThreadEvent) : ParsedNotification
        data class Email(val event: EmailEvent) : ParsedNotification
        data class General(val event: GenericAlertEvent) : ParsedNotification
        data class Blocked(val key: String, val packageName: String) : ParsedNotification
    }

    fun parse(
        context: Context,
        sbn: StatusBarNotification,
        settings: BloopSettings,
        nowMs: Long = System.currentTimeMillis(),
        allowSummary: Boolean = false
    ): ParsedNotification? {
        val pkg = sbn.packageName ?: return null
        if (pkg == context.packageName) return null

        val notif = sbn.notification ?: return null
        val extras = notif.extras ?: return null
        // A summary is a fallback only when no child notification was delivered.
        val isSummary = (notif.flags and Notification.FLAG_GROUP_SUMMARY) != 0
        if (isSummary && !allowSummary) return null

        // Never block active phone calls or clock alarms!
        val isCriticalCallOrAlarm = notif.category == Notification.CATEGORY_CALL ||
            notif.category == Notification.CATEGORY_ALARM
        if (!isCriticalCallOrAlarm && pkg in settings.mutedPackages) {
            return ParsedNotification.Blocked(sbn.key, pkg)
        }

        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
            .ifBlank { extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString().orEmpty() }
            .ifBlank { extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString().orEmpty() }
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim().orEmpty()
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.trim().orEmpty()
        val body = bigText.ifEmpty { text }
            .ifBlank { extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.lastOrNull()?.toString().orEmpty() }
            .ifBlank { extractMessagingLines(notif, title, "", nowMs).lastOrNull()?.text.orEmpty() }
            .ifBlank { notif.tickerText?.toString().orEmpty() }
        if (title.isEmpty() && body.isEmpty()) return null

        // Check user-defined blocked keywords (case-insensitive substring match)
        if (!isCriticalCallOrAlarm && settings.blockedKeywords.isNotEmpty()) {
            val haystack = "$title $body $subText".lowercase()
            if (settings.blockedKeywords.any { kw -> kw.isNotBlank() && haystack.contains(kw.trim().lowercase()) }) {
                return ParsedNotification.Blocked(sbn.key, pkg)
            }
        }

        val appLabel = resolveAppLabel(context, pkg)
        val actions = extractActions(notif)
        val key = sbn.key
        val isOngoing = (notif.flags and Notification.FLAG_ONGOING_EVENT) != 0 || !sbn.isClearable
        val isLocked = pkg in settings.lockedContentPackages ||
            notif.visibility == Notification.VISIBILITY_SECRET ||
            looksLockedText(title, body)

        // 1. Calls / VoIP
        if (notif.category == Notification.CATEGORY_CALL) {
            val answer = actions.firstOrNull {
                it.label.contains("answer", true) || it.label.contains("accept", true)
            }
            val decline = actions.firstOrNull {
                it.label.contains("decline", true) || it.label.contains("hang", true) ||
                    it.label.contains("end", true) || it.label.contains("reject", true)
            }
            return ParsedNotification.Call(
                CallEvent(
                    key = key,
                    packageName = pkg,
                    caller = title.ifEmpty { appLabel },
                    subtitle = body.ifEmpty { if (answer != null) "Incoming call" else "Active call" },
                    isIncoming = answer != null,
                    startedAtMs = if (sbn.postTime > 0) sbn.postTime else nowMs,
                    contentIntent = notif.contentIntent,
                    answerAction = answer,
                    declineAction = decline,
                    avatar = extractLargeBitmap(context, notif)
                )
            )
        }

        // 2. Active Clock Alarms
        if (notif.category == Notification.CATEGORY_ALARM) {
            val snooze = actions.firstOrNull { it.label.contains("snooze", true) }
            val dismiss = actions.firstOrNull { it.label.contains("dismiss", true) || it.label.contains("stop", true) }
            return ParsedNotification.Alarm(
                AlarmEvent(key, title.ifEmpty { "Alarm" }, snooze, dismiss, notif.contentIntent)
            )
        }

        // 3. Google Maps / Turn-by-turn navigation
        if (pkg in NAV_PACKAGES && (notif.flags and Notification.FLAG_ONGOING_EVENT) != 0) {
            return ParsedNotification.Nav(
                NavEvent(
                    key = key,
                    distanceText = title.take(28),
                    instruction = body.ifEmpty { subText }.take(72),
                    contentIntent = notif.contentIntent,
                    timestampMs = nowMs
                )
            )
        }

        // 4. OTP detection (runs across SMS, WhatsApp, Gmail, banking notifications)
        val otpEvent = if (settings.otpCatcherEnabled) {
            OtpDetector.extract(title, body)?.let { code ->
                OtpEvent(
                    key = "otp:$key",
                    code = code,
                    sourceApp = appLabel,
                    detectedAtMs = nowMs,
                    expiresAtMs = nowMs + settings.otpAutoClearSeconds * 1000L
                )
            }
        } else null

        // 5. Gmail Tier 1 / Email notifications
        val parsedContent: ParsedNotification? = when {
            pkg in EMAIL_PACKAGES && settings.gmail.tier1Enabled -> {
                val isVip = settings.gmail.vipSenders.any { vip ->
                    vip.isNotBlank() && (title.contains(vip, true) || subText.contains(vip, true))
                }
                val looksNewsletter = body.contains("unsubscribe", true) ||
                    subText.contains("promotions", true)
                if (settings.gmail.muteNewsletters && looksNewsletter && !isVip) null
                else {
                    ParsedNotification.Email(
                        EmailEvent(
                            key = key,
                            packageName = pkg,
                            sender = if (isLocked) appLabel else title.ifEmpty { subText.ifEmpty { appLabel } },
                            subject = if (isLocked) "New notification" else if (bigText.isNotEmpty() && text.isNotEmpty() && text != bigText) text else subText.ifEmpty { "New email" },
                            snippet = if (isLocked) "Open app to view" else body.take(160),
                            timestampMs = sbn.postTime.takeIf { it > 0 } ?: nowMs,
                            isVip = isVip,
                            contentIntent = notif.contentIntent,
                            archiveAction = if (isLocked) null else actions.firstOrNull { it.label.contains("archive", true) },
                            deleteAction = if (isLocked) null else actions.firstOrNull { it.label.contains("delete", true) || it.label.contains("trash", true) },
                            markReadAction = if (isLocked) null else actions.firstOrNull { it.label.contains("read", true) },
                            replyAction = if (isLocked) null else actions.firstOrNull { it.remoteInput != null || it.label.contains("reply", true) },
                            isLockedContent = isLocked
                        )
                    )
                }
            }

            // 6. Chat / MessagingStyle threads (avoid classifying promo/account alerts from chat apps as chats!)
            notif.category == Notification.CATEGORY_MESSAGE ||
                actions.any { it.remoteInput != null } ||
                extras.containsKey(Notification.EXTRA_MESSAGES) ||
                (pkg in CHAT_PACKAGES && (
                    extras.containsKey(Notification.EXTRA_CONVERSATION_TITLE) ||
                    notif.channelId.orEmpty().contains("direct", ignoreCase = true) ||
                    notif.channelId.orEmpty().contains("message", ignoreCase = true)
                )) -> {
                val lines = if (isLocked) emptyList() else extractMessagingLines(notif, title, body, nowMs)
                val convTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.trim()
                val isGroup = !isLocked && (extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false) || !convTitle.isNullOrEmpty())
                val reply = if (isLocked) null else actions.firstOrNull { it.remoteInput != null }
                val markRead = if (isLocked) null else actions.firstOrNull { it.label.contains("read", true) }
                ParsedNotification.Chat(
                    ChatThreadEvent(
                        key = key,
                        packageName = pkg,
                        appLabel = appLabel,
                        title = if (isLocked) appLabel else (convTitle?.takeIf { it.isNotEmpty() } ?: title.ifEmpty { appLabel }),
                        isGroup = isGroup,
                        latestText = if (isLocked) "New notification" else (lines.lastOrNull()?.text ?: body),
                        lines = lines,
                        timestampMs = sbn.postTime.takeIf { it > 0 } ?: nowMs,
                        contentIntent = notif.contentIntent,
                        replyAction = reply,
                        markReadAction = markRead,
                        avatar = if (isLocked) null else extractLargeBitmap(context, notif),
                        isLockedContent = isLocked
                    )
                )
            }

            // 7. Live deliveries / rides / downloads with progress bar
            hasProgress(extras, pkg) -> {
                val max = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 100).coerceAtLeast(1)
                val prog = extras.getInt(Notification.EXTRA_PROGRESS, 0).coerceIn(0, max)
                val indet = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)
                ParsedNotification.Progress(
                    ProgressEvent(
                        key = key,
                        packageName = pkg,
                        title = title.ifEmpty { appLabel },
                        subtitle = body.take(80),
                        progress = prog,
                        max = max,
                        indeterminate = indet,
                        etaText = subText.take(24),
                        contentIntent = notif.contentIntent,
                        timestampMs = nowMs
                    )
                )
            }

            // 8. General alerts — skip media style, ongoing persistent bars (hotspot, VPN, etc.), and system noise!
            notif.extras.containsKey(Notification.EXTRA_MEDIA_SESSION) -> null
            isOngoing || pkg in SYSTEM_NOISE_PACKAGES || isHotspotLike(title, body) -> null
            else -> ParsedNotification.General(
                GenericAlertEvent(
                    key = key,
                    packageName = pkg,
                    appLabel = appLabel,
                    title = if (isLocked) appLabel else title.ifEmpty { appLabel },
                    text = if (isLocked) "New notification" else body.take(140),
                    timestampMs = sbn.postTime.takeIf { it > 0 } ?: nowMs,
                    contentIntent = notif.contentIntent,
                    dismissable = sbn.isClearable,
                    isLockedContent = isLocked
                )
            )
        }

        // Don't extract OTP codes from locked apps/chats
        return if (otpEvent != null && !isLocked) {
            ParsedNotification.OtpAndExtra(otpEvent, parsedContent)
        } else {
            parsedContent
        }
    }

    private fun looksLockedText(title: String, body: String): Boolean {
        val combined = "$title $body".lowercase()
        return "locked chat" in combined ||
            "contents hidden" in combined ||
            "content hidden" in combined ||
            "sensitive notification" in combined
    }

    private fun isHotspotLike(title: String, body: String): Boolean {
        val combined = "$title $body".lowercase()
        return "hotspot" in combined || "tether" in combined || "devices are connected" in combined || "device is connected" in combined
    }

    private fun hasProgress(extras: android.os.Bundle, pkg: String): Boolean {
        val max = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val indet = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)
        if (max > 0 || indet) return true
        val lower = pkg.lowercase()
        return PROGRESS_HINTS.any { it in lower } && max > 0
    }

    private fun extractActions(notif: Notification): List<NotificationActionRef> {
        val raw = notif.actions ?: return emptyList()
        return raw.mapNotNull { act ->
            val pi = act.actionIntent ?: return@mapNotNull null
            val label = act.title?.toString()?.trim().orEmpty()
            val remote = act.remoteInputs?.firstOrNull { it.allowFreeFormInput }
                ?: act.remoteInputs?.firstOrNull()
            NotificationActionRef(label, pi, remote)
        }
    }

    @Suppress("DEPRECATION")
    private fun extractMessagingLines(
        notif: Notification,
        fallbackTitle: String,
        fallbackBody: String,
        nowMs: Long
    ): List<ChatMessageLine> {
        val extras = notif.extras ?: return emptyList()
        val bundles = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            extras.getParcelableArray(Notification.EXTRA_MESSAGES, android.os.Bundle::class.java)
        } else {
            extras.getParcelableArray(Notification.EXTRA_MESSAGES)?.filterIsInstance<android.os.Bundle>()?.toTypedArray()
        }
        if (bundles.isNullOrEmpty()) {
            return if (fallbackBody.isEmpty()) emptyList()
            else listOf(ChatMessageLine(fallbackTitle, fallbackBody, nowMs))
        }
        return bundles.takeLast(4).mapNotNull { b ->
            val msgText = b.getCharSequence("text")?.toString()?.trim().orEmpty()
            if (msgText.isEmpty()) return@mapNotNull null
            val sender = b.getCharSequence("sender")?.toString()?.trim().orEmpty().ifEmpty { fallbackTitle }
            val ts = b.getLong("time", nowMs)
            ChatMessageLine(sender, msgText, ts)
        }
    }

    private fun extractLargeBitmap(context: Context, notif: Notification): Bitmap? = runCatching {
        val icon: Icon = notif.getLargeIcon() ?: return null
        val drawable = icon.loadDrawable(context) ?: return null
        if (drawable is BitmapDrawable && drawable.bitmap != null) {
            return Bitmap.createScaledBitmap(drawable.bitmap, 72, 72, true)
        }
        val bmp = Bitmap.createBitmap(72, 72, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        drawable.setBounds(0, 0, 72, 72)
        drawable.draw(c)
        bmp
    }.getOrNull()

    private fun resolveAppLabel(context: Context, pkg: String): String = runCatching {
        val pm = context.packageManager
        val info = pm.getApplicationInfo(pkg, PackageManager.ApplicationInfoFlags.of(0))
        pm.getApplicationLabel(info).toString()
    }.getOrElse {
        runCatching {
            val pm = context.packageManager
            @Suppress("DEPRECATION")
            val info = pm.getApplicationInfo(pkg, 0)
            pm.getApplicationLabel(info).toString()
        }.getOrDefault(pkg.substringAfterLast('.').replaceFirstChar { it.uppercase() })
    }
}
