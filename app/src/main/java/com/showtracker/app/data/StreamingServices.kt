package com.showtracker.app.data

import android.net.Uri

/**
 * A streaming service the user can attach a show to.
 * [searchUrl] contains {q} which is replaced with the show title. On phones with the
 * service's app installed, Android usually opens these links straight in the app.
 * [matchNames] are used to auto-detect the service from TMDB "where to watch" data.
 */
data class StreamingService(
    val id: String,
    val name: String,
    val color: Long,
    val searchUrl: String,
    val matchNames: List<String> = listOf(name),
    val custom: Boolean = false,
) {
    fun urlFor(showName: String): String =
        if (searchUrl.contains("{q}")) searchUrl.replace("{q}", Uri.encode(showName)) else searchUrl
}

object StreamingServices {
    val builtIn: List<StreamingService> = listOf(
        StreamingService("netflix", "Netflix", 0xFFE50914, "https://www.netflix.com/search?q={q}"),
        StreamingService("apple", "Apple TV+", 0xFF2B2B2B, "https://tv.apple.com/search?term={q}",
            listOf("Apple TV+", "Apple TV Plus", "Apple TV")),
        StreamingService("prime", "Prime Video", 0xFF00A8E1, "https://www.amazon.com/s?k={q}&i=instant-video",
            listOf("Amazon Prime Video", "Prime Video", "Amazon Video")),
        StreamingService("disney", "Disney+", 0xFF113CCF, "https://www.disneyplus.com/search?q={q}",
            listOf("Disney Plus", "Disney+")),
        StreamingService("hulu", "Hulu", 0xFF1CE783, "https://www.hulu.com/search?q={q}"),
        StreamingService("max", "Max", 0xFF002BE7, "https://play.max.com/search?q={q}",
            listOf("Max", "HBO Max", "HBO")),
        StreamingService("peacock", "Peacock", 0xFF000000, "https://www.peacocktv.com/search?q={q}",
            listOf("Peacock", "Peacock Premium", "Peacock Premium Plus")),
        StreamingService("paramount", "Paramount+", 0xFF0064FF, "https://www.paramountplus.com/search/?q={q}",
            listOf("Paramount Plus", "Paramount+", "Paramount+ with Showtime")),
        StreamingService("youtube", "YouTube", 0xFFFF0000, "https://www.youtube.com/results?search_query={q}",
            listOf("YouTube", "YouTube Premium", "YouTube TV")),
        StreamingService("crunchyroll", "Crunchyroll", 0xFFF47521, "https://www.crunchyroll.com/search?q={q}"),
        StreamingService("starz", "Starz", 0xFF000000, "https://www.starz.com/us/en/search?q={q}"),
        StreamingService("mgm", "MGM+", 0xFFB8860B, "https://www.mgmplus.com/search?q={q}",
            listOf("MGM+", "MGM Plus")),
        StreamingService("amc", "AMC+", 0xFF222222, "https://www.amcplus.com/search?q={q}",
            listOf("AMC+", "AMC Plus")),
        StreamingService("britbox", "BritBox", 0xFF1D3B8B, "https://www.britbox.com/us/search?q={q}"),
        StreamingService("tubi", "Tubi", 0xFFFA382F, "https://tubitv.com/search/{q}",
            listOf("Tubi", "Tubi TV")),
        StreamingService("pluto", "Pluto TV", 0xFF2D2D2D, "https://pluto.tv/search/details?query={q}"),
        StreamingService("other", "Other / Live TV", 0xFF666666, "https://www.google.com/search?q={q}+watch"),
    )

    /** Find the best built-in or custom service for a TMDB provider name. */
    fun matchProvider(providerName: String, all: List<StreamingService>): StreamingService? {
        val p = providerName.lowercase()
        return all.firstOrNull { s -> s.matchNames.any { it.lowercase() == p } }
            ?: all.firstOrNull { s -> s.matchNames.any { p.startsWith(it.lowercase()) } }
    }
}
