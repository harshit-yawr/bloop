package com.bloop.core.system

import com.bloop.core.data.AmbientSoundMode
import com.bloop.core.data.BloopSettings
import com.bloop.sprites.MascotState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IslandEventBusTest {

    private fun sampleMedia(playing: Boolean) = MediaSnapshot(
        sessionTag = "spotify",
        packageName = "com.spotify.music",
        title = "Midnight Rain",
        artist = "Lo-Fi",
        isPlaying = playing,
        positionMs = 10_000L,
        durationMs = 180_000L,
        sampledAtMs = System.currentTimeMillis(),
        canSeek = true,
        accentColor = 0xFF8F75FF.toInt(),
        albumArt = null,
        controller = null
    )

    @Test
    fun `breathing beats focus and music`() {
        val bus = IslandEventBus()
        bus.setMedia(sampleMedia(playing = true), emptyList())
        bus.setTimer(FocusTimerSnapshot(isRunning = true, remainingSeconds = 600, totalSeconds = 1500))
        bus.setBreathing(BreathingSnapshot(active = true, phase = BreathingPhase.INHALE))
        assertTrue(bus.state.value.headline is IslandHeadline.Breathing)
    }

    @Test
    fun `focus timer beats active music and ambient sound`() {
        val bus = IslandEventBus()
        bus.setMedia(sampleMedia(playing = true), emptyList())
        bus.setAmbientSound(AmbientSoundMode.RAIN)
        bus.setTimer(FocusTimerSnapshot(isRunning = true, remainingSeconds = 1200, totalSeconds = 1500))
        assertTrue(bus.state.value.headline is IslandHeadline.Focus)
    }

    @Test
    fun `playing music beats ambient sound and water nudge`() {
        val bus = IslandEventBus()
        bus.setWaterDue(true)
        bus.setAmbientSound(AmbientSoundMode.BROWN_NOISE)
        bus.setMedia(sampleMedia(playing = true), emptyList())
        assertTrue(bus.state.value.headline is IslandHeadline.Media)
    }

    @Test
    fun `ambient sound and sleep timer surface when music paused`() {
        val bus = IslandEventBus()
        bus.setMedia(sampleMedia(playing = false), emptyList())
        bus.setSleepTimer(SleepTimerSnapshot(isRunning = true, remainingSeconds = 900, totalSeconds = 900))
        assertTrue(bus.state.value.headline is IslandHeadline.SleepTimer)

        bus.setAmbientSound(AmbientSoundMode.CAMPFIRE)
        assertEquals(IslandHeadline.Ambient(AmbientSoundMode.CAMPFIRE), bus.state.value.headline)
    }

    @Test
    fun `water nudge yields back to steady charging once confirmed`() {
        val bus = IslandEventBus()
        bus.updateDevice { it.copy(isCharging = true, batteryPercent = 72) }
        bus.setWaterDue(true)
        assertEquals(IslandHeadline.WaterDue, bus.state.value.headline)

        bus.setWaterDue(false)
        assertEquals(IslandHeadline.Charging(72), bus.state.value.headline)
    }

    @Test
    fun `pomodoro state machine cycles 4 sessions into long break`() {
        val s1 = FocusTimerEngine.nextPomodoroStep("FOCUS", 0, 25, 5, 15)
        assertEquals("SHORT_BREAK", s1.phase)
        assertEquals(5, s1.minutes)
        assertEquals(1, s1.nextCycleIndex)

        val f2 = FocusTimerEngine.nextPomodoroStep(s1.phase, s1.nextCycleIndex, 25, 5, 15)
        assertEquals("FOCUS", f2.phase)
        assertEquals("Focus 2/4", f2.label)
        assertEquals(1, f2.nextCycleIndex)

        val longB = FocusTimerEngine.nextPomodoroStep("FOCUS", 3, 25, 5, 15)
        assertEquals("LONG_BREAK", longB.phase)
        assertEquals(15, longB.minutes)
        assertEquals(0, longB.nextCycleIndex)
    }

    @Test
    fun `ambient volume clamps safely and rain triggers umbrella mascot`() {
        assertEquals(5, AmbientSoundEngine.normalizeVolume(0))
        assertEquals(100, AmbientSoundEngine.normalizeVolume(180))
        assertEquals(45, AmbientSoundEngine.normalizeVolume(45))

        val st = IslandState(ambientSound = AmbientSoundMode.RAIN)
        assertEquals(MascotState.RAIN_UMBRELLA, CompanionBrain.resolveMascotState(st, BloopSettings()))
    }

    @Test
    fun `deep link router parses automation uris cleanly`() {
        val focus = DeepLinkRouter.parse("bloop://focus?min=45&label=Deep+Work&ambient=rain") as BloopDeepLinkCommand.Focus
        assertEquals(45, focus.minutes)
        assertEquals("Deep Work", focus.label)
        assertEquals(AmbientSoundMode.RAIN, focus.ambient)

        val sleep = DeepLinkRouter.parse("bloop://sleep?min=30&ambient=brown") as BloopDeepLinkCommand.Sleep
        assertEquals(30, sleep.minutes)
        assertEquals(AmbientSoundMode.BROWN_NOISE, sleep.ambient)

        val note = DeepLinkRouter.parse("bloop://note?text=Buy+milk") as BloopDeepLinkCommand.Note
        assertEquals("Buy milk", note.text)

        assertEquals(BloopDeepLinkCommand.Water, DeepLinkRouter.parse("bloop://water"))
        assertEquals(BloopDeepLinkCommand.Summon, DeepLinkRouter.parse("bloop://summon"))
        assertEquals(BloopDeepLinkCommand.Power(null), DeepLinkRouter.parse("bloop://power"))
        assertEquals(BloopDeepLinkCommand.Power(false), DeepLinkRouter.parse("bloop://power?on=false"))
        assertEquals(BloopDeepLinkCommand.Power(true), DeepLinkRouter.parse("bloop://power?on=on"))
        assertEquals(null, DeepLinkRouter.parse("https://example.com/focus"))
        assertEquals(null, DeepLinkRouter.parse("bloop://note?text="))
    }
}
