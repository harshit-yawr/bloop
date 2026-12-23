package com.bloop.overlay

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import android.widget.TextView
import com.bloop.core.data.AmbientSoundMode
import com.bloop.core.data.PetViewMode
import com.bloop.core.design.BloopColors
import com.bloop.core.design.BloopTypefaces
import com.bloop.core.system.BloopSystemHub
import com.bloop.core.system.IslandState

/**
 * Pure Android View status card anchored above the summoned Bloop mascot.
 * Supports BOTH COMPACT pill and NORMAL interactive control card for Focus/Stopwatch/Break,
 * Breathing, Playing Music, Ambient Soundscapes, Sleep Timer, and Water nudges.
 * Zero Jetpack Compose dependencies.
 */
class MascotStatusCardView(
    context: Context,
    private val hub: BloopSystemHub,
    private val onToggleViewMode: (next: PetViewMode) -> Unit,
    private val onSizeChanged: () -> Unit
) : LinearLayout(context) {

    private val dp = resources.displayMetrics.density
    private var lastSignature: String = ""

    init {
        orientation = VERTICAL
        elevation = 8 * dp
    }

    fun bind(state: IslandState, mode: PetViewMode) {
        val kind = when {
            state.breathing.active -> "breathe"
            state.timer.isRunning -> "focus"
            state.media?.isPlaying == true -> "music"
            state.ambientSound != AmbientSoundMode.OFF -> "ambient"
            state.sleepTimer.isRunning -> "sleep"
            state.waterDue -> "water"
            else -> "none"
        }
        val sig = when (kind) {
            "breathe" -> "$mode|b|${state.breathing.phase}|${state.breathing.cycleIndex}"
            "focus" -> "$mode|f|${state.timer.pomodoroPhase}|${state.timer.isStopwatch}|${state.timer.isPaused}|${state.timer.formatted()}|${(state.timer.progress01 * 20).toInt()}"
            "music" -> "$mode|m|${state.media?.title}|${state.media?.artist}|${state.media?.isPlaying}"
            "ambient" -> "$mode|a|${state.ambientSound}"
            "sleep" -> "$mode|s|${state.sleepTimer.compactFormatted()}"
            "water" -> "$mode|w|${hub.repository.snapshot.value.todayWaterGlasses}"
            else -> "none"
        }
        if (sig == lastSignature) return
        val modeChanged = !lastSignature.startsWith("$mode|") && lastSignature.isNotEmpty()
        lastSignature = sig
        removeAllViews()

        when (mode) {
            PetViewMode.COMPACT -> buildCompact(state, kind)
            PetViewMode.NORMAL -> buildNormal(state, kind)
        }
        if (modeChanged) {
            scaleX = 0.88f
            scaleY = 0.88f
            animate().scaleX(1f).scaleY(1f).setDuration(200L).setInterpolator(OvershootInterpolator(1.2f)).start()
        }
        onSizeChanged()
    }

    private fun accentFor(state: IslandState, kind: String): Int = when (kind) {
        "breathe" -> BloopColors.HYDRATE_SKY_NIGHT
        "focus" -> if (state.timer.isBreak) BloopColors.GLOW_AMBER else BloopColors.FOCUS_MINT_BRIGHT
        "music" -> state.media?.accentColor ?: BloopColors.NIGHT_ACCENT_VIOLET
        "ambient" -> BloopColors.FOCUS_MINT
        "sleep" -> BloopColors.NIGHT_ACCENT_VIOLET
        else -> BloopColors.HYDRATE_SKY_NIGHT
    }

    private fun buildCompact(state: IslandState, kind: String) {
        val padH = (9 * dp).toInt()
        val padV = (4 * dp).toInt()
        setPadding(padH, padV, padH, padV)
        val accent = accentFor(state, kind)
        background = GradientDrawable().apply {
            setColor(0xEE0B0C11.toInt())
            cornerRadius = 16 * dp
            setStroke((1 * dp).toInt().coerceAtLeast(1), BloopColors.withAlpha(accent, 0.48f))
        }

        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setOnClickListener { onToggleViewMode(PetViewMode.NORMAL) }
        }
        row.addView(View(context).apply {
            val sz = (6 * dp).toInt()
            layoutParams = LayoutParams(sz, sz).apply { marginEnd = (5 * dp).toInt() }
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(accent)
            }
        })

        val label = when (kind) {
            "breathe" -> state.breathing.phase.label
            "focus" -> {
                val prefix = if (state.timer.isStopwatch) "↑ " else ""
                val pause = if (state.timer.isPaused) " ❚❚" else ""
                "$prefix${state.timer.compactFormatted()}$pause"
            }
            "music" -> "♪ ${state.media?.title?.take(14).orEmpty()}"
            "ambient" -> "≈ ${state.ambientSound.label}"
            "sleep" -> "☾ ${state.sleepTimer.compactFormatted()}"
            else -> "Sip?"
        }
        row.addView(TextView(context).apply {
            text = label
            setTextColor(accent)
            textSize = 10.2f
            typeface = BloopTypefaces.montserratBold(context)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        })
        addView(row)
    }

    private fun buildNormal(state: IslandState, kind: String) {
        val padH = (12 * dp).toInt()
        val padV = (10 * dp).toInt()
        setPadding(padH, padV, padH, padV)
        val accent = accentFor(state, kind)
        background = GradientDrawable().apply {
            setColor(0xF50B0C11.toInt())
            cornerRadius = 20 * dp
            setStroke((1.1f * dp).toInt().coerceAtLeast(1), BloopColors.withAlpha(accent, 0.50f))
        }

        val topRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleText = when (kind) {
            "breathe" -> "BREATHING"
            "focus" -> when {
                state.timer.isBreak -> "POMODORO BREAK"
                state.timer.isStopwatch -> "FOCUS · STOPWATCH"
                else -> "FOCUS · TIMER"
            }
            "music" -> "NOW PLAYING"
            "ambient" -> "AMBIENT SOUND"
            "sleep" -> "SLEEP TIMER"
            else -> "HYDRATION"
        }
        topRow.addView(TextView(context).apply {
            text = titleText
            setTextColor(accent)
            textSize = 8.8f
            typeface = BloopTypefaces.montserratBold(context)
            layoutParams = LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f)
        })
        topRow.addView(TextView(context).apply {
            text = "Compact"
            setTextColor(BloopColors.ISLAND_TEXT_MUTED)
            textSize = 9.2f
            typeface = BloopTypefaces.montserratSemiBold(context)
            setPadding((6 * dp).toInt(), (2 * dp).toInt(), (2 * dp).toInt(), (2 * dp).toInt())
            setOnClickListener { onToggleViewMode(PetViewMode.COMPACT) }
        })
        addView(topRow)

        when (kind) {
            "breathe" -> {
                addView(TextView(context).apply {
                    text = state.breathing.phase.label
                    setTextColor(Color.WHITE)
                    textSize = 18f
                    typeface = BloopTypefaces.fredokaBold(context)
                })
                addView(TextView(context).apply {
                    text = "Cycle ${state.breathing.cycleIndex + 1} of ${state.breathing.totalCycles}"
                    setTextColor(BloopColors.ISLAND_TEXT_MUTED)
                    textSize = 10.5f
                    typeface = BloopTypefaces.montserratMedium(context)
                })
                val btns = makeButtonRow()
                btns.addView(makeBtn("Stop", 0x26FFFFFF, Color.WHITE) { hub.timerEngine.stopBreathing() },
                    LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                addView(btns)
            }
            "focus" -> {
                addView(TextView(context).apply {
                    text = state.timer.formatted()
                    setTextColor(Color.WHITE)
                    textSize = 22f
                    typeface = BloopTypefaces.fredokaBold(context)
                    layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = (2 * dp).toInt() }
                })
                val barWrap = LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    background = GradientDrawable().apply { setColor(0x24FFFFFF); cornerRadius = 3 * dp }
                    layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, (4.5f * dp).toInt()).apply { topMargin = (4 * dp).toInt() }
                }
                val frac = state.timer.progress01.coerceIn(0.04f, 1f)
                barWrap.addView(View(context).apply {
                    background = GradientDrawable().apply { setColor(accent); cornerRadius = 3 * dp }
                    layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, frac)
                })
                if (frac < 0.99f) barWrap.addView(View(context).apply { layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, 1f - frac) })
                addView(barWrap)

                val btns = makeButtonRow()
                btns.addView(makeBtn(if (state.timer.isPaused) "Resume" else "Pause", BloopColors.DAY_ACCENT_VIOLET, Color.WHITE) {
                    hub.timerEngine.pauseOrResume()
                }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = (5 * dp).toInt() })
                btns.addView(makeBtn("Finish", BloopColors.withAlpha(accent, 0.28f), accent) {
                    hub.timerEngine.completeNow()
                }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = (5 * dp).toInt() })
                btns.addView(makeBtn("×", 0x22FFFFFF, BloopColors.ISLAND_TEXT_MUTED) { hub.timerEngine.cancel() })
                addView(btns)
            }
            "music" -> {
                val m = state.media
                addView(TextView(context).apply {
                    text = m?.title.orEmpty()
                    setTextColor(Color.WHITE)
                    textSize = 13f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    typeface = BloopTypefaces.fredokaBold(context)
                    layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = (3 * dp).toInt() }
                })
                addView(TextView(context).apply {
                    text = m?.artist.orEmpty()
                    setTextColor(BloopColors.ISLAND_TEXT_MUTED)
                    textSize = 10.2f
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                    typeface = BloopTypefaces.montserratMedium(context)
                })
                val btns = makeButtonRow()
                btns.addView(makeBtn("Prev", 0x22FFFFFF, Color.WHITE) { hub.mediaBridge.previous() },
                    LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = (5 * dp).toInt() })
                btns.addView(makeBtn(if (m?.isPlaying == true) "Pause" else "Play", Color.WHITE, BloopColors.ISLAND_CORE) {
                    hub.mediaBridge.togglePlayPause()
                }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = (5 * dp).toInt() })
                btns.addView(makeBtn("Next", 0x22FFFFFF, Color.WHITE) { hub.mediaBridge.next() },
                    LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                addView(btns)
            }
            "ambient" -> {
                addView(TextView(context).apply {
                    text = state.ambientSound.label
                    setTextColor(Color.WHITE)
                    textSize = 16f
                    typeface = BloopTypefaces.fredokaBold(context)
                })
                addView(TextView(context).apply {
                    text = state.ambientSound.tagline
                    setTextColor(BloopColors.ISLAND_TEXT_MUTED)
                    textSize = 10.2f
                    typeface = BloopTypefaces.montserratMedium(context)
                })
                val btns = makeButtonRow()
                btns.addView(makeBtn("Stop Sound", 0x26FFFFFF, Color.WHITE) { hub.ambientEngine.stop() },
                    LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                addView(btns)
            }
            "sleep" -> {
                addView(TextView(context).apply {
                    text = state.sleepTimer.compactFormatted()
                    setTextColor(Color.WHITE)
                    textSize = 20f
                    typeface = BloopTypefaces.fredokaBold(context)
                })
                addView(TextView(context).apply {
                    text = "Auto-pauses music & soundscape"
                    setTextColor(BloopColors.ISLAND_TEXT_MUTED)
                    textSize = 10f
                    typeface = BloopTypefaces.montserratMedium(context)
                })
                val btns = makeButtonRow()
                btns.addView(makeBtn("Cancel Timer", 0x26FFFFFF, Color.WHITE) { hub.timerEngine.cancelSleepTimer() },
                    LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                addView(btns)
            }
            else -> {
                val snap = hub.repository.snapshot.value
                val goal = hub.repository.store.current.water.dailyGoalGlasses
                addView(TextView(context).apply {
                    text = "Did you drink water?"
                    setTextColor(Color.WHITE)
                    textSize = 13f
                    typeface = BloopTypefaces.fredokaBold(context)
                    layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = (3 * dp).toInt() }
                })
                addView(TextView(context).apply {
                    text = "${snap.todayWaterGlasses} / $goal glasses today"
                    setTextColor(BloopColors.ISLAND_TEXT_MUTED)
                    textSize = 10.2f
                    typeface = BloopTypefaces.montserratMedium(context)
                })
                val btns = makeButtonRow()
                btns.addView(makeBtn("Drank!", BloopColors.HYDRATE_SKY, BloopColors.ISLAND_CORE) {
                    hub.timerEngine.confirmWater()
                }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = (6 * dp).toInt() })
                btns.addView(makeBtn("Snooze", 0x22FFFFFF, Color.WHITE) {
                    hub.timerEngine.snoozeWater(15)
                }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
                addView(btns)
            }
        }
    }

    private fun makeButtonRow(): LinearLayout = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = (8 * dp).toInt() }
    }

    private fun makeBtn(label: String, bg: Int, fg: Int, onClick: () -> Unit): TextView = TextView(context).apply {
        text = label
        setTextColor(fg)
        textSize = 10.2f
        gravity = Gravity.CENTER
        typeface = BloopTypefaces.montserratBold(context)
        background = GradientDrawable().apply { setColor(bg); cornerRadius = 12 * dp }
        setPadding((10 * dp).toInt(), (5 * dp).toInt(), (10 * dp).toInt(), (5 * dp).toInt())
        setOnClickListener { onClick() }
    }
}
