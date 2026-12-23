package com.bloop.core.system

import android.app.PendingIntent
import android.app.RemoteInput
import android.graphics.Bitmap
import android.media.session.MediaController
import com.bloop.core.design.SkyPhase
import com.bloop.core.design.Season
import com.bloop.core.design.WeatherCondition

import com.bloop.core.data.IslandActivity
import com.bloop.core.data.PriorityRules

data class NotificationActionRef(
    val label: String,
    val intent: PendingIntent,
    val remoteInput: RemoteInput? = null
)

data class ChatMessageLine(
    val sender: String,
    val text: String,
    val timestampMs: Long
)

data class ChatThreadEvent(
    val key: String,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val isGroup: Boolean,
    val latestText: String,
    val lines: List<ChatMessageLine>,
    val timestampMs: Long,
    val contentIntent: PendingIntent?,
    val replyAction: NotificationActionRef?,
    val markReadAction: NotificationActionRef?,
    val avatar: Bitmap? = null,
    val isLockedContent: Boolean = false
)

data class EmailEvent(
    val key: String,
    val packageName: String,
    val sender: String,
    val subject: String,
    val snippet: String,
    val timestampMs: Long,
    val isVip: Boolean,
    val contentIntent: PendingIntent?,
    val archiveAction: NotificationActionRef?,
    val deleteAction: NotificationActionRef?,
    val markReadAction: NotificationActionRef?,
    val replyAction: NotificationActionRef?,
    val isLockedContent: Boolean = false
)

data class OtpEvent(
    val key: String,
    val code: String,
    val sourceApp: String,
    val detectedAtMs: Long,
    val expiresAtMs: Long
)

data class CallEvent(
    val key: String,
    val packageName: String,
    val caller: String,
    val subtitle: String,
    val isIncoming: Boolean,
    val startedAtMs: Long,
    val contentIntent: PendingIntent?,
    val answerAction: NotificationActionRef?,
    val declineAction: NotificationActionRef?,
    val avatar: Bitmap? = null
)

data class ProgressEvent(
    val key: String,
    val packageName: String,
    val title: String,
    val subtitle: String,
    val progress: Int,
    val max: Int,
    val indeterminate: Boolean,
    val etaText: String,
    val contentIntent: PendingIntent?,
    val timestampMs: Long
)

data class NavEvent(
    val key: String,
    val distanceText: String,
    val instruction: String,
    val contentIntent: PendingIntent?,
    val timestampMs: Long
)

data class AlarmEvent(
    val key: String,
    val title: String,
    val snoozeAction: NotificationActionRef?,
    val dismissAction: NotificationActionRef?,
    val contentIntent: PendingIntent?
)

data class GenericAlertEvent(
    val key: String,
    val packageName: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val timestampMs: Long,
    val contentIntent: PendingIntent?,
    val dismissable: Boolean = true,
    val isLockedContent: Boolean = false
)

data class MediaSnapshot(
    val sessionTag: String,
    val packageName: String,
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val sampledAtMs: Long,
    val canSeek: Boolean,
    val accentColor: Int,
    val albumArt: Bitmap?,
    val controller: MediaController?
) {
    fun estimatedPositionMs(nowMs: Long = System.currentTimeMillis()): Long {
        if (!isPlaying) return positionMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
        val elapsed = (nowMs - sampledAtMs).coerceAtLeast(0L)
        return (positionMs + elapsed).let { if (durationMs > 0) it.coerceAtMost(durationMs) else it }
    }
}

data class CalendarBlock(
    val id: Long,
    val title: String,
    val startMs: Long,
    val endMs: Long,
    val location: String,
    val colorArgb: Int,
    val allDay: Boolean
)

data class DeviceStatus(
    val batteryPercent: Int = 80,
    val isCharging: Boolean = false,
    val isFastCharging: Boolean = false,
    val temperatureC: Float = 0f,
    val powerSaveMode: Boolean = false,
    val lastChargeBurstMs: Long = 0L,
    val bluetoothBannerText: String? = null,
    val bluetoothBannerUntilMs: Long = 0L,
    val isScreenOn: Boolean = true,
    val isLocked: Boolean = false,
    val torchOn: Boolean = false,
    val ringerMode: Int = 2, // AudioManager.RINGER_MODE_NORMAL
    val volumePercent: Int = 60,
    val brightnessPercent: Int = 50,
    val rotationLocked: Boolean = false,
    val foregroundPackage: String = ""
)

data class FocusTimerSnapshot(
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val isStopwatch: Boolean = false,
    val label: String = "Focus",
    val remainingSeconds: Int = 0,
    val elapsedSeconds: Int = 0,
    val totalSeconds: Int = 0,
    val startedAtMs: Long = 0L
) {
    val progress01: Float
        get() = when {
            isStopwatch -> ((elapsedSeconds % 60) / 60f).coerceIn(0f, 1f)
            totalSeconds <= 0 -> 0f
            else -> (1f - remainingSeconds.toFloat() / totalSeconds).coerceIn(0f, 1f)
        }

    fun formatted(): String {
        val sec = (if (isStopwatch) elapsedSeconds else remainingSeconds).coerceAtLeast(0)
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }

    fun compactFormatted(): String {
        val sec = (if (isStopwatch) elapsedSeconds else remainingSeconds).coerceAtLeast(0)
        val h = sec / 3600
        val m = (sec % 3600) / 60
        val s = sec % 60
        return if (h > 0) "%dh%02d".format(h, m) else "%02d:%02d".format(m, s)
    }
}

enum class BreathingPhase(val label: String, val durationSec: Int) {
    INHALE("Breathe in", 4),
    HOLD("Hold gently", 4),
    EXHALE("Breathe out", 4)
}

