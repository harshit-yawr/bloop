package com.bloop.core.system

import com.bloop.core.data.AmbientSoundMode
import java.net.URI
import java.net.URLDecoder

sealed interface BloopDeepLinkCommand {
    data class Focus(val minutes: Int, val label: String, val ambient: AmbientSoundMode?) : BloopDeepLinkCommand
    data class Stopwatch(val label: String) : BloopDeepLinkCommand
    data object Pomodoro : BloopDeepLinkCommand
    data object Water : BloopDeepLinkCommand
    data object Breathe : BloopDeepLinkCommand
    data class Ambient(val mode: AmbientSoundMode) : BloopDeepLinkCommand
    data class Sleep(val minutes: Int, val ambient: AmbientSoundMode?) : BloopDeepLinkCommand
    data object Summon : BloopDeepLinkCommand
    data class Power(val enabled: Boolean?) : BloopDeepLinkCommand // null = toggle
    data class Note(val text: String) : BloopDeepLinkCommand
    data class Media(val action: String) : BloopDeepLinkCommand
}

/**
 * Pure parser & dispatcher for `bloop://` automation URIs.
 * Lets Tasker, MacroDroid, NFC tags, Samsung Modes & Routines, and shortcuts drive Bloop directly.
 */
object DeepLinkRouter {
    val sampleAutomations: List<Pair<String, String>> = listOf(
        "Study (25m + Rain)" to "bloop://focus?min=25&label=Study&ambient=rain",
        "Log +1 Water" to "bloop://water",
        "Bedtime (30m + Brown)" to "bloop://sleep?min=30&ambient=brown",
        "Start Pomodoro" to "bloop://pomodoro",
        "Toggle Bloop Pet" to "bloop://summon",
        "Toggle Bloop ON / OFF" to "bloop://power",
        "Toggle Rain Audio" to "bloop://ambient?mode=rain",
        "Play / Pause Music" to "bloop://media?action=toggle"
    )

    fun parse(rawUri: String): BloopDeepLinkCommand? = runCatching {
        val uri = URI(rawUri.trim())
        if (!uri.scheme.equals("bloop", ignoreCase = true)) return null
        val host = uri.host?.lowercase().orEmpty()
        val params = parseQuery(uri.rawQuery)

        when (host) {
            "focus" -> BloopDeepLinkCommand.Focus(
                minutes = params["min"]?.toIntOrNull()?.coerceIn(1, 240) ?: 25,
                label = params["label"]?.takeIf { it.isNotBlank() }?.take(32) ?: "Focus",
                ambient = params["ambient"]?.let(::parseAmbient)
            )
            "stopwatch" -> BloopDeepLinkCommand.Stopwatch(
                label = params["label"]?.takeIf { it.isNotBlank() }?.take(32) ?: "Stopwatch"
            )
            "pomodoro" -> BloopDeepLinkCommand.Pomodoro
            "water" -> BloopDeepLinkCommand.Water
            "breathe" -> BloopDeepLinkCommand.Breathe
            "ambient" -> BloopDeepLinkCommand.Ambient(
                mode = params["mode"]?.let(::parseAmbient) ?: AmbientSoundMode.RAIN
            )
            "sleep" -> BloopDeepLinkCommand.Sleep(
                minutes = params["min"]?.toIntOrNull()?.coerceIn(1, 180) ?: 30,
                ambient = params["ambient"]?.let(::parseAmbient)
            )
            "summon" -> BloopDeepLinkCommand.Summon
            "power" -> BloopDeepLinkCommand.Power(
                enabled = when (params["on"]?.lowercase()) {
                    "true", "1", "on" -> true
                    "false", "0", "off" -> false
                    else -> null
                }
            )
            "note" -> {
                val txt = params["text"]?.trim().orEmpty()
                if (txt.isEmpty()) null else BloopDeepLinkCommand.Note(txt.take(280))
            }
            "media" -> BloopDeepLinkCommand.Media(params["action"]?.lowercase() ?: "toggle")
            else -> null
        }
    }.getOrNull()

    fun execute(hub: BloopSystemHub, cmd: BloopDeepLinkCommand): String = when (cmd) {
        is BloopDeepLinkCommand.Focus -> {
            hub.timerEngine.start(cmd.minutes, cmd.label)
            cmd.ambient?.let { hub.ambientEngine.setMode(it) }
            "Started ${cmd.minutes}m ${cmd.label}"
        }
        is BloopDeepLinkCommand.Stopwatch -> {
            hub.timerEngine.startStopwatch(cmd.label)
            "Stopwatch started"
        }
        BloopDeepLinkCommand.Pomodoro -> {
            hub.timerEngine.startPomodoro()
            "Pomodoro started"
        }
        BloopDeepLinkCommand.Water -> {
            hub.timerEngine.confirmWater()
            "Logged +1 water"
        }
        BloopDeepLinkCommand.Breathe -> {
            hub.timerEngine.startBreathing()
            "Breathing guide started"
        }
        is BloopDeepLinkCommand.Ambient -> {
            if (cmd.mode == AmbientSoundMode.OFF) hub.ambientEngine.stop() else hub.ambientEngine.toggle(cmd.mode)
            "Sound: ${cmd.mode.label}"
        }
        is BloopDeepLinkCommand.Sleep -> {
            hub.timerEngine.startSleepTimer(cmd.minutes)
            cmd.ambient?.let { hub.ambientEngine.setMode(it) }
            "Sleep timer set for ${cmd.minutes}m"
        }
        BloopDeepLinkCommand.Summon -> {
            hub.onSummonToggleRequested?.invoke()
            "Toggled Bloop pet"
        }
        is BloopDeepLinkCommand.Power -> {
            val next = cmd.enabled ?: !hub.repository.store.current.islandEnabled
            hub.repository.store.update { it.copy(islandEnabled = next) }
            if (next) "Bloop turned ON" else "Bloop turned OFF"
        }
        is BloopDeepLinkCommand.Note -> {
            hub.repository.addQuickNote(cmd.text)
            "Saved note to Bloop"
        }
        is BloopDeepLinkCommand.Media -> {
            when (cmd.action) {
                "play", "pause", "toggle" -> hub.mediaBridge.togglePlayPause()
                "next" -> hub.mediaBridge.next()
                "prev", "previous" -> hub.mediaBridge.previous()
            }
            "Media: ${cmd.action}"
        }
    }

    private fun parseAmbient(raw: String): AmbientSoundMode? = when (raw.trim().lowercase()) {
        "off", "mute", "stop" -> AmbientSoundMode.OFF
        "rain" -> AmbientSoundMode.RAIN
        "brown", "brown_noise", "noise" -> AmbientSoundMode.BROWN_NOISE
        "fire", "campfire" -> AmbientSoundMode.CAMPFIRE
        "wind", "breeze" -> AmbientSoundMode.WIND
        else -> null
    }

    private fun parseQuery(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split('&').mapNotNull { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) null
            else {
                val k = URLDecoder.decode(pair.substring(0, idx), "UTF-8").lowercase()
                val v = URLDecoder.decode(pair.substring(idx + 1), "UTF-8")
                k to v
            }
        }.toMap()
    }
}
