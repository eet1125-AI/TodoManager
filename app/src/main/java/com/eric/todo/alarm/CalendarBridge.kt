package com.eric.todo.alarm

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.eric.todo.data.Settings
import com.eric.todo.data.TaskStore
import java.util.TimeZone

/**
 * Optional (Settings switch): puts each task alarm on your Google Calendar as an event
 * titled "Task: …", so Galarm can ring for it too. Galarm: Settings → Google Calendar →
 * notify only for events that start with "Task:".
 * Turn this on for ONE device only (the calendar is shared, so two devices would add it twice).
 */
object CalendarBridge {

    const val PREFIX = "Task: "
    private const val EVENT_MINUTES = 15

    fun hasPermission(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Brings the calendar in line with the task alarms. Safe to call often. */
    @Synchronized
    fun sync(context: Context) {
        if (!hasPermission(context)) return
        val prefs = context.getSharedPreferences("calendar_events", Context.MODE_PRIVATE)
        val enabled = Settings.get(context).values.value.alarmCalendar
        val now = System.currentTimeMillis()
        val want = if (enabled) TaskStore.all(context).filter { it.alarmAt > now - 60 * 60_000L && !it.done } else emptyList()
        val wantIds = want.map { it.id }.toSet()
        val cr = context.contentResolver

        // Remove events for alarms that were cleared, snoozed past, finished or deleted.
        prefs.all.keys.filter { it !in wantIds }.forEach { taskId ->
            eventId(prefs.getString(taskId, null))?.let { ev ->
                runCatching { cr.delete(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, ev), null, null) }
            }
            prefs.edit().remove(taskId).apply()
        }
        if (!enabled) return
        val calId = calendarId(context) ?: return

        for (t in want) {
            val stamp = "${t.alarmAt}|${t.text.hashCode()}"
            val rec = prefs.getString(t.id, null)
            if (rec != null && rec.substringAfter(';') == stamp) continue
            val values = ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, calId)
                put(CalendarContract.Events.TITLE, PREFIX + t.text)
                put(CalendarContract.Events.DESCRIPTION, "${t.list} task · from To Do Manager")
                put(CalendarContract.Events.DTSTART, t.alarmAt)
                put(CalendarContract.Events.DTEND, t.alarmAt + EVENT_MINUTES * 60_000L)
                put(CalendarContract.Events.EVENT_TIMEZONE, TimeZone.getDefault().id)
            }
            val existing = eventId(rec)
            val updated = existing != null && runCatching {
                cr.update(ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, existing), values, null, null)
            }.getOrDefault(0) > 0
            val ev = if (updated) existing else runCatching {
                cr.insert(CalendarContract.Events.CONTENT_URI, values)?.lastPathSegment?.toLongOrNull()
            }.getOrNull()
            if (ev != null) prefs.edit().putString(t.id, "$ev;$stamp").apply()
        }
    }

    private fun eventId(rec: String?): Long? = rec?.substringBefore(';')?.toLongOrNull()

    /** The main Google calendar on this device (falls back to any calendar you own). */
    private fun calendarId(context: Context): Long? {
        val cols = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.IS_PRIMARY,
        )
        val sel = "${CalendarContract.Calendars.VISIBLE} = 1 AND " +
            "${CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL} >= ${CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR}"
        var best: Long? = null
        var bestScore = -1
        runCatching {
            context.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, cols, sel, null, null)?.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val google = c.getString(1) == "com.google"
                    val primary = c.getInt(2) == 1
                    val score = (if (google) 2 else 0) + (if (primary) 1 else 0)
                    if (score > bestScore) { best = id; bestScore = score }
                }
            }
        }
        return best
    }
}
