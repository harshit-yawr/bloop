package com.bloop.core.system

import com.bloop.core.data.IslandActivity
import com.bloop.core.data.PriorityRules
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Thread-safe event arbiter powering both the zero-Compose overlay engine and Compose companion app.
 * Handles deduplication, thread updates, OTP 60s expiry, priority selection, and lock-screen safety.
 */
class IslandEventBus {
    private val lock = Any()
    private var priority = PriorityRules()
    fun setPriority(rules: PriorityRules) = mutate { priority = rules.normalized() }

    private val chatsMap = LinkedHashMap<String, ChatThreadEvent>()
    private val emailsMap = LinkedHashMap<String, EmailEvent>()
    private val alertsMap = LinkedHashMap<String, GenericAlertEvent>()
    private var activeCall: CallEvent? = null
    private var activeAlarm: AlarmEvent? = null
    private var activeOtp: OtpEvent? = null
    private var activeNav: NavEvent? = null
    private var activeProgress: ProgressEvent? = null
    private var media: MediaSnapshot? = null
    private var mediaSessions: List<MediaSnapshot> = emptyList()
    private var calendarBlocks: List<CalendarBlock> = emptyList()
    private var currentBlock: CalendarBlock? = null
    private var upcomingBlock: Pair<CalendarBlock, Int>? = null
    private var device = DeviceStatus()
    private var timer = FocusTimerSnapshot()
    private var waterDue = false
    private var breathing = BreathingSnapshot()
    private var sky = SkySnapshot()
    private var celebrationUntilMs = 0L
    private var waterSipUntilMs = 0L
    private var peekUntilMs = 0L

    private val _state = MutableStateFlow(IslandState())
    val state: StateFlow<IslandState> = _state.asStateFlow()

    // Keys only. The content stays in the bounded live inbox and is never persisted.
    private val awayKeys = linkedSetOf<String>()

    private fun trackArrival(key: String) {
        awayKeys.remove(key)
        if (device.isLocked || !device.isScreenOn) awayKeys.add(key)
        awayKeys.removeAll { it !in chatsMap && it !in emailsMap && it !in alertsMap }
    }

    fun takeCatchUp(): Map<String, Long> = synchronized(lock) {
        if (!device.isScreenOn || device.isLocked || activeCall != null || activeAlarm != null || awayKeys.isEmpty()) {
            return@synchronized emptyMap()
        }
        val pending = awayKeys.mapNotNull { key ->
            val time = chatsMap[key]?.timestampMs ?: emailsMap[key]?.timestampMs ?: alertsMap[key]?.timestampMs
            time?.let { key to it }
        }.toMap()
        awayKeys.clear()
        pending
    }

    fun upsertChat(event: ChatThreadEvent) = mutate {
        if ((chatsMap[event.key]?.timestampMs ?: 0L) > event.timestampMs) return@mutate
        chatsMap.remove(event.key)
        chatsMap[event.key] = event
        trimOldest(chatsMap, MAX_CHATS)
        trackArrival(event.key)
        peekUntilMs = System.currentTimeMillis() + PEEK_DURATION_MS
    }

    fun upsertEmail(event: EmailEvent) = mutate {
        if ((emailsMap[event.key]?.timestampMs ?: 0L) > event.timestampMs) return@mutate
        emailsMap.remove(event.key)
        emailsMap[event.key] = event
        trimOldest(emailsMap, MAX_EMAILS)
        trackArrival(event.key)
        peekUntilMs = System.currentTimeMillis() + PEEK_DURATION_MS
    }

    fun upsertAlert(event: GenericAlertEvent) = mutate {
        if ((alertsMap[event.key]?.timestampMs ?: 0L) > event.timestampMs) return@mutate
        alertsMap.remove(event.key)
        alertsMap[event.key] = event
        trimOldest(alertsMap, MAX_ALERTS)
        trackArrival(event.key)
        peekUntilMs = System.currentTimeMillis() + 4500L
    }

    fun setCall(call: CallEvent?) = mutate { activeCall = call }
    fun setAlarm(alarm: AlarmEvent?) = mutate { activeAlarm = alarm }

    fun setOtp(otp: OtpEvent?) = mutate {
        activeOtp = otp
        if (otp != null) peekUntilMs = otp.expiresAtMs
    }

    fun clearOtp() = mutate { activeOtp = null }

    fun setNav(nav: NavEvent?) = mutate { activeNav = nav }
    fun setProgress(progress: ProgressEvent?) = mutate { activeProgress = progress }

