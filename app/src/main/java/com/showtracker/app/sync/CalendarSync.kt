package com.showtracker.app.sync

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import com.showtracker.app.data.Store
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

data class DeviceCalendar(val id: Long, val name: String, val account: String, val isGoogle: Boolean)

/**
 * Writes the watch schedule into a calendar on the phone. When the chosen calendar belongs to a
 * Google account, Android syncs these events to Google Calendar automatically — no extra sign-in needed.
 */
object CalendarSync {

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    fun listCalendars(context: Context): List<DeviceCalendar> {
        if (!hasPermission(context)) return emptyList()
        val out = mutableListOf<DeviceCalendar>()
        val projection = arrayOf(
            CalendarContract.Calendars._ID,
            CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
            CalendarContract.Calendars.ACCOUNT_NAME,
            CalendarContract.Calendars.ACCOUNT_TYPE,
            CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
        )
        context.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, projection, null, null, null)?.use { c ->
            while (c.moveToNext()) {
                val access = c.getInt(4)
                if (access < CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR) continue
                out += DeviceCalendar(
                    id = c.getLong(0),
                    name = c.getString(1) ?: "Calendar",
                    account = c.getString(2) ?: "",
                    isGoogle = c.getString(3) == "com.google",
                )
            }
        }
        return out.sortedWith(compareByDescending<DeviceCalendar> { it.isGoogle }.thenBy { it.name })
    }

    /** Create/update an event for every upcoming episode and remove events for episodes no longer scheduled. */
    fun sync(context: Context) {
        val store = Store.get(context)
        val st = store.current
        val calId = st.settings.calendarId ?: return
        if (!hasPermission(context)) return
        val cr = context.contentResolver
        val zone = ZoneId.systemDefault()
        val wanted = st.shows.flatMap { show -> show.upcoming.map { show to it } }
        val newMap = mutableMapOf<Int, Long>()

        for ((show, ep) in wanted) {
            val date = runCatching { LocalDate.parse(ep.airDate) }.getOrNull() ?: continue
            val hour = show.watchHour ?: st.settings.defaultWatchHour
            val minute = show.watchMinute ?: st.settings.defaultWatchMinute
            val start = date.atTime(LocalTime.of(hour, minute)).atZone(zone).toInstant().toEpochMilli()
            val end = start + (ep.runtime ?: 45).coerceAtLeast(15) * 60_000L
            val service = store.service(show.serviceId)
            val values = ContentValues().apply {
                put(CalendarContract.Events.CALENDAR_ID, calId)
                put(CalendarContract.Events.TITLE, "📺 ${show.name} ${ep.code}")
                put(
                    CalendarContract.Events.DESCRIPTION,
                    buildString {
                        if (!ep.name.isNullOrBlank()) append("\"${ep.name}\"\n")
                        append("Watch on ${service.name}\n${service.urlFor(show.name)}")
                    },
                )
                put(CalendarContract.Events.DTSTART, start)
                put(CalendarContract.Events.DTEND, end)
                put(CalendarContract.Events.EVENT_TIMEZONE, zone.id)
                put(CalendarContract.Events.EVENT_LOCATION, service.name)
            }
            val existing = st.calendarEvents[ep.id]
            var eventId: Long? = null
            if (existing != null) {
                val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, existing)
                if (cr.update(uri, values, null, null) > 0) eventId = existing
            }
            if (eventId == null) {
                eventId = cr.insert(CalendarContract.Events.CONTENT_URI, values)?.lastPathSegment?.toLongOrNull()
            }
            if (eventId != null) newMap[ep.id] = eventId
        }

        // Clean up events for episodes that aired, were removed, or whose show is no longer tracked.
        // Past episodes keep their event as a record, so only delete ones still in the future.
        val now = System.currentTimeMillis()
        for ((epId, eventId) in st.calendarEvents) {
            if (epId in newMap) continue
            val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
            val start = cr.query(uri, arrayOf(CalendarContract.Events.DTSTART), null, null, null)?.use {
                if (it.moveToFirst()) it.getLong(0) else null
            }
            if (start != null && start > now) cr.delete(uri, null, null)
        }
        store.edit { it.copy(calendarEvents = newMap) }
    }

    /** Delete every future event this app created (used when sync is turned off). */
    fun clearAll(context: Context) {
        if (!hasPermission(context)) return
        val store = Store.get(context)
        val now = System.currentTimeMillis()
        for ((_, eventId) in store.current.calendarEvents) {
            val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
            val start = context.contentResolver.query(uri, arrayOf(CalendarContract.Events.DTSTART), null, null, null)
                ?.use { if (it.moveToFirst()) it.getLong(0) else null }
            if (start != null && start > now) context.contentResolver.delete(uri, null, null)
        }
        store.edit { it.copy(calendarEvents = emptyMap()) }
    }
}
