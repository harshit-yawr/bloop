package com.bloop.core.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.format.DateTimeFormatter

data class AnalyticsSnapshot(
    val days: Int = 7,
    val focusByDay: Map<String, Int> = emptyMap(),
    val waterByDay: Map<String, Int> = emptyMap(),
    val habitsByDay: Map<String, Int> = emptyMap(),
    val moodCounts: Map<String, Int> = emptyMap(),
    val totalFocusMinutes: Int = 0,
    val totalWaterGlasses: Int = 0,
    val totalHabitChecks: Int = 0,
    val avgFocusPerDay: Int = 0,
    val avgWaterPerDay: Float = 0f,
    val avgHabitsPerDay: Float = 0f,
    val bestDayKey: String = ""
)

data class BloopDashboardSnapshot(
    val todayDayKey: String = todayKey(),
    val todayWaterGlasses: Int = 0,
    val todayFocusMinutes: Int = 0,
    val focusStreakDays: Int = 0,
    val flowers: List<GardenFlowerRecord> = emptyList(),
    val quickNotes: List<QuickNoteRecord> = emptyList(),
    val recentMoods: List<MoodRecord> = emptyList(),
    val weeklyWater: Map<String, Int> = emptyMap(),
    val habits: List<HabitRecord> = emptyList(),
    val todayDoneHabitIds: Set<Long> = emptySet(),
    val habitStreaks: Map<Long, Int> = emptyMap()
) {
    val todayHabitsDone: Int get() = habits.count { it.id in todayDoneHabitIds }
}

fun todayKey(date: LocalDate = LocalDate.now()): String =
    date.format(DateTimeFormatter.ISO_LOCAL_DATE)

fun computeStreakDays(sortedDescDayKeys: List<String>, today: LocalDate = LocalDate.now()): Int {
    val set = sortedDescDayKeys.toHashSet()
    var cursor = if (set.contains(todayKey(today))) today else today.minusDays(1)
    var streak = 0
    while (set.contains(todayKey(cursor))) {
        streak++
        cursor = cursor.minusDays(1)
    }
    return streak
}

/**
 * Single source of truth uniting BloopStore (settings) + BloopDatabase (history/garden/habits/notes).
 */
