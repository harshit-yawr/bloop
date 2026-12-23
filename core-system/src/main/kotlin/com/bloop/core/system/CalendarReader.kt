package com.bloop.core.system

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.bloop.core.data.CalendarConfig
import com.bloop.core.design.BloopColors
import java.time.LocalDate
import java.time.ZoneId

data class DeviceCalendarInfo(
    val id: Long,
    val displayName: String,
    val accountName: String,
    val colorArgb: Int
)

/**
 * Read-only CalendarContract reader powering Leaf's radial "Follow My Day" clock,
 * body-double meal/work transitions, and upcoming meeting alerts.
 */
class CalendarReader(private val context: Context) {

    fun hasPermission(): Boolean = ContextCompat.checkSelfPermission(
        context, Manifest.permission.READ_CALENDAR
    ) == PackageManager.PERMISSION_GRANTED

    fun listCalendars(): List<DeviceCalendarInfo> {
        if (!hasPermission()) return emptyList()
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.CALENDAR_COLOR
        )
        return runCatching {
            buildList {
                context.contentResolver.query(
                    CalendarContract.Calendars.CONTENT_URI, projection,
                    "${CalendarContract.Calendars.VISIBLE} = 1", null,
                    "${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME} ASC"
                )?.use { c ->
                    while (c.moveToNext()) {
                        add(
                            DeviceCalendarInfo(
                                id = c.getLong(0),
                                displayName = c.getString(1).orEmpty().ifEmpty { "Calendar" },
                                accountName = c.getString(2).orEmpty(),
                                colorArgb = c.getInt(3)
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun readTodayBlocks(
        config: CalendarConfig,
        nowMs: Long = System.currentTimeMillis()
    ): List<CalendarBlock> {
        if (!config.enabled || !hasPermission()) return emptyList()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val startMs = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val endMs = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().let { b ->
            ContentUris.appendId(b, startMs)
            ContentUris.appendId(b, endMs)
            b.build()
        }
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.CALENDAR_ID
        )
        val selected = config.selectedCalendarIds
        return runCatching {
            buildList {
                context.contentResolver.query(
                    uri, projection, null, null,
                    "${CalendarContract.Instances.BEGIN} ASC"
                )?.use { c ->
                    var idx = 0
                    while (c.moveToNext()) {
                        val calId = c.getLong(6)
                        if (selected.isNotEmpty() && calId !in selected) continue
                        val title = c.getString(1)?.trim().orEmpty().ifEmpty { "Event" }
                        val allDay = c.getInt(5) == 1
                        val bStart = c.getLong(2)
                        val bEnd = c.getLong(3)
                        if (bEnd <= startMs || bStart >= endMs) continue
                        add(
                            CalendarBlock(
                                id = c.getLong(0),
                                title = title,
                                startMs = bStart,
                                endMs = bEnd,
                                location = c.getString(4)?.trim().orEmpty(),
                                colorArgb = BloopColors.CALENDAR_PASTELS[idx % BloopColors.CALENDAR_PASTELS.size],
                                allDay = allDay
                            )
                        )
                        idx++
                    }
                }
            }.filter { !it.allDay }.take(24)
        }.getOrDefault(emptyList())
    }

    fun findCurrentAndUpcoming(
        blocks: List<CalendarBlock>,
        leadMinutes: Int,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<CalendarBlock?, Pair<CalendarBlock, Int>?> {
        val current = blocks.firstOrNull { nowMs in it.startMs..it.endMs }
        val leadMs = leadMinutes.coerceIn(1, 60) * 60_000L
        val upcoming = blocks
            .firstOrNull { it.startMs > nowMs && (it.startMs - nowMs) <= leadMs }
            ?.let { b -> b to (((b.startMs - nowMs) + 59_999L) / 60_000L).toInt().coerceAtLeast(1) }
        return current to upcoming
    }
}
