package com.bloop.core.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDate

/**
 * Pure Android SQLiteOpenHelper storage for Focus Garden flowers, focus sessions, hydration,
 * mood check-ins, quick notes, and daily micro-habits. Zero KSP compiler plugins needed, WAL-safe.
 */
class BloopDatabase(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.enableWriteAheadLogging()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE focus_sessions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                started_at_ms INTEGER NOT NULL,
                duration_min INTEGER NOT NULL,
                label TEXT NOT NULL,
                completed INTEGER NOT NULL,
                day_key TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_focus_day ON focus_sessions(day_key)")

        db.execSQL(
            """
            CREATE TABLE garden_flowers (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                flower_kind TEXT NOT NULL,
                label TEXT NOT NULL,
                focus_min INTEGER NOT NULL,
                planted_at_ms INTEGER NOT NULL,
                day_key TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_flowers_day ON garden_flowers(day_key)")

        db.execSQL(
            """
            CREATE TABLE hydration_logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ts_ms INTEGER NOT NULL,
                day_key TEXT NOT NULL,
                glasses INTEGER NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_hydration_day ON hydration_logs(day_key)")

        db.execSQL(
            """
            CREATE TABLE mood_logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                mood_id TEXT NOT NULL,
                note TEXT NOT NULL,
                ts_ms INTEGER NOT NULL,
                day_key TEXT NOT NULL
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_mood_day ON mood_logs(day_key)")

        db.execSQL(
            """
            CREATE TABLE quick_notes (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                text TEXT NOT NULL,
                created_at_ms INTEGER NOT NULL,
                done INTEGER NOT NULL
            )
            """.trimIndent()
        )
        createHabitTables(db, seedDefaults = true)
    }

    private fun createHabitTables(db: SQLiteDatabase, seedDefaults: Boolean) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS habits (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT NOT NULL,
                emoji TEXT NOT NULL DEFAULT '✦',
                created_at_ms INTEGER NOT NULL,
                archived INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS habit_logs (
                habit_id INTEGER NOT NULL,
                day_key TEXT NOT NULL,
                PRIMARY KEY (habit_id, day_key)
            )
            """.trimIndent()
        )
        if (seedDefaults) {
            val now = System.currentTimeMillis()
            val starters = listOf("Stretch 5m" to "∿", "Read 20m" to "◫", "Step outside" to "☼")
            starters.forEach { (title, icon) ->
                db.insert("habits", null, ContentValues().apply {
                    put("title", title)
                    put("emoji", icon)
                    put("created_at_ms", now)
                    put("archived", 0)
                })
            }
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 3) {
            createHabitTables(db, seedDefaults = true)
        }
    }

    fun getHabits(): List<HabitRecord> = buildList {
        readableDatabase.rawQuery(
            "SELECT id, title, emoji, created_at_ms FROM habits WHERE archived = 0 ORDER BY id ASC LIMIT 24",
            null
        ).use { c ->
            while (c.moveToNext()) {
                add(HabitRecord(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3)))
            }
        }
    }

    fun insertHabit(title: String, emoji: String = "✦", nowMs: Long = System.currentTimeMillis()): Long =
        writableDatabase.insert(
            "habits", null,
            ContentValues().apply {
                put("title", title.trim().take(48))
                put("emoji", emoji.trim().ifEmpty { "✦" }.take(4))
                put("created_at_ms", nowMs)
                put("archived", 0)
            }
        )

    fun deleteHabit(id: Long) {
        writableDatabase.delete("habit_logs", "habit_id = ?", arrayOf(id.toString()))
        writableDatabase.delete("habits", "id = ?", arrayOf(id.toString()))
    }

    fun toggleHabitDone(habitId: Long, dayKey: String, done: Boolean) {
        if (done) {
            writableDatabase.insertWithOnConflict(
                "habit_logs", null,
                ContentValues().apply {
                    put("habit_id", habitId)
                    put("day_key", dayKey)
                },
                SQLiteDatabase.CONFLICT_IGNORE
            )
        } else {
            writableDatabase.delete("habit_logs", "habit_id = ? AND day_key = ?", arrayOf(habitId.toString(), dayKey))
        }
    }

    fun getDoneHabitIdsForDay(dayKey: String): Set<Long> = buildSet {
        readableDatabase.rawQuery(
            "SELECT habit_id FROM habit_logs WHERE day_key = ?",
            arrayOf(dayKey)
        ).use { c ->
            while (c.moveToNext()) add(c.getLong(0))
        }
    }

    fun getHabitDaysMap(limitPerHabit: Int = 90): Map<Long, List<String>> {
        val map = LinkedHashMap<Long, MutableList<String>>()
        readableDatabase.rawQuery(
            "SELECT habit_id, day_key FROM habit_logs ORDER BY day_key DESC LIMIT ?",
            arrayOf((limitPerHabit * 24).toString())
        ).use { c ->
            while (c.moveToNext()) {
                val list = map.getOrPut(c.getLong(0)) { ArrayList() }
                if (list.size < limitPerHabit) list.add(c.getString(1))
            }
        }
        return map
    }

    fun getHabitChecksByDay(daysBack: List<String>): Map<String, Int> {
        if (daysBack.isEmpty()) return emptyMap()
        val placeholders = daysBack.joinToString(",") { "?" }
        val result = linkedMapOf<String, Int>()
        daysBack.forEach { result[it] = 0 }
        readableDatabase.rawQuery(
            "SELECT day_key, COUNT(*) FROM habit_logs WHERE day_key IN ($placeholders) GROUP BY day_key",
            daysBack.toTypedArray()
        ).use { c ->
            while (c.moveToNext()) {
                result[c.getString(0)] = c.getInt(1)
            }
        }
        return result
    }

    fun getAllHabitLogs(limit: Int = 5000): List<HabitLogRecord> = buildList {
        readableDatabase.rawQuery(
            "SELECT habit_id, day_key FROM habit_logs ORDER BY day_key DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                add(HabitLogRecord(c.getLong(0), c.getString(1)))
            }
        }
    }

    fun getFocusMinutesByDay(daysBack: List<String>): Map<String, Int> {
        if (daysBack.isEmpty()) return emptyMap()
        val placeholders = daysBack.joinToString(",") { "?" }
        val result = linkedMapOf<String, Int>()
        daysBack.forEach { result[it] = 0 }
        readableDatabase.rawQuery(
            "SELECT day_key, COALESCE(SUM(duration_min), 0) FROM focus_sessions WHERE completed = 1 AND day_key IN ($placeholders) GROUP BY day_key",
            daysBack.toTypedArray()
        ).use { c ->
            while (c.moveToNext()) {
                result[c.getString(0)] = c.getInt(1)
            }
        }
        return result
    }

    fun getMoodCountsSince(daysBack: List<String>): Map<String, Int> {
        if (daysBack.isEmpty()) return emptyMap()
        val placeholders = daysBack.joinToString(",") { "?" }
        val result = linkedMapOf<String, Int>()
        readableDatabase.rawQuery(
            "SELECT mood_id, COUNT(*) FROM mood_logs WHERE day_key IN ($placeholders) GROUP BY mood_id ORDER BY COUNT(*) DESC",
            daysBack.toTypedArray()
        ).use { c ->
            while (c.moveToNext()) {
                result[c.getString(0)] = c.getInt(1)
            }
        }
        return result
    }

    fun insertFocusSession(r: FocusSessionRecord): Long = writableDatabase.insert(
        "focus_sessions", null,
        ContentValues().apply {
            put("started_at_ms", r.startedAtMs)
            put("duration_min", r.durationMinutes)
            put("label", r.label.take(80))
            put("completed", if (r.completed) 1 else 0)
            put("day_key", r.dayKey)
        }
    )

    fun insertFlower(r: GardenFlowerRecord): Long = writableDatabase.insert(
        "garden_flowers", null,
        ContentValues().apply {
            put("flower_kind", r.flowerKindId)
            put("label", r.label.take(80))
            put("focus_min", r.focusMinutes)
            put("planted_at_ms", r.plantedAtMs)
            put("day_key", r.dayKey)
        }
    )

    fun insertHydration(r: HydrationRecord): Long = writableDatabase.insert(
        "hydration_logs", null,
        ContentValues().apply {
            put("ts_ms", r.timestampMs)
            put("day_key", r.dayKey)
            put("glasses", r.glasses.coerceIn(1, 10))
        }
    )

    fun insertMood(r: MoodRecord): Long = writableDatabase.insert(
        "mood_logs", null,
        ContentValues().apply {
            put("mood_id", r.moodId)
            put("note", r.note.take(240))
            put("ts_ms", r.timestampMs)
            put("day_key", r.dayKey)
        }
    )

    fun insertQuickNote(text: String, nowMs: Long): Long = writableDatabase.insert(
        "quick_notes", null,
        ContentValues().apply {
            put("text", text.trim().take(280))
            put("created_at_ms", nowMs)
            put("done", 0)
        }
    )

    fun toggleQuickNoteDone(id: Long, done: Boolean) {
        writableDatabase.update(
            "quick_notes",
            ContentValues().apply { put("done", if (done) 1 else 0) },
            "id = ?",
            arrayOf(id.toString())
        )
    }

    fun deleteQuickNote(id: Long) {
        writableDatabase.delete("quick_notes", "id = ?", arrayOf(id.toString()))
    }

    fun getTodayWaterGlasses(dayKey: String): Int = readableDatabase.rawQuery(
        "SELECT COALESCE(SUM(glasses), 0) FROM hydration_logs WHERE day_key = ?",
        arrayOf(dayKey)
    ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    fun getTodayFocusMinutes(dayKey: String): Int = readableDatabase.rawQuery(
        "SELECT COALESCE(SUM(duration_min), 0) FROM focus_sessions WHERE day_key = ? AND completed = 1",
        arrayOf(dayKey)
    ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }

    fun getDistinctFocusDays(): List<String> = buildList {
        readableDatabase.rawQuery(
            "SELECT DISTINCT day_key FROM focus_sessions WHERE completed = 1 ORDER BY day_key DESC LIMIT 365",
            null
        ).use { c ->
            while (c.moveToNext()) add(c.getString(0))
        }
    }

    fun getRecentFlowers(limit: Int = 200): List<GardenFlowerRecord> = buildList {
        readableDatabase.rawQuery(
            "SELECT id, flower_kind, label, focus_min, planted_at_ms, day_key FROM garden_flowers ORDER BY planted_at_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                add(
                    GardenFlowerRecord(
                        id = c.getLong(0),
                        flowerKindId = c.getString(1),
                        label = c.getString(2),
                        focusMinutes = c.getInt(3),
                        plantedAtMs = c.getLong(4),
                        dayKey = c.getString(5)
                    )
                )
            }
        }
    }

    fun getAllFocusSessions(limit: Int = 500): List<FocusSessionRecord> = buildList {
        readableDatabase.rawQuery(
            "SELECT id, started_at_ms, duration_min, label, completed, day_key FROM focus_sessions ORDER BY started_at_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                add(
                    FocusSessionRecord(
                        id = c.getLong(0),
                        startedAtMs = c.getLong(1),
                        durationMinutes = c.getInt(2),
                        label = c.getString(3),
                        completed = c.getInt(4) == 1,
                        dayKey = c.getString(5)
                    )
                )
            }
        }
    }

    fun getAllHydration(limit: Int = 1000): List<HydrationRecord> = buildList {
        readableDatabase.rawQuery(
            "SELECT id, ts_ms, day_key, glasses FROM hydration_logs ORDER BY ts_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                add(HydrationRecord(c.getLong(0), c.getLong(1), c.getString(2), c.getInt(3)))
            }
        }
    }

    fun getRecentMoods(limit: Int = 100): List<MoodRecord> = buildList {
        readableDatabase.rawQuery(
            "SELECT id, mood_id, note, ts_ms, day_key FROM mood_logs ORDER BY ts_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                add(MoodRecord(c.getLong(0), c.getString(1), c.getString(2), c.getLong(3), c.getString(4)))
            }
        }
    }

    fun getQuickNotes(limit: Int = 100): List<QuickNoteRecord> = buildList {
        readableDatabase.rawQuery(
            "SELECT id, text, created_at_ms, done FROM quick_notes ORDER BY done ASC, created_at_ms DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) {
                add(QuickNoteRecord(c.getLong(0), c.getString(1), c.getLong(2), c.getInt(3) == 1))
            }
        }
    }

    fun getHydrationByDay(daysBack: List<String>): Map<String, Int> {
        if (daysBack.isEmpty()) return emptyMap()
        val placeholders = daysBack.joinToString(",") { "?" }
        val result = linkedMapOf<String, Int>()
        daysBack.forEach { result[it] = 0 }
        readableDatabase.rawQuery(
            "SELECT day_key, COALESCE(SUM(glasses), 0) FROM hydration_logs WHERE day_key IN ($placeholders) GROUP BY day_key",
            daysBack.toTypedArray()
        ).use { c ->
            while (c.moveToNext()) {
                result[c.getString(0)] = c.getInt(1)
            }
        }
        return result
    }

    fun replaceAllFromBackup(bundle: BloopBackupBundle) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("focus_sessions", null, null)
            db.delete("garden_flowers", null, null)
            db.delete("hydration_logs", null, null)
            db.delete("mood_logs", null, null)
            db.delete("quick_notes", null, null)
            if (bundle.habits.isNotEmpty()) {
                db.delete("habit_logs", null, null)
                db.delete("habits", null, null)
                bundle.habits.take(24).forEach {
                    db.insert("habits", null, ContentValues().apply {
                        if (it.id > 0) put("id", it.id)
                        put("title", it.title.take(48))
                        put("emoji", it.emoji.take(4))
                        put("created_at_ms", it.createdAtMs)
                        put("archived", 0)
                    })
                }
                bundle.habitLogs.take(5000).forEach {
                    db.insertWithOnConflict(
                        "habit_logs", null,
                        ContentValues().apply {
                            put("habit_id", it.habitId)
                            put("day_key", it.dayKey.take(16))
                        },
                        SQLiteDatabase.CONFLICT_IGNORE
                    )
                }
            }

            bundle.focusSessions.take(5000).forEach {
                db.insert("focus_sessions", null, ContentValues().apply {
                    put("started_at_ms", it.startedAtMs)
                    put("duration_min", it.durationMinutes.coerceIn(1, 360))
                    put("label", it.label.take(80))
                    put("completed", if (it.completed) 1 else 0)
                    put("day_key", it.dayKey.take(16))
                })
            }
            bundle.flowers.take(2000).forEach {
                db.insert("garden_flowers", null, ContentValues().apply {
                    put("flower_kind", it.flowerKindId.take(32))
                    put("label", it.label.take(80))
                    put("focus_min", it.focusMinutes.coerceIn(1, 360))
                    put("planted_at_ms", it.plantedAtMs)
                    put("day_key", it.dayKey.take(16))
                })
            }
            bundle.hydrationLogs.take(10000).forEach {
                db.insert("hydration_logs", null, ContentValues().apply {
                    put("ts_ms", it.timestampMs)
                    put("day_key", it.dayKey.take(16))
                    put("glasses", it.glasses.coerceIn(1, 10))
                })
            }
            bundle.moodLogs.take(5000).forEach {
                db.insert("mood_logs", null, ContentValues().apply {
                    put("mood_id", it.moodId.take(32))
                    put("note", it.note.take(240))
                    put("ts_ms", it.timestampMs)
                    put("day_key", it.dayKey.take(16))
                })
            }
            bundle.quickNotes.take(2000).forEach {
                db.insert("quick_notes", null, ContentValues().apply {
                    put("text", it.text.take(280))
                    put("created_at_ms", it.createdAtMs)
                    put("done", if (it.done) 1 else 0)
                })
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    companion object {
        private const val DB_NAME = "bloop_local.db"
        private const val DB_VERSION = 3
        @Suppress("UNUSED")
        private fun unusedToday() = LocalDate.now()
    }
}
