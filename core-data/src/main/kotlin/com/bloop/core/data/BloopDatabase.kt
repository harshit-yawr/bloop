package com.bloop.core.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

/**
 * Pure Android SQLiteOpenHelper storage for Focus Garden flowers, focus sessions, hydration,
 * mood check-ins, and quick notes. Zero KSP compiler plugins needed, WAL-safe, indexed by dayKey.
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
        createNotifStatsTable(db)
    }

    private fun createNotifStatsTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS daily_notif_stats (
                day_key TEXT PRIMARY KEY,
                chats INTEGER NOT NULL DEFAULT 0,
                emails INTEGER NOT NULL DEFAULT 0,
                otps INTEGER NOT NULL DEFAULT 0,
                alerts INTEGER NOT NULL DEFAULT 0,
                blocked INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createNotifStatsTable(db)
        }
    }

    fun incrementNotifStat(dayKey: String, column: String) {
        val safeCol = when (column) {
            "chats", "emails", "otps", "alerts", "blocked" -> column
            else -> return
        }
        val db = writableDatabase
        db.execSQL("INSERT OR IGNORE INTO daily_notif_stats(day_key) VALUES (?)", arrayOf(dayKey))
        db.execSQL("UPDATE daily_notif_stats SET $safeCol = $safeCol + 1 WHERE day_key = ?", arrayOf(dayKey))
    }

    fun getNotifStatsByDay(daysBack: List<String>): Map<String, DailyNotifStats> {
        if (daysBack.isEmpty()) return emptyMap()
        val placeholders = daysBack.joinToString(",") { "?" }
        val result = linkedMapOf<String, DailyNotifStats>()
        daysBack.forEach { result[it] = DailyNotifStats(it) }
        readableDatabase.rawQuery(
            "SELECT day_key, chats, emails, otps, alerts, blocked FROM daily_notif_stats WHERE day_key IN ($placeholders)",
            daysBack.toTypedArray()
        ).use { c ->
            while (c.moveToNext()) {
                val dk = c.getString(0)
                result[dk] = DailyNotifStats(dk, c.getInt(1), c.getInt(2), c.getInt(3), c.getInt(4), c.getInt(5))
            }
        }
        return result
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
        private const val DB_VERSION = 2
    }
}
