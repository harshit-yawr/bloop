package com.bloop.core.system

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.bloop.core.data.BloopRepository
import com.bloop.sprites.GardenFlowerKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.time.LocalTime

/**
 * Exact deadline-based Focus Timer (Countdown + Open-ended Stopwatch, survives restarts via BloopStore),
 * Doze-resilient Water Reminder scheduler (AlarmManager.setAndAllowWhileIdle),
 * and 1-minute Guided Breathing runner.
 */
class FocusTimerEngine(
    private val repository: BloopRepository,
    private val eventBus: IslandEventBus,
    private val soundAndHaptics: BloopSoundAndHaptics,
    private val scope: CoroutineScope
) {
    private var tickJob: Job? = null
    private var breathJob: Job? = null
    private var lastStartedAtMs: Long = 0L

    init {
        restoreIfActive()
    }

    fun restoreIfActive() {
        val f = repository.store.current.focus
        val now = System.currentTimeMillis()
        when {
            f.isStopwatch && f.isPaused && f.stopwatchAccumulatedSeconds > 0 -> {
                eventBus.setTimer(
                    FocusTimerSnapshot(
                        isRunning = true,
                        isPaused = true,
                        isStopwatch = true,
                        label = f.activeLabel.ifBlank { "Stopwatch" },
                        elapsedSeconds = f.stopwatchAccumulatedSeconds,
                        startedAtMs = lastStartedAtMs
                    )
                )
            }
            f.isStopwatch && f.stopwatchStartEpochMs > 0L -> {
                lastStartedAtMs = f.stopwatchStartEpochMs
                startLoop()
            }
            f.isPaused && f.pausedRemainingSeconds > 0 -> {
                eventBus.setTimer(
                    FocusTimerSnapshot(
                        isRunning = true,
                        isPaused = true,
                        isStopwatch = false,
                        label = f.activeLabel,
                        remainingSeconds = f.pausedRemainingSeconds,
                        totalSeconds = f.activeTotalSeconds.coerceAtLeast(f.pausedRemainingSeconds)
                    )
                )
            }
            f.activeEndEpochMs > now && f.activeTotalSeconds > 0 -> startLoop()
            f.activeEndEpochMs > 0L -> finishTimer((f.activeTotalSeconds / 60).coerceAtLeast(1), f.activeLabel)
        }
        evaluateWaterDue()
    }

    fun start(minutes: Int, label: String = "Focus") {
        val safeMin = minutes.coerceIn(1, 240)
        val now = System.currentTimeMillis()
        lastStartedAtMs = now
        val totalSec = safeMin * 60
        repository.store.update { s ->
            s.copy(
                focus = s.focus.copy(
                    isStopwatch = false,
                    activeEndEpochMs = now + totalSec * 1000L,
                    activeTotalSeconds = totalSec,
                    stopwatchStartEpochMs = 0L,
                    stopwatchAccumulatedSeconds = 0,
                    activeLabel = label.ifBlank { "Focus" },
                    pausedRemainingSeconds = 0,
                    isPaused = false
                )
            )
        }
        soundAndHaptics.playSnap()
        startLoop()
    }

    fun startStopwatch(label: String = "Stopwatch") {
        val now = System.currentTimeMillis()
        lastStartedAtMs = now
        repository.store.update { s ->
            s.copy(
                focus = s.focus.copy(
                    isStopwatch = true,
                    activeEndEpochMs = 0L,
                    activeTotalSeconds = 0,
                    stopwatchStartEpochMs = now,
                    stopwatchAccumulatedSeconds = 0,
                    activeLabel = label.ifBlank { "Stopwatch" },
                    pausedRemainingSeconds = 0,
                    isPaused = false
                )
            )
        }
        soundAndHaptics.playSnap()
        startLoop()
    }

    fun pauseOrResume() {
        val f = repository.store.current.focus
        val now = System.currentTimeMillis()
        if (f.isStopwatch) {
            if (!f.isPaused && f.stopwatchStartEpochMs > 0L) {
                val elapsed = f.stopwatchAccumulatedSeconds + ((now - f.stopwatchStartEpochMs) / 1000L).toInt().coerceAtLeast(0)
                repository.store.update { s ->
                    s.copy(
                        focus = s.focus.copy(
                            isPaused = true,
                            stopwatchStartEpochMs = 0L,
                            stopwatchAccumulatedSeconds = elapsed
                        )
                    )
                }
                tickJob?.cancel()
                eventBus.setTimer(
                    FocusTimerSnapshot(
                        isRunning = true,
                        isPaused = true,
                        isStopwatch = true,
                        label = f.activeLabel.ifBlank { "Stopwatch" },
                        elapsedSeconds = elapsed,
                        startedAtMs = lastStartedAtMs
                    )
                )
            } else if (f.isPaused) {
                repository.store.update { s ->
                    s.copy(focus = s.focus.copy(isPaused = false, stopwatchStartEpochMs = now))
                }
                startLoop()
            }
            soundAndHaptics.playTick()
            return
        }

        if (f.activeEndEpochMs <= 0L && !f.isPaused) return
        if (!f.isPaused) {
            val rem = ((f.activeEndEpochMs - now) / 1000L).toInt().coerceAtLeast(1)
            repository.store.update { s ->
                s.copy(focus = s.focus.copy(isPaused = true, pausedRemainingSeconds = rem, activeEndEpochMs = 0L))
            }
            tickJob?.cancel()
            eventBus.setTimer(
                FocusTimerSnapshot(
                    isRunning = true,
                    isPaused = true,
                    isStopwatch = false,
                    label = f.activeLabel,
                    remainingSeconds = rem,
                    totalSeconds = f.activeTotalSeconds.coerceAtLeast(rem),
                    startedAtMs = lastStartedAtMs
                )
            )
        } else {
            val rem = f.pausedRemainingSeconds.coerceAtLeast(1)
            repository.store.update { s ->
                s.copy(focus = s.focus.copy(isPaused = false, pausedRemainingSeconds = 0, activeEndEpochMs = now + rem * 1000L))
            }
            startLoop()
        }
        soundAndHaptics.playTick()
    }

    fun addMinutes(deltaMinutes: Int = 5) {
        val f = repository.store.current.focus
        if (f.isStopwatch) return
        val deltaSec = deltaMinutes * 60
        if (f.isPaused) {
            val rem = (f.pausedRemainingSeconds + deltaSec).coerceIn(60, 4 * 3600)
            repository.store.update { s ->
                s.copy(focus = s.focus.copy(pausedRemainingSeconds = rem, activeTotalSeconds = maxOf(s.focus.activeTotalSeconds, rem)))
            }
            eventBus.setTimer(
                FocusTimerSnapshot(true, true, false, f.activeLabel, rem, 0, maxOf(f.activeTotalSeconds, rem), lastStartedAtMs)
            )
        } else if (f.activeEndEpochMs > 0L) {
            val nextEnd = f.activeEndEpochMs + deltaSec * 1000L
            val nextTotal = (f.activeTotalSeconds + deltaSec).coerceAtLeast(60)
            repository.store.update { s ->
                s.copy(focus = s.focus.copy(activeEndEpochMs = nextEnd, activeTotalSeconds = nextTotal))
            }
        }
    }

    fun cancel() {
        tickJob?.cancel()
        repository.store.update { s ->
            s.copy(
                focus = s.focus.copy(
                    isStopwatch = false,
                    activeEndEpochMs = 0L,
                    activeTotalSeconds = 0,
                    stopwatchStartEpochMs = 0L,
                    stopwatchAccumulatedSeconds = 0,
                    pausedRemainingSeconds = 0,
                    isPaused = false
                )
            )
        }
        eventBus.setTimer(FocusTimerSnapshot())
    }

    fun completeNow() {
        val f = repository.store.current.focus
        val min = if (f.isStopwatch) {
            val now = System.currentTimeMillis()
            val live = if (!f.isPaused && f.stopwatchStartEpochMs > 0L) {
                ((now - f.stopwatchStartEpochMs) / 1000L).toInt().coerceAtLeast(0)
            } else 0
            ((f.stopwatchAccumulatedSeconds + live) / 60).coerceAtLeast(1)
        } else {
            (f.activeTotalSeconds / 60).coerceAtLeast(1)
        }
        finishTimer(min, f.activeLabel)
    }

    private fun startLoop() {
        tickJob?.cancel()
        tickJob = scope.launch {
            while (isActive) {
                val f = repository.store.current.focus
                val now = System.currentTimeMillis()
                if (f.isStopwatch) {
                    if (f.isPaused || f.stopwatchStartEpochMs <= 0L) break
                    val elapsed = f.stopwatchAccumulatedSeconds + ((now - f.stopwatchStartEpochMs) / 1000L).toInt().coerceAtLeast(0)
                    eventBus.setTimer(
                        FocusTimerSnapshot(
                            isRunning = true,
                            isPaused = false,
                            isStopwatch = true,
                            label = f.activeLabel.ifBlank { "Stopwatch" },
                            elapsedSeconds = elapsed,
                            startedAtMs = lastStartedAtMs
                        )
                    )
                    delay(1000L)
                } else {
                    if (f.isPaused || f.activeEndEpochMs <= 0L) break
                    val remMs = f.activeEndEpochMs - now
                    if (remMs <= 0L) {
                        finishTimer((f.activeTotalSeconds / 60).coerceAtLeast(1), f.activeLabel)
                        break
                    }
                    val remSec = ((remMs + 999L) / 1000L).toInt()
                    eventBus.setTimer(
                        FocusTimerSnapshot(
                            isRunning = true,
                            isPaused = false,
                            isStopwatch = false,
                            label = f.activeLabel,
                            remainingSeconds = remSec,
                            totalSeconds = f.activeTotalSeconds.coerceAtLeast(remSec),
                            startedAtMs = lastStartedAtMs
                        )
                    )
                    delay(1000L)
                }
            }
        }
    }

    private fun finishTimer(durationMinutes: Int, label: String) {
        tickJob?.cancel()
        val flower = GardenFlowerKind.fromFocusMinutes(durationMinutes)
        repository.store.update { s ->
            s.copy(
                focus = s.focus.copy(
                    isStopwatch = false,
                    activeEndEpochMs = 0L,
                    activeTotalSeconds = 0,
                    stopwatchStartEpochMs = 0L,
                    stopwatchAccumulatedSeconds = 0,
                    pausedRemainingSeconds = 0,
                    isPaused = false
                )
            )
        }
        repository.completeFocusSession(
            startedAtMs = if (lastStartedAtMs > 0) lastStartedAtMs else System.currentTimeMillis() - durationMinutes * 60_000L,
            durationMinutes = durationMinutes,
            label = label,
            flowerKindId = flower.id
        )
        eventBus.setTimer(FocusTimerSnapshot())
        eventBus.triggerCelebration(3000L)
        soundAndHaptics.playBloom()
    }

    fun confirmWater() {
        repository.logWater(1)
        eventBus.setWaterDue(false)
        eventBus.triggerWaterSip(1800L)
        soundAndHaptics.playWater()
        scheduleNextWaterCheck()
    }

    fun snoozeWater(minutes: Int = 15) {
        repository.snoozeWater(minutes)
        eventBus.setWaterDue(false)
        soundAndHaptics.playTick()
        scheduleNextWaterCheck(minutes * 60_000L)
    }

    fun evaluateWaterDue(nowMs: Long = System.currentTimeMillis(), nowTime: LocalTime = LocalTime.now()) {
        val w = repository.store.current.water
        if (!w.enabled) {
            eventBus.setWaterDue(false)
            return
        }
        val nowMin = nowTime.hour * 60 + nowTime.minute
        val insideWindow = CompanionBrain.isInSleepWindow(nowMin, w.startMinutesOfDay, w.endMinutesOfDay)
        if (!insideWindow || nowMs < w.snoozedUntilEpochMs) {
            eventBus.setWaterDue(false)
            return
        }
        val due = w.lastConfirmedEpochMs == 0L ||
            (nowMs - w.lastConfirmedEpochMs) >= w.intervalMinutes * 60_000L
        eventBus.setWaterDue(due)
        if (!due) scheduleNextWaterCheck()
    }

    private fun scheduleNextWaterCheck(delayOverrideMs: Long? = null) {
        val ctx = BloopSystemRegistry.current?.appContext ?: return
        val w = repository.store.current.water
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = PendingIntent.getBroadcast(
            ctx,
            7101,
            Intent(ctx, AlarmReceiver::class.java).setAction(AlarmReceiver.ACTION_CHECK_WATER),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        if (!w.enabled) {
            runCatching { am.cancel(pi) }
            return
        }
        val delayMs = delayOverrideMs ?: (w.intervalMinutes.coerceIn(15, 240) * 60_000L)
        runCatching {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, System.currentTimeMillis() + delayMs, pi)
        }
    }

    fun startBreathing(cycles: Int = 5) {
        breathJob?.cancel()
        breathJob = scope.launch {
            val phases = BreathingPhase.entries
            for (c in 0 until cycles) {
                for (p in phases) {
                    if (p == BreathingPhase.INHALE || p == BreathingPhase.EXHALE) {
                        soundAndHaptics.playTick()
                    }
                    val totalSteps = p.durationSec * 10
                    for (step in 0 until totalSteps) {
                        eventBus.setBreathing(
                            BreathingSnapshot(
                                active = true,
                                phase = p,
                                cycleIndex = c,
                                totalCycles = cycles,
                                phaseProgress01 = step.toFloat() / totalSteps
                            )
                        )
                        delay(100L)
                    }
                }
            }
            eventBus.setBreathing(BreathingSnapshot())
            eventBus.triggerCelebration(1800L)
            soundAndHaptics.playBloom()
        }
    }

    fun stopBreathing() {
        breathJob?.cancel()
        eventBus.setBreathing(BreathingSnapshot())
    }
}
