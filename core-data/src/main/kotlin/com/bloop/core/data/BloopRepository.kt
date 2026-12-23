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
    val notifByDay: Map<String, DailyNotifStats> = emptyMap(),
    val moodCounts: Map<String, Int> = emptyMap(),
    val totalFocusMinutes: Int = 0,
    val totalWaterGlasses: Int = 0,
    val totalNotifications: Int = 0,
    val totalBlocked: Int = 0,
    val avgFocusPerDay: Int = 0,
    val avgWaterPerDay: Float = 0f,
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
    val todayNotifStats: DailyNotifStats = DailyNotifStats(todayKey())
)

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
 * Single source of truth uniting BloopStore (settings) + BloopDatabase (history/garden/notes).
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
        _snapshot.value = BloopDashboardSnapshot(
            todayDayKey = key,
            todayWaterGlasses = db.getTodayWaterGlasses(key),
            todayFocusMinutes = db.getTodayFocusMinutes(key),
            focusStreakDays = computeStreakDays(focusDays, today),
            flowers = db.getRecentFlowers(),
            quickNotes = db.getQuickNotes(),
            recentMoods = db.getRecentMoods(30),
            weeklyWater = db.getHydrationByDay(weekKeys),
            todayNotifStats = db.getNotifStatsByDay(listOf(key))[key] ?: DailyNotifStats(key)
        )
    }

    fun recordNotificationStat(column: String) {
        runCatching {
            db.incrementNotifStat(todayKey(), column)
            val key = todayKey()
            val updated = db.getNotifStatsByDay(listOf(key))[key] ?: DailyNotifStats(key)
            _snapshot.value = _snapshot.value.copy(todayNotifStats = updated)
        }
    }

    fun buildAnalytics(days: Int = 7): AnalyticsSnapshot {
        val safeDays = days.coerceIn(7, 30)
        val today = LocalDate.now()
        val keys = (safeDays - 1 downTo 0).map { todayKey(today.minusDays(it.toLong())) }
        val focusMap = db.getFocusMinutesByDay(keys)
        val waterMap = db.getHydrationByDay(keys)
        val notifMap = db.getNotifStatsByDay(keys)
        val moodCounts = db.getMoodCountsSince(keys)
        val totalFocus = focusMap.values.sum()
        val totalWater = waterMap.values.sum()
        val totalNotif = notifMap.values.sumOf { it.totalReceived }
        val totalBlocked = notifMap.values.sumOf { it.blocked }
        val bestDay = focusMap.maxByOrNull { it.value }?.takeIf { it.value > 0 }?.key.orEmpty()
        return AnalyticsSnapshot(
            days = safeDays,
            focusByDay = focusMap,
            waterByDay = waterMap,
            notifByDay = notifMap,
            moodCounts = moodCounts,
            totalFocusMinutes = totalFocus,
            totalWaterGlasses = totalWater,
            totalNotifications = totalNotif,
            totalBlocked = totalBlocked,
            avgFocusPerDay = totalFocus / safeDays,
            avgWaterPerDay = totalWater.toFloat() / safeDays,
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
                label = label.ifBlank { "Focus" },
                completed = true,
                dayKey = day
            )
        )
        db.insertFlower(
            GardenFlowerRecord(
                flowerKindId = flowerKindId,
                label = label.ifBlank { "Focus" },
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

    fun exportBackupJson(): String {
        val bundle = BloopBackupBundle(
            schemaVersion = 1,
            exportedAtMs = System.currentTimeMillis(),
            settings = store.current,
            flowers = db.getRecentFlowers(2000),
            focusSessions = db.getAllFocusSessions(5000),
            hydrationLogs = db.getAllHydration(10000),
            moodLogs = db.getRecentMoods(5000),
            quickNotes = db.getQuickNotes(2000)
        )
        return backupJson.encodeToString(bundle)
    }

    fun importBackupJson(rawJson: String): Result<Int> = runCatching {
        require(rawJson.length <= MAX_BACKUP_CHARS) { "Backup file exceeds 5 MB limit." }
        val bundle = backupJson.decodeFromString<BloopBackupBundle>(rawJson)
        require(bundle.schemaVersion in 1..1) { "Unsupported backup schema v${bundle.schemaVersion}." }
        db.replaceAllFromBackup(bundle)
        store.replace(bundle.settings)
        refreshSnapshot()
        bundle.flowers.size + bundle.focusSessions.size + bundle.hydrationLogs.size + bundle.quickNotes.size
    }

    companion object {
        private const val MAX_BACKUP_CHARS = 5_000_000
    }
}
