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
 * Deadline-based Focus Timer (Countdown, Stopwatch & optional Pomodoro auto-cycle),
 * Media/Ambient Sleep Timer, Doze-resilient Water Reminder, and 1-minute Breathing Guide.
 */
class FocusTimerEngine(
    private val repository: BloopRepository,
    private val eventBus: IslandEventBus,
    private val soundAndHaptics: BloopSoundAndHaptics,
    private val scope: CoroutineScope,
    private val onSleepTimerFinished: () -> Unit = {}
) {
    private var tickJob: Job? = null
    private var breathJob: Job? = null
    private var sleepJob: Job? = null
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
                        startedAtMs = lastStartedAtMs,
                        pomodoroPhase = "FOCUS",
                        pomodoroCycleIndex = f.pomodoroCycleCount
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
                        totalSeconds = f.activeTotalSeconds.coerceAtLeast(f.pausedRemainingSeconds),
                        pomodoroPhase = f.pomodoroPhase,
                        pomodoroCycleIndex = f.pomodoroCycleCount
                    )
                )
            }
            f.activeEndEpochMs > now && f.activeTotalSeconds > 0 -> startLoop()
            f.activeEndEpochMs > 0L -> finishTimer((f.activeTotalSeconds / 60).coerceAtLeast(1), f.activeLabel, f.pomodoroPhase)
        }
        evaluateWaterDue()
    }

    fun start(minutes: Int, label: String = "Focus", phase: String = "FOCUS") {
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
                    isPaused = false,
                    pomodoroPhase = phase
                )
            )
        }
        soundAndHaptics.playSnap()
        startLoop()
    }

    fun startPomodoro() {
        val f = repository.store.current.focus
        repository.store.update { it.copy(focus = it.focus.copy(pomodoroEnabled = true, pomodoroCycleCount = 0)) }
        start(f.defaultMinutes.coerceIn(5, 90), "Focus 1/4", phase = "FOCUS")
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
                    isPaused = false,
                    pomodoroPhase = "FOCUS"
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
                    s.copy(focus = s.focus.copy(isPaused = true, stopwatchStartEpochMs = 0L, stopwatchAccumulatedSeconds = elapsed))
                }
                tickJob?.cancel()
                eventBus.setTimer(
                    FocusTimerSnapshot(
                        isRunning = true, isPaused = true, isStopwatch = true,
                        label = f.activeLabel.ifBlank { "Stopwatch" },
                        elapsedSeconds = elapsed, startedAtMs = lastStartedAtMs,
                        pomodoroPhase = "FOCUS", pomodoroCycleIndex = f.pomodoroCycleCount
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
                    isRunning = true, isPaused = true, isStopwatch = false,
                    label = f.activeLabel, remainingSeconds = rem,
                    totalSeconds = f.activeTotalSeconds.coerceAtLeast(rem),
                    startedAtMs = lastStartedAtMs,
                    pomodoroPhase = f.pomodoroPhase, pomodoroCycleIndex = f.pomodoroCycleCount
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
                FocusTimerSnapshot(true, true, false, f.activeLabel, rem, 0, maxOf(f.activeTotalSeconds, rem), lastStartedAtMs, f.pomodoroPhase, f.pomodoroCycleCount)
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
                    isPaused = false,
                    pomodoroPhase = "FOCUS"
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
        finishTimer(min, f.activeLabel, f.pomodoroPhase)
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
                            isRunning = true, isPaused = false, isStopwatch = true,
                            label = f.activeLabel.ifBlank { "Stopwatch" },
                            elapsedSeconds = elapsed, startedAtMs = lastStartedAtMs,
                            pomodoroPhase = "FOCUS", pomodoroCycleIndex = f.pomodoroCycleCount
                        )
                    )
                    delay(1000L)
                } else {
                    if (f.isPaused || f.activeEndEpochMs <= 0L) break
                    val remMs = f.activeEndEpochMs - now
                    if (remMs <= 0L) {
                        finishTimer((f.activeTotalSeconds / 60).coerceAtLeast(1), f.activeLabel, f.pomodoroPhase)
                        break
                    }
                    val remSec = ((remMs + 999L) / 1000L).toInt()
                    eventBus.setTimer(
                        FocusTimerSnapshot(
                            isRunning = true, isPaused = false, isStopwatch = false,
                            label = f.activeLabel, remainingSeconds = remSec,
                            totalSeconds = f.activeTotalSeconds.coerceAtLeast(remSec),
                            startedAtMs = lastStartedAtMs,
                            pomodoroPhase = f.pomodoroPhase, pomodoroCycleIndex = f.pomodoroCycleCount
                        )
                    )
                    delay(1000L)
                }
            }
        }
    }

    private fun finishTimer(durationMinutes: Int, label: String, phase: String) {
        tickJob?.cancel()
        val f = repository.store.current.focus
        val wasFocus = phase == "FOCUS"
        if (wasFocus) {
            val flower = GardenFlowerKind.fromFocusMinutes(durationMinutes)
            repository.completeFocusSession(
                startedAtMs = if (lastStartedAtMs > 0) lastStartedAtMs else System.currentTimeMillis() - durationMinutes * 60_000L,
                durationMinutes = durationMinutes,
                label = label,
                flowerKindId = flower.id
            )
            eventBus.triggerCelebration(3000L)
            soundAndHaptics.playBloom()
        } else {
            soundAndHaptics.playSnap()
        }

        if (f.pomodoroEnabled) {
            val next = nextPomodoroStep(phase, f.pomodoroCycleCount, f.defaultMinutes, f.shortBreakMinutes, f.longBreakMinutes)
            repository.store.update { it.copy(focus = it.focus.copy(pomodoroCycleCount = next.nextCycleIndex)) }
            start(next.minutes, next.label, next.phase)
            return
        }

        repository.store.update { s ->
            s.copy(
                focus = s.focus.copy(
                    isStopwatch = false,
                    activeEndEpochMs = 0L,
                    activeTotalSeconds = 0,
                    stopwatchStartEpochMs = 0L,
                    stopwatchAccumulatedSeconds = 0,
                    pausedRemainingSeconds = 0,
                    isPaused = false,
                    pomodoroPhase = "FOCUS"
                )
            )
        }
        eventBus.setTimer(FocusTimerSnapshot())
    }

    // === Sleep Timer (auto-pauses media & stops ambient soundscapes) ===
    fun startSleepTimer(minutes: Int) {
        sleepJob?.cancel()
        val totalSec = minutes.coerceIn(1, 180) * 60
        val endMs = System.currentTimeMillis() + totalSec * 1000L
        sleepJob = scope.launch {
            while (isActive) {
                val remSec = ((endMs - System.currentTimeMillis() + 999L) / 1000L).toInt().coerceAtLeast(0)
                if (remSec <= 0) {
                    eventBus.setSleepTimer(SleepTimerSnapshot())
                    onSleepTimerFinished()
                    soundAndHaptics.playTick()
                    break
                }
                eventBus.setSleepTimer(SleepTimerSnapshot(isRunning = true, remainingSeconds = remSec, totalSeconds = totalSec))
                delay(1000L)
            }
        }
        soundAndHaptics.playTick()
    }

    fun cancelSleepTimer() {
        sleepJob?.cancel()
        eventBus.setSleepTimer(SleepTimerSnapshot())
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

    data class PomodoroStep(
        val phase: String,
        val minutes: Int,
        val label: String,
        val nextCycleIndex: Int
    )

    companion object {
        /** Pure state machine helper for unit testing Pomodoro transitions. */
        fun nextPomodoroStep(
            currentPhase: String,
            currentCycleIndex: Int,
            focusMinutes: Int = 25,
            shortBreakMinutes: Int = 5,
            longBreakMinutes: Int = 15
        ): PomodoroStep = when (currentPhase) {
            "FOCUS" -> {
                if (currentCycleIndex >= 3) {
                    PomodoroStep("LONG_BREAK", longBreakMinutes.coerceIn(5, 60), "Long Break", 0)
                } else {
                    PomodoroStep("SHORT_BREAK", shortBreakMinutes.coerceIn(1, 30), "Short Break", currentCycleIndex + 1)
                }
            }
            else -> PomodoroStep("FOCUS", focusMinutes.coerceIn(1, 180), "Focus ${currentCycleIndex + 1}/4", currentCycleIndex)
        }
    }
}