    fun removeByKey(key: String) = mutate {
        awayKeys.remove(key)
        chatsMap.remove(key)
        emailsMap.remove(key)
        alertsMap.remove(key)
        if (activeCall?.key == key) activeCall = null
        if (activeAlarm?.key == key) activeAlarm = null
        if (activeOtp?.key == key) activeOtp = null
        if (activeNav?.key == key) activeNav = null
        if (activeProgress?.key == key) activeProgress = null
    }

    fun setMedia(active: MediaSnapshot?, all: List<MediaSnapshot>) = mutate {
        media = active
        mediaSessions = all
    }

    fun setCalendar(blocks: List<CalendarBlock>, current: CalendarBlock?, upcoming: Pair<CalendarBlock, Int>?) = mutate {
        calendarBlocks = blocks
        currentBlock = current
        upcomingBlock = upcoming
    }

    fun updateDevice(transform: (DeviceStatus) -> DeviceStatus) = mutate {
        device = transform(device)
    }

    fun setTimer(snapshot: FocusTimerSnapshot) = mutate { timer = snapshot }
    fun setWaterDue(due: Boolean) = mutate { waterDue = due }
    fun setBreathing(snapshot: BreathingSnapshot) = mutate { breathing = snapshot }
    fun setSky(snapshot: SkySnapshot) = mutate { sky = snapshot }

    fun triggerCelebration(durationMs: Long = 2200L) = mutate {
        celebrationUntilMs = System.currentTimeMillis() + durationMs
    }

    fun triggerWaterSip(durationMs: Long = 1600L) = mutate {
        waterSipUntilMs = System.currentTimeMillis() + durationMs
    }

    fun pruneExpired(nowMs: Long = System.currentTimeMillis()) = mutate {
        // Emit a changed snapshot even when the headline stays the same.
        if (nowMs >= celebrationUntilMs) celebrationUntilMs = 0L
        if (nowMs >= waterSipUntilMs) waterSipUntilMs = 0L
        val otp = activeOtp
        if (otp != null && nowMs >= otp.expiresAtMs) activeOtp = null
        val dev = device
        if (dev.bluetoothBannerText != null && nowMs >= dev.bluetoothBannerUntilMs) {
            device = dev.copy(bluetoothBannerText = null, bluetoothBannerUntilMs = 0L)
        }
    }

    fun clearTransientOnScreenOff() = mutate {
        peekUntilMs = 0L
        device = device.copy(isScreenOn = false)
    }

    private fun <V> trimOldest(map: LinkedHashMap<String, V>, max: Int) {
        while (map.size > max) {
            val it = map.entries.iterator()
            if (it.hasNext()) {
                it.next()
                it.remove()
            } else break
        }
    }

    private inline fun mutate(block: () -> Unit) {
        synchronized(lock) {
            block()
            val now = System.currentTimeMillis()
            val otp = activeOtp?.takeIf { now < it.expiresAtMs }
            if (otp == null) activeOtp = null
            val chats = chatsMap.values.sortedByDescending { it.timestampMs }
            val emails = emailsMap.values.sortedWith(
                compareByDescending<EmailEvent> { it.isVip }.thenByDescending { it.timestampMs }
            )
            val alerts = alertsMap.values.sortedByDescending { it.timestampMs }
            val headline = computeHeadline(now, otp, chats.firstOrNull(), emails.maxByOrNull { it.timestampMs }, alerts.firstOrNull())

            _state.value = IslandState(
                priority = priority,
                headline = headline,
                activeCall = activeCall,
                activeAlarm = activeAlarm,
                activeOtp = otp,
                activeNav = activeNav,
                activeProgress = activeProgress,
                chats = chats,
                emails = emails,
                alerts = alerts,
                media = media,
                mediaSessions = mediaSessions,
                calendarBlocks = calendarBlocks,
                currentBlock = currentBlock,
                upcomingBlock = upcomingBlock,
                device = device,
                timer = timer,
                waterDue = waterDue,
                breathing = breathing,
                sky = sky,
                lastCelebrationUntilMs = celebrationUntilMs,
                lastWaterSipUntilMs = waterSipUntilMs,
                lastPeekBannerUntilMs = peekUntilMs
            )
        }
    }

