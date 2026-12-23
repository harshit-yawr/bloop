package com.bloop.core.system

import com.bloop.core.data.AmbientSoundMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Thread-safe event bus driving the Dynamic Island, floating Bloop mascot, and companion app.
 * Pure calm companion state — zero notification storage or interception.
 */
class IslandEventBus {
    private val lock = Any()

    private var media: MediaSnapshot? = null
    private var mediaSessions: List<MediaSnapshot> = emptyList()
    private var ambientSound: AmbientSoundMode = AmbientSoundMode.OFF
    private var sleepTimer = SleepTimerSnapshot()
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

    private val _state = MutableStateFlow(IslandState())
    val state: StateFlow<IslandState> = _state.asStateFlow()

    fun setMedia(active: MediaSnapshot?, all: List<MediaSnapshot>) = mutate {
        media = active
        mediaSessions = all
    }

    fun setAmbientSound(mode: AmbientSoundMode) = mutate { ambientSound = mode }
    fun setSleepTimer(snapshot: SleepTimerSnapshot) = mutate { sleepTimer = snapshot }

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
        if (nowMs >= celebrationUntilMs) celebrationUntilMs = 0L
        if (nowMs >= waterSipUntilMs) waterSipUntilMs = 0L
        val dev = device
        if (dev.bluetoothBannerText != null && nowMs >= dev.bluetoothBannerUntilMs) {
            device = dev.copy(bluetoothBannerText = null, bluetoothBannerUntilMs = 0L)
        }
    }

    fun clearTransientOnScreenOff() = mutate {
        device = device.copy(isScreenOn = false)
    }

    private inline fun mutate(block: () -> Unit) {
        synchronized(lock) {
            block()
            val now = System.currentTimeMillis()
            val headline = computeHeadline(now)
            _state.value = IslandState(
                headline = headline,
                media = media,
                mediaSessions = mediaSessions,
                ambientSound = ambientSound,
                sleepTimer = sleepTimer,
                calendarBlocks = calendarBlocks,
                currentBlock = currentBlock,
                upcomingBlock = upcomingBlock,
                device = device,
                timer = timer,
                waterDue = waterDue,
                breathing = breathing,
                sky = sky,
                lastCelebrationUntilMs = celebrationUntilMs,
                lastWaterSipUntilMs = waterSipUntilMs
            )
        }
    }

    private fun computeHeadline(nowMs: Long): IslandHeadline {
        if (breathing.active) return IslandHeadline.Breathing(breathing)
        if (device.lastChargeBurstMs > 0 && nowMs - device.lastChargeBurstMs < CHARGE_BURST_MS) {
            return IslandHeadline.Charging(device.batteryPercent)
        }
        if (device.bluetoothBannerText != null && nowMs < device.bluetoothBannerUntilMs) {
            return IslandHeadline.Bluetooth(device.bluetoothBannerText!!)
        }
        if (timer.isRunning) return IslandHeadline.Focus(timer)
        media?.takeIf { it.isPlaying }?.let { return IslandHeadline.Media(it) }
        if (ambientSound != AmbientSoundMode.OFF) return IslandHeadline.Ambient(ambientSound)
        if (sleepTimer.isRunning) return IslandHeadline.SleepTimer(sleepTimer)
        upcomingBlock?.let { return IslandHeadline.UpcomingEvent(it.first, it.second) }
        if (waterDue) return IslandHeadline.WaterDue
        if (device.isCharging) return IslandHeadline.Charging(device.batteryPercent)
        media?.let { return IslandHeadline.Media(it) }
        return IslandHeadline.Idle
    }

    fun nextTransitionDelayMs(nowMs: Long = System.currentTimeMillis()): Long? = synchronized(lock) {
        val deadlines = ArrayList<Long>(5)
        if (device.lastChargeBurstMs > 0L) {
            val end = device.lastChargeBurstMs + CHARGE_BURST_MS
            if (end > nowMs) deadlines.add(end)
        }
        if (device.bluetoothBannerText != null && device.bluetoothBannerUntilMs > nowMs) {
            deadlines.add(device.bluetoothBannerUntilMs)
        }
        if (celebrationUntilMs > nowMs) deadlines.add(celebrationUntilMs)
        if (waterSipUntilMs > nowMs) deadlines.add(waterSipUntilMs)
        deadlines.minOrNull()?.let { (it - nowMs + 60L).coerceAtLeast(80L) }
    }

    companion object {
        private const val CHARGE_BURST_MS = 3_500L
    }
}
