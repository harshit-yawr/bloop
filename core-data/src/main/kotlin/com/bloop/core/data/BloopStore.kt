package com.bloop.core.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream

/**
 * Atomic, crash-safe JSON preferences store with .bak recovery and in-memory StateFlow.
 * Never throws on corrupt or legacy disk state: recovers gracefully to clean v2 defaults.
 */
class BloopStore(context: Context) {
    private val dir = File(context.filesDir, "bloop").apply { mkdirs() }
    private val primaryFile = File(dir, "settings.json")
    private val backupFile = File(dir, "settings.json.bak")
    private val tempFile = File(dir, "settings.json.tmp")
    private val lock = Any()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = false
        coerceInputValues = true
    }

    private val _settings = MutableStateFlow(loadInitial())
    val settings: StateFlow<BloopSettings> = _settings.asStateFlow()

    val current: BloopSettings get() = _settings.value

    fun update(transform: (BloopSettings) -> BloopSettings) {
        synchronized(lock) {
            val next = sanitize(transform(_settings.value))
            if (next == _settings.value) return
            _settings.value = next
            persistLocked(next)
        }
    }

    fun replace(newSettings: BloopSettings) {
        synchronized(lock) {
            val clean = sanitize(newSettings)
            _settings.value = clean
            persistLocked(clean)
        }
    }

    private fun loadInitial(): BloopSettings {
        tryRead(primaryFile)?.let { return sanitize(it) }
        tryRead(backupFile)?.let { recovered ->
            persistLocked(recovered)
            return sanitize(recovered)
        }
        return BloopSettings()
    }

    private fun tryRead(file: File): BloopSettings? {
        if (!file.exists() || file.length() == 0L || file.length() > MAX_SETTINGS_BYTES) return null
        return runCatching {
            json.decodeFromString<BloopSettings>(file.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    private fun persistLocked(value: BloopSettings) {
        runCatching {
            val payload = json.encodeToString(value).toByteArray(Charsets.UTF_8)
            FileOutputStream(tempFile).use { fos ->
                fos.write(payload)
                fos.fd.sync()
            }
            if (primaryFile.exists()) {
                primaryFile.copyTo(backupFile, overwrite = true)
            }
            if (!tempFile.renameTo(primaryFile)) {
                tempFile.copyTo(primaryFile, overwrite = true)
                tempFile.delete()
            }
        }
    }

    private fun sanitize(s: BloopSettings): BloopSettings {
        val pages = (listOf(DeckPage.PULSE) + s.enabledPages).distinct().sortedBy { it.ordinal }
        val presets = s.focus.presets.filter { it in 1..240 }.distinct().sorted().ifEmpty { listOf(15, 25, 45, 60) }
        val migratedSounds = if (!s.oledV3Migrated) false else s.soundsEnabled
        val migratedHaptics = if (!s.oledV3Migrated) false else s.hapticsEnabled
        val migratedTheme = if (!s.oledV3Migrated) ThemeMode.NIGHT else s.themeMode
        val migratedCutout = if (!s.oledV3Migrated) {
            s.cutout.copy(
                placementMode = IslandPlacementMode.WRAP_CUTOUT,
                offsetYdp = 5f,
                collapsedWidthDp = 148f,
                collapsedHeightDp = 32f,
                cameraGapDp = 36f,
                cornerRadiusDp = 18f,
                autoSeededFromInsets = false
            )
        } else s.cutout
        val phase = when (s.focus.pomodoroPhase) {
            "FOCUS", "SHORT_BREAK", "LONG_BREAK" -> s.focus.pomodoroPhase
            else -> "FOCUS"
        }
        return s.copy(
            schemaVersion = 2,
            enabledPages = pages,
            waterLevel = s.waterLevel.coerceIn(30, 80),
            ambientVolume = s.ambientVolume.coerceIn(5, 100),
            themeMode = migratedTheme,
            soundsEnabled = migratedSounds,
            hapticsEnabled = migratedHaptics,
            sensoryV2Migrated = true,
            oledV3Migrated = true,
            cutout = migratedCutout.copy(
                collapsedWidthDp = migratedCutout.collapsedWidthDp.coerceIn(96f, 300f),
                collapsedHeightDp = migratedCutout.collapsedHeightDp.coerceIn(26f, 64f),
                cameraGapDp = migratedCutout.cameraGapDp.coerceIn(0f, 110f),
                cornerRadiusDp = migratedCutout.cornerRadiusDp.coerceIn(10f, 36f),
                offsetXdp = migratedCutout.offsetXdp.coerceIn(-160f, 160f),
                offsetYdp = migratedCutout.offsetYdp.coerceIn(0f, 96f)
            ),
            summonedScaleDp = s.summonedScaleDp.coerceIn(44, 112),
            water = s.water.copy(
                intervalMinutes = s.water.intervalMinutes.coerceIn(15, 240),
                dailyGoalGlasses = s.water.dailyGoalGlasses.coerceIn(1, 24),
                startMinutesOfDay = s.water.startMinutesOfDay.coerceIn(0, 1439),
                endMinutesOfDay = s.water.endMinutesOfDay.coerceIn(0, 1439)
            ),
            focus = s.focus.copy(
                defaultMinutes = s.focus.defaultMinutes.coerceIn(1, 240),
                shortBreakMinutes = s.focus.shortBreakMinutes.coerceIn(1, 60),
                longBreakMinutes = s.focus.longBreakMinutes.coerceIn(5, 60),
                pomodoroCycleCount = s.focus.pomodoroCycleCount.coerceIn(0, 3),
                pomodoroPhase = phase,
                presets = presets
            ),
            calendar = s.calendar.copy(
                meetingLeadMinutes = s.calendar.meetingLeadMinutes.coerceIn(1, 60)
            ),
            pinnedAppPackages = s.pinnedAppPackages.distinct().take(6)
        )
    }

    companion object {
        private const val MAX_SETTINGS_BYTES = 512 * 1024L
    }
}