    private fun computeHeadline(
        nowMs: Long,
        otp: OtpEvent?,
        topChat: ChatThreadEvent?,
        topEmail: EmailEvent?,
        topAlert: GenericAlertEvent?
    ): IslandHeadline {
        activeCall?.let { return IslandHeadline.Call(it) }
        activeAlarm?.let { return IslandHeadline.Alarm(it) }
        if (otp != null) return IslandHeadline.Otp(otp)
        for (activity in priority.activities) {
            when (activity) {
                IslandActivity.CHAT -> topChat?.takeIf { nowMs - it.timestampMs < CHAT_PEEK_MS }?.let { return IslandHeadline.Chat(it) }
                IslandActivity.EMAIL -> topEmail?.takeIf { nowMs - it.timestampMs < EMAIL_PEEK_MS }?.let { return IslandHeadline.Email(it) }
                IslandActivity.GENERAL -> topAlert?.takeIf { nowMs - it.timestampMs < ALERT_PEEK_MS }?.let { return IslandHeadline.General(it) }
                IslandActivity.NAVIGATION -> activeNav?.let { return IslandHeadline.Nav(it) }
                IslandActivity.PROGRESS -> activeProgress?.let { return IslandHeadline.Progress(it) }
                IslandActivity.FOCUS_TIMER -> if (timer.isRunning) return IslandHeadline.Focus(timer)
                IslandActivity.MEDIA -> media?.takeIf { it.isPlaying }?.let { return IslandHeadline.Media(it) }
                IslandActivity.CALENDAR_UPCOMING -> upcomingBlock?.let { return IslandHeadline.UpcomingEvent(it.first, it.second) }
                IslandActivity.WATER -> if (waterDue) return IslandHeadline.WaterDue
                IslandActivity.DEVICE_ALERT -> {
                    if (device.lastChargeBurstMs > 0 && nowMs - device.lastChargeBurstMs < CHARGE_BURST_MS)
                        return IslandHeadline.Charging(device.batteryPercent)
                    if (device.bluetoothBannerText != null && nowMs < device.bluetoothBannerUntilMs)
                        return IslandHeadline.Bluetooth(device.bluetoothBannerText!!)
                }
            }
        }
        // Steady active charging always returns cleanly after transient peeks finish!
        if (device.isCharging) return IslandHeadline.Charging(device.batteryPercent)
        media?.let { return IslandHeadline.Media(it) }
        return IslandHeadline.Idle
    }

    /**
     * Exact delay until the next transient headline/animation expires (or null when steady).
     * Drives a zero-polling coroutine so Bloop snaps back to Charging/Media/Focus/Idle on time!
     */
    fun nextTransitionDelayMs(nowMs: Long = System.currentTimeMillis()): Long? = synchronized(lock) {
        val deadlines = ArrayList<Long>(8)
        activeOtp?.expiresAtMs?.let { if (it > nowMs) deadlines.add(it) }
        if (device.lastChargeBurstMs > 0L) {
            val end = device.lastChargeBurstMs + CHARGE_BURST_MS
            if (end > nowMs) deadlines.add(end)
        }
        if (device.bluetoothBannerText != null && device.bluetoothBannerUntilMs > nowMs) {
            deadlines.add(device.bluetoothBannerUntilMs)
        }
        if (celebrationUntilMs > nowMs) deadlines.add(celebrationUntilMs)
        if (waterSipUntilMs > nowMs) deadlines.add(waterSipUntilMs)
        if (peekUntilMs > nowMs) deadlines.add(peekUntilMs)
        chatsMap.values.maxByOrNull { it.timestampMs }?.let {
            val end = it.timestampMs + CHAT_PEEK_MS
            if (end > nowMs) deadlines.add(end)
        }
        emailsMap.values.maxByOrNull { it.timestampMs }?.let {
            val end = it.timestampMs + EMAIL_PEEK_MS
            if (end > nowMs) deadlines.add(end)
        }
        alertsMap.values.maxByOrNull { it.timestampMs }?.let {
            val end = it.timestampMs + ALERT_PEEK_MS
            if (end > nowMs) deadlines.add(end)
        }
        deadlines.minOrNull()?.let { (it - nowMs + 60L).coerceAtLeast(80L) }
    }

    companion object {
        private const val MAX_CHATS = 12
        private const val MAX_EMAILS = 16
        private const val MAX_ALERTS = 15
        private const val PEEK_DURATION_MS = 6_000L
        private const val CHARGE_BURST_MS = 3_500L
        private const val CHAT_PEEK_MS = 6_000L
        private const val EMAIL_PEEK_MS = 6_000L
        private const val ALERT_PEEK_MS = 6_000L
    }
}
