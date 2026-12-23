package com.bloop.core.data

import kotlinx.serialization.Serializable

@Serializable
enum class WaterPalette(val label: String, val crest: Int, val middle: Int, val deep: Int) {
    TIDE("Tide", 0xFF64FFE1.toInt(), 0xFF128EF2.toInt(), 0xFF311273.toInt()),
    JADE("Jade", 0xFFB4FC88.toInt(), 0xFF0AC49F.toInt(), 0xFF063361.toInt()),
    IRIS("Iris", 0xFFF795FF.toInt(), 0xFFAC38BA.toInt(), 0xFF351567.toInt()),
    CORAL("Coral", 0xFFFF9978.toInt(), 0xFFF03469.toInt(), 0xFF501777.toInt()),
    HONEY("Honey", 0xFFFFE769.toInt(), 0xFFFF8C08.toInt(), 0xFFAC2705.toInt()),
    DUSK("Dusk", 0xFF8CEBFF.toInt(), 0xFF7179E9.toInt(), 0xFF3A165E.toInt())
}

@Serializable
enum class DeckPage(val label: String) {
    PULSE("Pulse"),
    MEDIA("Media"),
    DAY("Day"),
    TOOLS("Tools")
}

@Serializable
enum class AmbientSoundMode(val label: String, val tagline: String) {
    OFF("Off", "Quiet room"),
    RAIN("Rain", "Soft filtered drizzle"),
    BROWN_NOISE("Brown", "Deep cozy static blanket"),
    CAMPFIRE("Fire", "Warm ember crackle"),
    WIND("Wind", "Slow evening breeze")
}

@Serializable
enum class PersonalityMode(
    val label: String,
    val tagline: String,
    val idlePauseScale: Float,
    val walkSpeedScale: Float
) {
    BALANCED("Balanced", "Warm, steady, reacts to everything", 1.0f, 1.0f),
    SLEEPY("Sleepy", "Loves naps, cozy yawns, slow blinks", 1.6f, 0.75f),
    PLAYFUL("Playful", "Bouncy hops, quick waves, curious", 0.75f, 1.25f),
    SHY("Shy", "Quiet peeks, soft gestures", 1.35f, 0.85f),
    CURIOUS("Curious", "Explores edges, watches weather", 0.9f, 1.15f),
    BOOKWORM("Bookworm", "Loves focus blocks and calm nights", 1.2f, 0.8f),
    CALM("Calm", "Mindful breathing, gentle reminders", 1.4f, 0.8f),
    MISCHIEVOUS("Mischievous", "Sneaky bounces and fast pivots", 0.8f, 1.3f)
}

@Serializable
enum class TapGestureAction(val label: String) {
    EXPAND_DECK("Expand deck"),
    OPEN_SOURCE_APP("Open active media"),
    PLAY_PAUSE_MEDIA("Play / Pause media"),
    SUMMON_BLOOP("Summon Bloop"),
    NONE("Nothing")
}

@Serializable
enum class WeatherMode(val label: String) {
    OFFLINE_SKY("Offline sky only"),
    AUTO_OPEN_METEO("Live weather (Open-Meteo)"),
    MANUAL_CITY("Manual city")
}

@Serializable
enum class ThemeMode(val label: String) {
    SYSTEM("Follow system"),
    DAY("Warm Day"),
    NIGHT("Midnight Cozy")
}

@Serializable
enum class IslandPlacementMode(val label: String) {
    WRAP_CUTOUT("Wrap Camera"),
    BELOW_CUTOUT("Below Camera")
}

@Serializable
enum class PetViewMode(val label: String) {
    COMPACT("Compact"),
    NORMAL("Normal")
}

@Serializable
data class CutoutConfig(
    val placementMode: IslandPlacementMode = IslandPlacementMode.WRAP_CUTOUT,
    val offsetXdp: Float = 0f,
    val offsetYdp: Float = 5f,
    val collapsedWidthDp: Float = 148f,
    val collapsedHeightDp: Float = 32f,
    val cameraGapDp: Float = 36f,
    val cornerRadiusDp: Float = 18f,
    val alwaysShowEyesWhenIdle: Boolean = true,
    val autoSeededFromInsets: Boolean = false
)

@Serializable
data class WaterConfig(
    val enabled: Boolean = true,
    val intervalMinutes: Int = 60,
    val startMinutesOfDay: Int = 9 * 60,
    val endMinutesOfDay: Int = 21 * 60,
    val dailyGoalGlasses: Int = 8,
    val persistentPrompt: Boolean = true,
    val lastConfirmedEpochMs: Long = 0L,
    val snoozedUntilEpochMs: Long = 0L
)

@Serializable
data class FocusConfig(
    val defaultMinutes: Int = 25,
    val shortBreakMinutes: Int = 5,
    val longBreakMinutes: Int = 15,
    val pomodoroEnabled: Boolean = false,
    val pomodoroCycleCount: Int = 0, // 0..3 within a 4-session set
    val pomodoroPhase: String = "FOCUS", // FOCUS | SHORT_BREAK | LONG_BREAK
    val presets: List<Int> = listOf(15, 25, 45, 60),
    val bodyDoubleOnIsland: Boolean = true,
    val isStopwatch: Boolean = false,
    val activeEndEpochMs: Long = 0L,
    val activeTotalSeconds: Int = 0,
    val stopwatchStartEpochMs: Long = 0L,
    val stopwatchAccumulatedSeconds: Int = 0,
    val activeLabel: String = "Focus",
    val pausedRemainingSeconds: Int = 0,
    val isPaused: Boolean = false
)

