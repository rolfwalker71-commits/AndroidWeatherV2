package ch.rolfwalker.wetter.core.store

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat
import ch.rolfwalker.wetter.core.CoreEnv
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.Instant

/** A calendar event reduced to what the weather needs. Nothing here leaves the device. */
data class CalendarEvent(
    val id: String,
    val title: String,
    val start: Instant,
    val end: Instant,
    /** IANA id of the event's own zone. */
    val timeZoneId: String?,
    /** Free-text location ("Bahnhofstrasse 1, Zürich"), null when empty. Android has no resolved coordinates. */
    val locationText: String?,
    val latitude: Double? = null,
    val longitude: Double? = null,
)

/**
 * Read-only access to the user's calendars through `CalendarContract` (READ_CALENDAR). Asking for the
 * permission is the UI's job; call [markPermissionAsked] afterwards so [access] can report "denied".
 */
class CalendarService(private val context: Context = CoreEnv.context) {
    enum class Access { NOT_DETERMINED, GRANTED, DENIED }

    companion object {
        private const val ASKED_KEY = "weather.calendarAsked"
    }

    val access: Access
        get() = when {
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED -> Access.GRANTED
            CoreEnv.prefs.getBoolean(ASKED_KEY, false) -> Access.DENIED
            else -> Access.NOT_DETERMINED
        }

    fun markPermissionAsked() = CoreEnv.prefs.edit().putBoolean(ASKED_KEY, true).apply()

    /** Timed, not declined / cancelled events that have not ended yet, soonest first. */
    suspend fun upcoming(days: Int, now: Instant = Instant.now()): List<CalendarEvent> = withContext(Dispatchers.IO) {
        if (access != Access.GRANTED) return@withContext emptyList()
        val begin = now.toEpochMilli()
        val until = now.plus(Duration.ofDays(days.toLong())).toEpochMilli()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also {
            ContentUris.appendId(it, begin)
            ContentUris.appendId(it, until)
        }.build()
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.EVENT_TIMEZONE,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.STATUS,
            CalendarContract.Instances.SELF_ATTENDEE_STATUS,
        )
        val events = ArrayList<CalendarEvent>()
        runCatching {
            context.contentResolver.query(uri, projection, null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
                while (c.moveToNext()) {
                    val allDay = c.getInt(6) == 1
                    val status = if (c.isNull(7)) null else c.getInt(7)
                    val selfStatus = if (c.isNull(8)) null else c.getInt(8)
                    val start = c.getLong(2)
                    val end = c.getLong(3)
                    if (allDay || status == CalendarContract.Events.STATUS_CANCELED || end <= begin ||
                        selfStatus == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED
                    ) continue
                    val title = c.getString(1)?.takeIf { it.isNotEmpty() } ?: "Ohne Titel"
                    events += CalendarEvent(
                        id = "${c.getLong(0)}@${start / 1000}",
                        title = title,
                        start = Instant.ofEpochMilli(start),
                        end = Instant.ofEpochMilli(end),
                        timeZoneId = c.getString(4),
                        locationText = c.getString(5)?.trim()?.takeIf { it.isNotEmpty() },
                    )
                }
            }
        }
        events.sortedBy { it.start }
    }
}
