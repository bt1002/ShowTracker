package com.showtracker.app.sync

import android.content.Context
import com.showtracker.app.data.Episode
import com.showtracker.app.data.Store
import com.showtracker.app.data.Tmdb
import com.showtracker.app.data.TmdbEpisode
import com.showtracker.app.data.TmdbService
import com.showtracker.app.data.TrackedShow
import java.time.LocalDate

object ShowRefresher {

    private fun TmdbEpisode.toEpisode(showId: Int) = Episode(
        id = id, showId = showId, season = seasonNumber, number = episodeNumber,
        name = name, airDate = airDate ?: "", runtime = runtime, overview = overview?.takeIf { it.isNotBlank() },
    )

    /** Pull the latest info for one show. Returns the updated show (not yet saved). */
    suspend fun fetch(api: TmdbService, show: TrackedShow): TrackedShow {
        val details = api.tvDetails(show.id)
        val today = LocalDate.now().toString()
        val upcoming = mutableListOf<Episode>()
        val next = details.nextEpisodeToAir
        if (next != null) {
            // Load the whole season so the schedule shows every announced episode, not just the next one.
            val seasonEps = runCatching { api.season(show.id, next.seasonNumber).episodes }.getOrDefault(emptyList())
            seasonEps.filter { !it.airDate.isNullOrBlank() && it.airDate >= today }
                .forEach { upcoming += it.toEpisode(show.id) }
            if (upcoming.none { it.id == next.id } && !next.airDate.isNullOrBlank()) {
                upcoming += next.toEpisode(show.id)
            }
        }
        // An episode can be in "last aired" today and still be listed above; keep it out of upcoming once aired.
        val latest = details.lastEpisodeToAir?.takeIf { !it.airDate.isNullOrBlank() && it.airDate <= today }
            ?.toEpisode(show.id)
        return show.copy(
            name = details.name,
            posterPath = details.posterPath ?: show.posterPath,
            status = details.status,
            latestAired = latest ?: show.latestAired,
            upcoming = upcoming.filter { it.airDate > today || (it.airDate == today && it.id != latest?.id) }
                .sortedWith(compareBy({ it.airDate }, { it.season }, { it.number })),
            lastRefreshed = System.currentTimeMillis(),
        )
    }

    /**
     * Refresh a single show (used when its page is opened). Leaves lastSeenEpisodeId alone so the
     * background check still sends the new-episode alert.
     */
    suspend fun refreshOne(context: Context, showId: Int) {
        val store = Store.get(context)
        val settings = store.current.settings
        if (settings.tmdbKey.isBlank()) return
        val show = store.current.shows.firstOrNull { it.id == showId } ?: return
        val updated = fetch(Tmdb.create(settings.tmdbKey), show)
        store.updateShow(showId) { cur ->
            updated.copy(
                serviceId = cur.serviceId, watchHour = cur.watchHour, watchMinute = cur.watchMinute,
                notify = cur.notify, lastSeenEpisodeId = cur.lastSeenEpisodeId,
            )
        }
        if (store.current.settings.calendarSync) runCatching { CalendarSync.sync(context) }
    }

    /**
     * Refresh every tracked show, send notifications for newly released episodes,
     * and push the schedule to the calendar. Safe to call from the UI or the worker.
     */
    suspend fun refreshAll(context: Context): Result<Int> {
        val store = Store.get(context)
        val settings = store.current.settings
        if (settings.tmdbKey.isBlank()) return Result.failure(IllegalStateException("Add your TMDB API key in Settings"))
        val api = Tmdb.create(settings.tmdbKey)
        var newCount = 0
        var failures = 0
        var lastError: Throwable? = null
        val shows = store.current.shows
        for (show in shows) {
            try {
                val updated = fetch(api, show)
                val latest = updated.latestAired
                if (latest != null && show.lastSeenEpisodeId != null && latest.id != show.lastSeenEpisodeId &&
                    show.notify && settings.notifications
                ) {
                    Notifier.newEpisode(context, updated, latest, store.service(show.serviceId).name)
                    newCount++
                }
                // Merge onto the stored copy so edits the user made during the network call survive.
                store.updateShow(show.id) { cur ->
                    updated.copy(
                        serviceId = cur.serviceId, watchHour = cur.watchHour, watchMinute = cur.watchMinute,
                        notify = cur.notify, lastSeenEpisodeId = latest?.id ?: cur.lastSeenEpisodeId,
                    )
                }
            } catch (e: Exception) {
                failures++
                lastError = e
            }
        }
        if (store.current.settings.calendarSync) {
            try {
                CalendarSync.sync(context)
            } catch (e: Exception) {
                lastError = e
            }
        }
        val err = lastError
        return if (err != null && (failures == shows.size && shows.isNotEmpty() || failures == 0)) {
            Result.failure(err)
        } else {
            Result.success(newCount)
        }
    }
}