class BloopRepository(
    val store: BloopStore,
    val db: BloopDatabase
) {
    val settings: StateFlow<BloopSettings> = store.settings

    private val backupJson = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
        prettyPrint = true
        coerceInputValues = true
    }

    private val _snapshot = MutableStateFlow(BloopDashboardSnapshot())
    val snapshot: StateFlow<BloopDashboardSnapshot> = _snapshot.asStateFlow()

    init {
        refreshSnapshot()
    }

    fun refreshSnapshot() {
        val today = LocalDate.now()
        val key = todayKey(today)
        val weekKeys = (6 downTo 0).map { todayKey(today.minusDays(it.toLong())) }
        val focusDays = db.getDistinctFocusDays()
        val habits = db.getHabits()
        val doneToday = db.getDoneHabitIdsForDay(key)
        val habitDays = db.getHabitDaysMap()
        val streaks = habits.associate { h ->
            h.id to computeStreakDays(habitDays[h.id].orEmpty(), today)
        }
        _snapshot.value = BloopDashboardSnapshot(
            todayDayKey = key,
            todayWaterGlasses = db.getTodayWaterGlasses(key),
            todayFocusMinutes = db.getTodayFocusMinutes(key),
            focusStreakDays = computeStreakDays(focusDays, today),
            flowers = db.getRecentFlowers(),
            quickNotes = db.getQuickNotes(),
            recentMoods = db.getRecentMoods(30),
            weeklyWater = db.getHydrationByDay(weekKeys),
            habits = habits,
            todayDoneHabitIds = doneToday,
            habitStreaks = streaks
        )
    }

    fun buildAnalytics(days: Int = 7): AnalyticsSnapshot {
        val safeDays = days.coerceIn(7, 30)
        val today = LocalDate.now()
        val keys = (safeDays - 1 downTo 0).map { todayKey(today.minusDays(it.toLong())) }
        val focusMap = db.getFocusMinutesByDay(keys)
        val waterMap = db.getHydrationByDay(keys)
        val habitsMap = db.getHabitChecksByDay(keys)
        val moodCounts = db.getMoodCountsSince(keys)
        val totalFocus = focusMap.values.sum()
        val totalWater = waterMap.values.sum()
        val totalHabits = habitsMap.values.sum()
        val bestDay = focusMap.maxByOrNull { it.value }?.takeIf { it.value > 0 }?.key.orEmpty()
        return AnalyticsSnapshot(
            days = safeDays,
            focusByDay = focusMap,
            waterByDay = waterMap,
            habitsByDay = habitsMap,
            moodCounts = moodCounts,
            totalFocusMinutes = totalFocus,
            totalWaterGlasses = totalWater,
            totalHabitChecks = totalHabits,
            avgFocusPerDay = totalFocus / safeDays,
            avgWaterPerDay = totalWater.toFloat() / safeDays,
            avgHabitsPerDay = totalHabits.toFloat() / safeDays,
            bestDayKey = bestDay
        )
    }

    fun logWater(glasses: Int = 1, nowMs: Long = System.currentTimeMillis()) {
        db.insertHydration(HydrationRecord(timestampMs = nowMs, dayKey = todayKey(), glasses = glasses))
        store.update { s ->
            s.copy(
                water = s.water.copy(
                    lastConfirmedEpochMs = nowMs,
                    snoozedUntilEpochMs = 0L
                )
            )
        }
        refreshSnapshot()
    }

    fun snoozeWater(minutes: Int = 15, nowMs: Long = System.currentTimeMillis()) {
        store.update { s ->
            s.copy(water = s.water.copy(snoozedUntilEpochMs = nowMs + minutes * 60_000L))
        }
    }

    fun completeFocusSession(
        startedAtMs: Long,
        durationMinutes: Int,
        label: String,
        flowerKindId: String
    ) {
        val day = todayKey()
        db.insertFocusSession(
            FocusSessionRecord(
                startedAtMs = startedAtMs,
                durationMinutes = durationMinutes.coerceAtLeast(1),
                label = label,
                completed = true,
                dayKey = day
            )
        )
        db.insertFlower(
            GardenFlowerRecord(
                flowerKindId = flowerKindId,
                label = label,
                focusMinutes = durationMinutes.coerceAtLeast(1),
                plantedAtMs = System.currentTimeMillis(),
                dayKey = day
            )
        )
        refreshSnapshot()
    }

    fun logMood(moodId: String, note: String = "") {
        db.insertMood(MoodRecord(moodId = moodId, note = note, timestampMs = System.currentTimeMillis(), dayKey = todayKey()))
        store.update { it.copy(moodToday = moodId) }
        refreshSnapshot()
    }

    fun addQuickNote(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        db.insertQuickNote(clean, System.currentTimeMillis())
        refreshSnapshot()
    }

    fun toggleQuickNote(id: Long, done: Boolean) {
        db.toggleQuickNoteDone(id, done)
        refreshSnapshot()
    }

    fun deleteQuickNote(id: Long) {
        db.deleteQuickNote(id)
        refreshSnapshot()
    }

    fun addHabit(title: String, emoji: String = "✦") {
        val clean = title.trim()
        if (clean.isEmpty()) return
        db.insertHabit(clean, emoji)
        refreshSnapshot()
    }

    fun toggleHabit(id: Long, done: Boolean) {
        db.toggleHabitDone(id, todayKey(), done)
        refreshSnapshot()
    }

    fun deleteHabit(id: Long) {
        db.deleteHabit(id)
        refreshSnapshot()
    }

    fun exportBackupJson(): String {
        val bundle = BloopBackupBundle(
            schemaVersion = 2,
            exportedAtMs = System.currentTimeMillis(),
            settings = store.current,
            flowers = db.getRecentFlowers(2000),
            focusSessions = db.getAllFocusSessions(5000),
            hydrationLogs = db.getAllHydration(10000),
            moodLogs = db.getRecentMoods(5000),
            quickNotes = db.getQuickNotes(2000),
            habits = db.getHabits(),
            habitLogs = db.getAllHabitLogs(5000)
        )
        return backupJson.encodeToString(bundle)
    }

    fun importBackupJson(rawJson: String): Result<Int> = runCatching {
        require(rawJson.length <= 2_500_000) { "Backup file too large" }
        val bundle = backupJson.decodeFromString<BloopBackupBundle>(rawJson)
        store.replace(bundle.settings)
        db.replaceAllFromBackup(bundle)
        refreshSnapshot()
        bundle.flowers.size + bundle.focusSessions.size + bundle.hydrationLogs.size +
            bundle.quickNotes.size + bundle.habits.size
    }
}
