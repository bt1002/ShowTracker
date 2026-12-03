package com.showtracker.app.data

import com.google.gson.JsonParser
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

data class Scores(val imdb: String? = null, val rottenTomatoes: String? = null)

/**
 * IMDb (and, when OMDb has it, Rotten Tomatoes) ratings via OMDb — free key at omdbapi.com,
 * 1,000 lookups a day. TMDB gives us the IMDb id; OMDb turns it into ratings. Cached for the session.
 */
object Ratings {
    private val client = OkHttpClient()
    private val cache = ConcurrentHashMap<Int, Scores>()

    fun cached(tmdbId: Int): Scores? = cache[tmdbId]

    suspend fun lookup(tmdbId: Int, tmdbKey: String, omdbKey: String): Scores? {
        cache[tmdbId]?.let { return it }
        val imdbId = Tmdb.create(tmdbKey).externalIds(tmdbId).imdbId
        val scores = if (imdbId.isNullOrBlank()) Scores() else {
            val url = "https://www.omdbapi.com/".toHttpUrl().newBuilder()
                .addQueryParameter("i", imdbId)
                .addQueryParameter("apikey", omdbKey.trim())
                .build()
            client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
                if (!resp.isSuccessful) return null // bad key or daily limit; try again later
                val json = JsonParser.parseString(resp.body?.string().orEmpty()).asJsonObject
                val imdb = json.get("imdbRating")?.asString?.takeIf { it != "N/A" }
                val rt = json.getAsJsonArray("Ratings")?.map { it.asJsonObject }
                    ?.firstOrNull { it.get("Source")?.asString == "Rotten Tomatoes" }
                    ?.get("Value")?.asString
                Scores(imdb, rt)
            }
        }
        cache[tmdbId] = scores
        return scores
    }
}
