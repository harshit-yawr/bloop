package com.bloop.core.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class StreakAndBackupTest {

    @Test
    fun `streak counts consecutive days including yesterday if today empty`() {
        val today = LocalDate.of(2026, 4, 15)
        val days = listOf("2026-04-14", "2026-04-13", "2026-04-12", "2026-04-10")
        assertEquals(3, computeStreakDays(days, today))
    }

    @Test
    fun `streak returns 0 when gap exceeds 1 day`() {
        val today = LocalDate.of(2026, 4, 15)
        val days = listOf("2026-04-13", "2026-04-12")
        assertEquals(0, computeStreakDays(days, today))
    }

    @Test
    fun `backup bundle round-trips settings, flowers, habits, and notes`() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val bundle = BloopBackupBundle(
            schemaVersion = 2,
            exportedAtMs = 1_700_000_000_000L,
            settings = BloopSettings(
                coatId = "peach",
                hatId = "wizard",
                personality = PersonalityMode.BOOKWORM,
                ambientSound = AmbientSoundMode.RAIN,
                ambientVolume = 60,
                focus = FocusConfig(pomodoroEnabled = true, defaultMinutes = 30, shortBreakMinutes = 6, longBreakMinutes = 18)
            ),
            flowers = listOf(GardenFlowerRecord(1, "sakura", "Study", 45, 1_700_000_000_000L, "2026-04-15")),
            quickNotes = listOf(QuickNoteRecord(1, "Revise math", 1_700_000_000_000L, false)),
            habits = listOf(HabitRecord(1, "Stretch 5m", "∿", 1_700_000_000_000L)),
            habitLogs = listOf(HabitLogRecord(1, "2026-04-15"))
        )
        val raw = json.encodeToString(bundle)
        val decoded = json.decodeFromString<BloopBackupBundle>(raw)
        assertEquals("peach", decoded.settings.coatId)
        assertEquals("wizard", decoded.settings.hatId)
        assertEquals(PersonalityMode.BOOKWORM, decoded.settings.personality)
        assertEquals(AmbientSoundMode.RAIN, decoded.settings.ambientSound)
        assertEquals(60, decoded.settings.ambientVolume)
        assertTrue(decoded.settings.focus.pomodoroEnabled)
        assertEquals(1, decoded.flowers.size)
        assertEquals(1, decoded.habits.size)
        assertEquals(1, decoded.habitLogs.size)
        assertEquals("Revise math", decoded.quickNotes.first().text)
    }

    @Test
    fun `legacy backup json without habits restores cleanly`() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; coerceInputValues = true }
        val legacy = """{"schemaVersion":1,"exportedAtMs":1000,"settings":{"coatId":"sky","soundsEnabled":false,"hapticsEnabled":false}}"""
        val decoded = json.decodeFromString<BloopBackupBundle>(legacy)
        assertEquals("sky", decoded.settings.coatId)
        assertTrue(decoded.habits.isEmpty())
        assertEquals(AmbientSoundMode.OFF, decoded.settings.ambientSound)
    }
}
