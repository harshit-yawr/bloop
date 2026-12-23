package com.bloop.core.system

import com.bloop.core.data.PriorityRules
import com.bloop.core.data.IslandActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandEventBusTest {
    @Test
    fun perAppCopiesOverrideDefaultAndNeverRemoveLockedAlerts() {
        val prefs = com.bloop.core.data.BloopSettings(keepAndroidByApp = mapOf("other" to false, "com.whatsapp" to true))
        val awake = DeviceStatus(isScreenOn = true, isLocked = false)
        assertTrue(shouldKeepInIslandOnly(prefs, awake, "other", true, true, 200))
        assertTrue(!shouldKeepInIslandOnly(prefs, awake, "com.whatsapp", true, true, 200))
        assertTrue(!shouldKeepInIslandOnly(prefs.copy(interceptSystemNotifications = true), awake, "com.whatsapp", true, true, 200))
        assertTrue(!shouldKeepInIslandOnly(prefs, awake, "unconfigured", true, true, 200))
        assertTrue(!shouldKeepInIslandOnly(prefs, awake.copy(isLocked = true), "other", true, true, 200))
        assertTrue(!shouldKeepInIslandOnly(prefs, awake.copy(isScreenOn = false), "other", true, true, 200))
        assertTrue(!shouldKeepInIslandOnly(prefs, awake, "other", true, false, 200))
        assertTrue(!shouldKeepInIslandOnly(prefs, awake, "other", true, true, 20000))
    }

    @Test
    fun burstKeepsLatestVersionAndDrainsWithoutReplaying() {
        val bus = IslandEventBus()
        val now = System.currentTimeMillis()
        repeat(120) { i ->
            bus.upsertChat(ChatThreadEvent("thread-${i % 8}", "com.whatsapp", "WhatsApp", "A",
                false, "Message $i", emptyList(), now - 120 + i, null, null, null))
        }
        val state = bus.state.value
        assertEquals(8, state.chats.size)
        val seen = mutableMapOf<String, Long>()
        repeat(8) { index ->
            val item = (state.freshPreview(now + index * 1800L, seen) as IslandHeadline.Chat).event
            assertEquals("Message ${119 - index}", item.latestText)
            seen[item.key] = item.timestampMs
        }
        assertNull(state.freshPreview(now + 14400L, seen))
    }

    @Test
    fun onlyAndroidAlertsWhileLockedOrScreenOff() {
        for (screen in listOf(false, true)) for (locked in listOf(false, true)) {
            val device = DeviceStatus(isScreenOn = screen, isLocked = locked)
            assertEquals(screen && !locked, device.canPreviewNotifications)
        }
    }

    @Test
    fun priorityReordersLiveItemsAndRepairsDuplicateEntries() {
        val bus = IslandEventBus()
        bus.setTimer(FocusTimerSnapshot(isRunning = true))
        bus.setWaterDue(true)
        assertTrue(bus.state.value.headline is IslandHeadline.Focus)
        bus.setPriority(PriorityRules(listOf(IslandActivity.WATER, IslandActivity.WATER)))
        assertTrue(bus.state.value.headline is IslandHeadline.WaterDue)
        assertEquals(IslandActivity.entries.size, bus.state.value.priority.activities.size)
        bus.setCall(CallEvent("call", "dialer", "A", "Incoming", true, 1L, null, null, null))
        assertTrue(bus.state.value.headline is IslandHeadline.Call)
    }

    @Test
    fun catchUpSurvivesPreviewTimeoutAndWaitsForUnlock() {
        val bus = IslandEventBus()
        bus.updateDevice { it.copy(isScreenOn = false, isLocked = true) }
        val chat = ChatThreadEvent("dm", "com.instagram.android", "Instagram", "A", false,
            "First", emptyList(), 1000L, null, null, null)
        bus.upsertChat(chat)
        bus.upsertChat(chat.copy(latestText = "Second", timestampMs = 1100L))
        bus.upsertAlert(GenericAlertEvent("dismissed", "other", "Other", "X", "", 1200L, null))
        bus.removeByKey("dismissed")
        assertTrue(bus.takeCatchUp().isEmpty())
        bus.updateDevice { it.copy(isScreenOn = true) }
        assertTrue(bus.takeCatchUp().isEmpty())
        bus.updateDevice { it.copy(isLocked = false) }
        assertEquals(mapOf("dm" to 1100L), bus.takeCatchUp())
        assertTrue(bus.takeCatchUp().isEmpty())
        assertEquals("Second", bus.state.value.chats.single().latestText)
    }

    @Test
    fun awakeNotificationDoesNotReappearOnNextUnlock() {
        val bus = IslandEventBus()
        bus.updateDevice { it.copy(isScreenOn = true, isLocked = false) }
        bus.upsertAlert(GenericAlertEvent("awake", "other", "Other", "X", "", 2000L, null))
        bus.clearTransientOnScreenOff()
        bus.updateDevice { it.copy(isScreenOn = true, isLocked = false) }
        assertTrue(bus.takeCatchUp().isEmpty())
    }

    @Test
    fun rapidSameThreadUpdatesReplaceOlderContentEvenDuringNavigation() {
        val now = System.currentTimeMillis()
        val bus = IslandEventBus()
        val ig = ChatThreadEvent("ig", "com.instagram.android", "Instagram", "A", false,
            "First", emptyList(), now - 100, null, null, null)
        bus.setPriority(PriorityRules(listOf(IslandActivity.NAVIGATION)))
        bus.setNav(NavEvent("nav", "100 m", "Left", null, now))
        bus.upsertChat(ig)
        bus.upsertChat(ig.copy(latestText = "Second", timestampMs = now))
        bus.upsertChat(ig)
        val state = bus.state.value
        assertTrue(state.headline is IslandHeadline.Nav)
        val peek = state.freshPreview(now, mapOf("ig" to now - 100)) as IslandHeadline.Chat
        assertEquals("Second", peek.event.latestText)
        assertNull(state.freshPreview(now, mapOf("ig" to now)))
        assertNull(state.freshPreview(now + 16000, emptyMap()))
    }

    @Test
    fun previewOrdersMixedAppsAndDefersToCalls() {
        val now = System.currentTimeMillis()
        val state = IslandState(
            chats = listOf(ChatThreadEvent("chat", "com.whatsapp", "WhatsApp", "A", false,
                "Text", emptyList(), now - 200, null, null, null)),
            alerts = listOf(GenericAlertEvent("ig", "com.instagram.android", "Instagram",
                "A", "New message", now, null))
        )
        assertTrue(state.freshPreview(now, emptyMap()) is IslandHeadline.Chat)
        val pinned = state.copy(priority = PriorityRules(apps = listOf("com.instagram.android")))
        assertTrue(pinned.freshPreview(now, emptyMap()) is IslandHeadline.General)
        assertEquals("ig", pinned.nowItems().first().alert.key)
        assertTrue(pinned.freshPreview(now, mapOf("ig" to now)) is IslandHeadline.Chat)
        val call = CallEvent("call", "dialer", "B", "Incoming", true, now, null, null, null)
        assertNull(state.copy(activeCall = call).freshPreview(now, emptyMap()))
    }

    @Test
    fun nowIncludesEveryAppAndKeepsOtherThreadsWhenOneIsCleared() {
        val bus = IslandEventBus()
        fun chat(key: String, pkg: String, time: Long) = ChatThreadEvent(
            key, pkg, pkg, "Sender", false, "Message", emptyList(), time,
            null, null, null, isLockedContent = key == "ig"
        )
        bus.upsertChat(chat("wa1", "com.whatsapp", 1000))
        bus.upsertChat(chat("wa2", "com.whatsapp", 2000))
        bus.upsertChat(chat("ig", "com.instagram.android", 5000))
        bus.upsertEmail(EmailEvent("mail", "other.mail", "A", "Subject", "", 3000, false, null, null, null, null, null))
        bus.upsertAlert(GenericAlertEvent("alert", "other.app", "App", "Title", "", 4000, null))
        bus.updateDevice { it.copy(foregroundPackage = "com.whatsapp") }
        val items = bus.state.value.nowItems()
        assertEquals(listOf("ig", "wa2", "wa1", "mail", "alert"), items.map { it.alert.key })
        assertTrue(items.first().alert.isLockedContent)
        bus.removeByKey("wa2")
        assertEquals(listOf("ig", "wa1", "mail", "alert"), bus.state.value.nowItems().map { it.alert.key })
    }

    @Test
    fun expiringPatPreservesLongerSipReaction() {
        val bus = IslandEventBus()
        bus.triggerCelebration(1200L)
        bus.triggerWaterSip(1800L)
        val before = bus.state.value
        bus.pruneExpired(before.lastCelebrationUntilMs)
        assertEquals(0L, bus.state.value.lastCelebrationUntilMs)
        assertEquals(before.lastWaterSipUntilMs, bus.state.value.lastWaterSipUntilMs)
        bus.pruneExpired(before.lastWaterSipUntilMs)
        assertEquals(0L, bus.state.value.lastWaterSipUntilMs)
    }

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

        // After 6s peek expires, old chat stays in Comms list while headline returns to Charging!
        bus.upsertChat(
            ChatThreadEvent("c:old", "com.whatsapp", "WhatsApp", "Old", false, "Stale", emptyList(), now - 15_000L, null, null, null)
        )
        bus.removeByKey("c:1")
        assertEquals(IslandHeadline.Charging(54), bus.state.value.headline)
        assertTrue(bus.state.value.chats.any { it.key == "c:old" })
    }
}
