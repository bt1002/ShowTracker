package com.showtracker.app.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class Episode(
    val id: Int,
    val showId: Int,
    val season: Int,
    val number: Int,
    val name: String?,
    val airDate: String, // yyyy-MM-dd
    val runtime: Int? = null,
    val overview: String? = null,
) {
    val code: String get() = "S%02dE%02d".format(season, number)
}

data class TrackedShow(
    val id: Int,
    val name: String,
    val posterPath: String? = null,
    val serviceId: String = "other",
    val status: String? = null,
    /** Newest aired episode we already know about; anything newer triggers a notification. */
    val lastSeenEpisodeId: Int? = null,
    val latestAired: Episode? = null,
    val upcoming: List<Episode> = emptyList(),
    val lastRefreshed: Long = 0L,
    /** Optional personal watch time for this show; null = use the default from Settings. */
    val watchHour: Int? = null,
    val watchMinute: Int? = null,
    val notify: Boolean = true,
)

data class Settings(
    val tmdbKey: String = "",
    val region: String = "US",
    val defaultWatchHour: Int = 20,
    val defaultWatchMinute: Int = 0,
    val calendarSync: Boolean = false,
    val calendarId: Long? = null,
    val calendarName: String? = null,
    val notifications: Boolean = true,
    /** Only needed while the GitHub repo is private, so the app can download updates. */
    val githubToken: String = "",
    /** Optional free key from omdbapi.com, used to show IMDb ratings. */
    val omdbKey: String = "",
)

data class AppState(
    val shows: List<TrackedShow> = emptyList(),
    val settings: Settings = Settings(),
    val customServices: List<StreamingService> = emptyList(),
    /** episodeId -> calendar event id */
    val calendarEvents: Map<Int, Long> = emptyMap(),
)

/** Simple JSON-backed store. Small data set, so one file in SharedPreferences is plenty. */
class Store private constructor(context: Context) {
    private val prefs = context.getSharedPreferences("show_tracker", Context.MODE_PRIVATE)
    private val gson = Gson()
    private val _state = MutableStateFlow(load())
    val state: StateFlow<AppState> = _state.asStateFlow()

    val current: AppState get() = _state.value

    val allServices: List<StreamingService>
        get() = StreamingServices.builtIn.dropLast(1) + current.customServices + StreamingServices.builtIn.last()

    fun service(id: String): StreamingService =
        allServices.firstOrNull { it.id == id } ?: StreamingServices.builtIn.last()

    private fun load(): AppState =
        prefs.getString("state", null)?.let { parse(it) } ?: AppState()

    private fun parse(json: String): AppState? = try {
        val type = object : TypeToken<AppState>() {}.type
        val loaded: AppState? = gson.fromJson(json, type)
        // Gson can leave non-null Kotlin fields null when JSON is missing them; normalize.
        loaded?.let {
            AppState(
                shows = it.shows.orEmpty().map { s -> s.copy(upcoming = s.upcoming.orEmpty()) },
                settings = it.settings ?: Settings(),
                customServices = it.customServices.orEmpty(),
                calendarEvents = it.calendarEvents.orEmpty(),
            )
        }
    } catch (e: Exception) {
        null
    }

    /** Full backup: shows, settings (including API key) and custom sites. */
    fun exportJson(): String = gson.toJson(current)

    /** Replace everything with a backup. Returns the number of shows restored, or null if the file isn't a backup. */
    fun importJson(json: String): Int? {
        val restored = parse(json) ?: return null
        if (restored.shows.isEmpty() && restored.settings.tmdbKey.isBlank()) return null
        edit { restored }
        return restored.shows.size
    }

    @Synchronized
    fun edit(block: (AppState) -> AppState) {
        _state.update(block)
        prefs.edit().putString("state", gson.toJson(_state.value)).apply()
    }

    fun upsertShow(show: TrackedShow) = edit { st ->
        val others = st.shows.filterNot { it.id == show.id }
        st.copy(shows = (others + show).sortedBy { it.name.lowercase() })
    }

    fun updateShow(id: Int, block: (TrackedShow) -> TrackedShow) = edit { st ->
        st.copy(shows = st.shows.map { if (it.id == id) block(it) else it })
    }

    fun removeShow(id: Int) = edit { st -> st.copy(shows = st.shows.filterNot { it.id == id }) }

    fun updateSettings(block: (Settings) -> Settings) = edit { it.copy(settings = block(it.settings)) }

    fun addCustomService(name: String, url: String) = edit { st ->
        val id = "custom_" + System.currentTimeMillis()
        val fixedUrl = if (url.startsWith("http")) url else "https://$url"
        st.copy(customServices = st.customServices + StreamingService(id, name, 0xFF7E57C2, fixedUrl, listOf(name), custom = true))
    }

    fun removeCustomService(id: String) = edit { st ->
        st.copy(
            customServices = st.customServices.filterNot { it.id == id },
            shows = st.shows.map { if (it.serviceId == id) it.copy(serviceId = "other") else it },
        )
    }

    companion object {
        @Volatile private var instance: Store? = null
        fun get(context: Context): Store =
            instance ?: synchronized(this) {
                instance ?: Store(context.applicationContext).also { instance = it }
            }
    }
}
