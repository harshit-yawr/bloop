package com.bloop.core.system

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandEventBusTest {
    @Test
    fun enforcesPriorityCallOverOtpOverFocusOverMedia() {
        val bus = IslandEventBus()
        val now = System.currentTimeMillis()
        bus.setMedia(
            MediaSnapshot("t", "com.spotify.music", "Lo-Fi", "Artist", true, 0, 180_000, now, true, 0, null, null),
            emptyList()
        )
        assertTrue(bus.state.value.headline is IslandHeadline.Media)

        bus.setTimer(FocusTimerSnapshot(isRunning = true, remainingSeconds = 1200, totalSeconds = 1500))
        assertTrue(bus.state.value.headline is IslandHeadline.Focus)

        bus.setOtp(OtpEvent("otp:1", "482910", "Bank", now, now + 60_000))
        assertTrue(bus.state.value.headline is IslandHeadline.Otp)

        bus.setCall(CallEvent("call:1", "com.android.dialer", "Mom", "Incoming", true, now, null, null, null))
        assertTrue(bus.state.value.headline is IslandHeadline.Call)

        bus.removeByKey("call:1")
        assertTrue(bus.state.value.headline is IslandHeadline.Otp)
    }

    @Test
    fun prunesExpiredOtpCleanly() {
        val bus = IslandEventBus()
        val now = System.currentTimeMillis()
        bus.setOtp(OtpEvent("otp:9", "739201", "Gmail", now - 1000, now + 500))
        bus.pruneExpired(now + 1000)
        assertNull(bus.state.value.activeOtp)
        assertEquals(IslandHeadline.Idle, bus.state.value.headline)
    }

    @Test
    fun chatPeekReturnsToChargingAfterExpiry() {
        val bus = IslandEventBus()
        val now = System.currentTimeMillis()
        bus.updateDevice { it.copy(isCharging = true, batteryPercent = 54, lastChargeBurstMs = 0L) }
        assertEquals(IslandHeadline.Charging(54), bus.state.value.headline)

        // Fresh chat takes over transiently
        bus.upsertChat(
            ChatThreadEvent("c:1", "com.whatsapp", "WhatsApp", "Sam", false, "Hey!", emptyList(), now, null, null, null)
        )
        assertTrue(bus.state.value.headline is IslandHeadline.Chat)
        val delay = bus.nextTransitionDelayMs(now)
        assertTrue("Expected positive transition delay", delay != null && delay in 80L..12_500L)

        // After 12s peek expires, old chat stays in Comms list while headline returns to Charging!
        bus.upsertChat(
            ChatThreadEvent("c:old", "com.whatsapp", "WhatsApp", "Old", false, "Stale", emptyList(), now - 15_000L, null, null, null)
        )
        bus.removeByKey("c:1")
        assertEquals(IslandHeadline.Charging(54), bus.state.value.headline)
        assertTrue(bus.state.value.chats.any { it.key == "c:old" })
    }
}