@Serializable
data class SleepSchedule(
    val enabled: Boolean = true,
    val bedtimeMinutes: Int = 23 * 60,
    val wakeMinutes: Int = 7 * 60
)

@Serializable
data class CalendarConfig(
    val enabled: Boolean = true,
    val selectedCalendarIds: Set<Long> = emptySet(),
    val meetingLeadMinutes: Int = 5,
    val showRadialClock: Boolean = true
)

@Serializable
data class WeatherConfig(
    val mode: WeatherMode = WeatherMode.OFFLINE_SKY,
    val cityName: String = "",
    val latitude: Double = 28.6139,
    val longitude: Double = 77.2090,
    val seasonOverride: String? = null // null = auto hemisphere season
)

@Serializable
data class BloopSettings(
    val schemaVersion: Int = 2,
    val onboardingComplete: Boolean = false,
    val islandEnabled: Boolean = true,
    val preferAccessibilityOverlay: Boolean = true,
    val themeMode: ThemeMode = ThemeMode.NIGHT,
    val cutout: CutoutConfig = CutoutConfig(),
    val liquidFlowEnabled: Boolean = true,
    val waterPalette: WaterPalette = WaterPalette.TIDE,
    val waterLevel: Int = 58,
    val reactiveWater: Boolean = true,
    val enabledPages: List<DeckPage> = DeckPage.entries,
    val singleTapAction: TapGestureAction = TapGestureAction.EXPAND_DECK,
    val doubleTapAction: TapGestureAction = TapGestureAction.SUMMON_BLOOP,
    val autoHideInFullscreen: Boolean = true,
    val hideOnLockScreen: Boolean = false,
    val reducedMotion: Boolean = false,
    val soundsEnabled: Boolean = false,
    val hapticsEnabled: Boolean = false,
    val ambientSound: AmbientSoundMode = AmbientSoundMode.OFF,
    val ambientVolume: Int = 45,
    val sensoryV2Migrated: Boolean = true,
    val oledV3Migrated: Boolean = true,
    val coatId: String = "mint",
    val hatId: String = "none",
    val personality: PersonalityMode = PersonalityMode.BALANCED,
    val summonedScaleDp: Int = 64,
    val petViewMode: PetViewMode = PetViewMode.COMPACT,
    val petAutoRoam: Boolean = true,
    val petPerchEdge: String = "BOTTOM", // BOTTOM, LEFT, RIGHT
    val pinnedAppPackages: List<String> = emptyList(),
    // Auto-hide island & pet while these sensitive apps are in the foreground
    val privacyBlocklistPackages: Set<String> = setOf(
        "com.google.android.apps.walletnfcrel",
        "com.phonepe.app",
        "net.one97.paytm",
        "com.google.android.apps.nbu.paisa.user",
        "com.onepassword.android",
        "com.bitwarden.authenticator",
        "com.x8bit.bitwarden"
    ),
    val water: WaterConfig = WaterConfig(),
    val focus: FocusConfig = FocusConfig(),
    val sleep: SleepSchedule = SleepSchedule(),
    val calendar: CalendarConfig = CalendarConfig(),
    val weather: WeatherConfig = WeatherConfig(),
    val moodToday: String = "happy",
    val lastGreetingDayKey: String = ""
)

@Serializable
data class FocusSessionRecord(
    val id: Long = 0,
    val startedAtMs: Long,
    val durationMinutes: Int,
    val label: String,
    val completed: Boolean,
    val dayKey: String
)

@Serializable
data class GardenFlowerRecord(
    val id: Long = 0,
    val flowerKindId: String,
    val label: String,
    val focusMinutes: Int,
    val plantedAtMs: Long,
    val dayKey: String
)

@Serializable
data class HydrationRecord(
    val id: Long = 0,
    val timestampMs: Long,
    val dayKey: String,
    val glasses: Int = 1
)

@Serializable
data class MoodRecord(
    val id: Long = 0,
    val moodId: String,
    val note: String = "",
    val timestampMs: Long,
    val dayKey: String
)

@Serializable
data class QuickNoteRecord(
    val id: Long = 0,
    val text: String,
    val createdAtMs: Long,
    val done: Boolean = false
)

@Serializable
data class HabitRecord(
    val id: Long = 0,
    val title: String,
    val emoji: String = "✦",
    val createdAtMs: Long = 0L
)

@Serializable
data class HabitLogRecord(
    val habitId: Long,
    val dayKey: String
)

@Serializable
data class BloopBackupBundle(
    val schemaVersion: Int = 2,
    val exportedAtMs: Long,
    val settings: BloopSettings,
    val flowers: List<GardenFlowerRecord> = emptyList(),
    val focusSessions: List<FocusSessionRecord> = emptyList(),
    val hydrationLogs: List<HydrationRecord> = emptyList(),
    val moodLogs: List<MoodRecord> = emptyList(),
    val quickNotes: List<QuickNoteRecord> = emptyList(),
    val habits: List<HabitRecord> = emptyList(),
    val habitLogs: List<HabitLogRecord> = emptyList()
)