data class BreathingSnapshot(
    val active: Boolean = false,
    val phase: BreathingPhase = BreathingPhase.INHALE,
    val cycleIndex: Int = 0,
    val totalCycles: Int = 5,
    val phaseProgress01: Float = 0f
)

data class SkySnapshot(
    val phase: SkyPhase = SkyPhase.DAY,
    val season: Season = Season.WINTER,
    val weather: WeatherCondition = WeatherCondition.CLEAR,
    val temperatureC: Int? = null,
    val cityLabel: String = "",
    val isLiveWeather: Boolean = false
)

/** Top-level immutable summary rendered by the collapsed island pill at zero allocations. */
sealed interface IslandHeadline {
    data object Idle : IslandHeadline
    data class Call(val event: CallEvent) : IslandHeadline
    data class Alarm(val event: AlarmEvent) : IslandHeadline
    data class Otp(val event: OtpEvent) : IslandHeadline
    data class Nav(val event: NavEvent) : IslandHeadline
    data class Progress(val event: ProgressEvent) : IslandHeadline
    data class Chat(val event: ChatThreadEvent) : IslandHeadline
    data class UpcomingEvent(val block: CalendarBlock, val minutesUntil: Int) : IslandHeadline
    data class Focus(val timer: FocusTimerSnapshot) : IslandHeadline
    data class Email(val event: EmailEvent) : IslandHeadline
    data class Charging(val percent: Int) : IslandHeadline
    data class Bluetooth(val text: String) : IslandHeadline
    data object WaterDue : IslandHeadline
    data class Media(val snapshot: MediaSnapshot) : IslandHeadline
    data class General(val event: GenericAlertEvent) : IslandHeadline
}

/** The phone owns alerts on the lock screen. Bloop only mirrors them after unlock. */
val DeviceStatus.canPreviewNotifications: Boolean get() = isScreenOn && !isLocked

data class IslandState(
    val priority: PriorityRules = PriorityRules(),
    val headline: IslandHeadline = IslandHeadline.Idle,
    val activeCall: CallEvent? = null,
    val activeAlarm: AlarmEvent? = null,
    val activeOtp: OtpEvent? = null,
    val activeNav: NavEvent? = null,
    val activeProgress: ProgressEvent? = null,
    val chats: List<ChatThreadEvent> = emptyList(),
    val emails: List<EmailEvent> = emptyList(),
    val alerts: List<GenericAlertEvent> = emptyList(),
    val media: MediaSnapshot? = null,
    val mediaSessions: List<MediaSnapshot> = emptyList(),
    val calendarBlocks: List<CalendarBlock> = emptyList(),
    val currentBlock: CalendarBlock? = null,
    val upcomingBlock: Pair<CalendarBlock, Int>? = null,
    val device: DeviceStatus = DeviceStatus(),
    val timer: FocusTimerSnapshot = FocusTimerSnapshot(),
    val waterDue: Boolean = false,
    val breathing: BreathingSnapshot = BreathingSnapshot(),
    val sky: SkySnapshot = SkySnapshot(),
    val lastCelebrationUntilMs: Long = 0L,
    val lastWaterSipUntilMs: Long = 0L,
    val lastPeekBannerUntilMs: Long = 0L
)

/** A view of existing notification keys. Opening Now never changes the source lists. */
data class NowItem(val alert: GenericAlertEvent, val activity: IslandActivity) {
    val kind get() = when (activity) {
        IslandActivity.CHAT -> "CHAT"
        IslandActivity.EMAIL -> "MAIL"
        else -> "ALERT"
    }
}

fun IslandState.nowItems(): List<NowItem> = buildList {
    chats.forEach { chat ->
        add(NowItem(GenericAlertEvent(
            chat.key, chat.packageName, chat.appLabel, chat.title, chat.latestText,
            chat.timestampMs, chat.contentIntent, isLockedContent = chat.isLockedContent
        ), IslandActivity.CHAT))
    }
    emails.forEach { mail ->
        add(NowItem(GenericAlertEvent(
            mail.key, mail.packageName, "Mail", mail.sender, mail.subject,
            mail.timestampMs, mail.contentIntent, isLockedContent = mail.isLockedContent
        ), IslandActivity.EMAIL))
    }
    alerts.forEach { add(NowItem(it, IslandActivity.GENERAL)) }
}.sortedWith(compareBy<NowItem> { priority.appRank(it.alert.packageName) }
    .thenBy { priority.activities.indexOf(it.activity) }
    .thenByDescending { it.alert.timestampMs }).distinctBy { it.alert.key }

/** Banner delivery is independent of the persistent status (navigation, focus, downloads). */
fun IslandState.freshPreview(now: Long, seen: Map<String, Long>): IslandHeadline? {
    if (activeCall != null || activeAlarm != null) return null
    fun fresh(key: String, time: Long) =
        now - time in -1000L..15000L && time > (seen[key] ?: Long.MIN_VALUE)
    activeOtp?.takeIf { it.expiresAtMs > now && fresh(it.key, it.detectedAtMs) }
        ?.let { return IslandHeadline.Otp(it) }
    if (chats.none { fresh(it.key, it.timestampMs) } && emails.none { fresh(it.key, it.timestampMs) } &&
        alerts.none { fresh(it.key, it.timestampMs) }) return null
    val item = nowItems().firstOrNull { fresh(it.alert.key, it.alert.timestampMs) } ?: return null
    val key = item.alert.key
    return when (item.kind) {
        "CHAT" -> IslandHeadline.Chat(chats.first { it.key == key })
        "MAIL" -> IslandHeadline.Email(emails.first { it.key == key })
        else -> IslandHeadline.General(item.alert)
    }
}
