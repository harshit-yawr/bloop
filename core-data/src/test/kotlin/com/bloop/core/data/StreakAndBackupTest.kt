package com.bloop.core.data

import com.bloop.sprites.GardenFlowerKind
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class StreakAndBackupTest {
    @Test
    fun computesConsecutiveStreakIncludingYesterdayFallback() {
        val today = LocalDate.of(2026, 12, 23)
        assertEquals(3, computeStreakDays(listOf("2026-12-23", "2026-12-22", "2026-12-21", "2026-12-19"), today))
        assertEquals(2, computeStreakDays(listOf("2026-12-22", "2026-12-21", "2026-12-19"), today))
        assertEquals(0, computeStreakDays(listOf("2026-12-20"), today))
    }

    @Test
    fun backupBundleRoundTripsCleanly() {
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val bundle = BloopBackupBundle(
            schemaVersion = 1,
            exportedAtMs = 123456L,
            settings = BloopSettings(coatId = "sakura", hatId = "wizard", onboardingComplete = true),
            flowers = listOf(GardenFlowerRecord(1, "sunflower", "Maths", 25, 123L, "2026-12-23")),
            quickNotes = listOf(QuickNoteRecord(1, "Drink water", 123L, false))
        )
        val encoded = json.encodeToString(bundle)
        val decoded = json.decodeFromString<BloopBackupBundle>(encoded)
        assertEquals("sakura", decoded.settings.coatId)
        assertEquals("wizard", decoded.settings.hatId)
        assertEquals(1, decoded.flowers.size)
        assertEquals("Drink water", decoded.quickNotes.first().text)
    }

    @Test
    fun focusDurationMapsToExpectedFlowerTier() {
        assertEquals(GardenFlowerKind.SPROUT, GardenFlowerKind.fromFocusMinutes(2))
        assertEquals(GardenFlowerKind.DAISY, GardenFlowerKind.fromFocusMinutes(10))
        assertEquals(GardenFlowerKind.SUNFLOWER, GardenFlowerKind.fromFocusMinutes(25))
        assertEquals(GardenFlowerKind.MOONFLOWER, GardenFlowerKind.fromFocusMinutes(60))
    }

    @Test
    fun legacySettingsJsonLoadsWithSafeNewDefaults() {
        val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
        val decoded = json.decodeFromString<BloopSettings>("""{"schemaVersion":1,"coatId":"butter"}""")
        assertEquals("butter", decoded.coatId)
        assertEquals(true, decoded.interceptSystemNotifications)
        assertEquals(true, decoded.showDeckBadge)
        assertEquals(false, decoded.cancelBlockedSystemNotifications)
        assertEquals(true, "com.discord" in decoded.lockedContentPackages)
        assertEquals(emptyList<String>(), decoded.blockedKeywords)
        assertEquals(true, decoded.notificationSoundsEnabled)
        assertEquals(7, DailyNotifStats("2026-12-23", chats = 4, emails = 2, otps = 1, alerts = 0, blocked = 3).totalReceived)
    }
}
