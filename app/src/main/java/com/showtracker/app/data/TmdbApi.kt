package com.showtracker.app.data

import com.google.gson.annotations.SerializedName
import okhttp3.OkHttpClient
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * The Movie Database (TMDB) API. Free key: https://www.themoviedb.org/settings/api
 * Accepts either a v3 "API Key" or a v4 "Read Access Token" (starts with "eyJ").
 */
interface TmdbService {
    @GET("search/tv")
    suspend fun searchTv(@Query("query") query: String, @Query("page") page: Int = 1): SearchResponse

    @GET("tv/{id}")
    suspend fun tvDetails(@Path("id") id: Int): TvDetails

    @GET("tv/{id}/season/{season}")
    suspend fun season(@Path("id") id: Int, @Path("season") season: Int): SeasonDetails

    @GET("tv/{id}/watch/providers")
    suspend fun watchProviders(@Path("id") id: Int): WatchProvidersResponse

    @GET("tv/{id}/external_ids")
    suspend fun externalIds(@Path("id") id: Int): ExternalIds

    /** Every streaming service TMDB knows about in a country. */
    @GET("watch/providers/tv")
    suspend fun providerList(@Query("watch_region") region: String): ProviderListResponse

    /** A TV network/streamer's own record, used to confirm network ids. */
    @GET("network/{id}")
    suspend fun network(@Path("id") id: Int): NetworkInfo

    /**
     * Discover shows. Pass [networks] (originals: first aired on that network) or
     * [providers] (anything currently streaming there); ids joined with "|" mean OR.
     */
    @GET("discover/tv")
    suspend fun discoverTv(
        @Query("sort_by") sortBy: String,
        @Query("page") page: Int,
        @Query("with_networks") networks: String? = null,
        @Query("with_watch_providers") providers: String? = null,
        @Query("watch_region") region: String? = null,
        @Query("with_watch_monetization_types") monetization: String? = null,
        @Query("vote_count.gte") minVotes: Int? = null,
        @Query("first_air_date.lte") airedBefore: String? = null,
    ): SearchResponse
}

object Tmdb {
    const val IMAGE_BASE = "https://image.tmdb.org/t/p/w342"

    fun create(apiKey: String): TmdbService {
        val key = apiKey.trim()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val original = chain.request()
                val request = if (key.startsWith("eyJ")) {
                    original.newBuilder().header("Authorization", "Bearer $key").build()
                } else {
                    val url = original.url.newBuilder().addQueryParameter("api_key", key).build()
                    original.newBuilder().url(url).build()
                }
                chain.proceed(request)
            }
            .build()
        return Retrofit.Builder()
            .baseUrl("https://api.themoviedb.org/3/")
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(TmdbService::class.java)
    }
}

data class SearchResponse(
    val results: List<TvSearchResult> = emptyList(),
    val page: Int = 1,
    @SerializedName("total_pages") val totalPages: Int = 1,
)

data class ProviderListResponse(val results: List<Provider> = emptyList())

data class TvSearchResult(
    val id: Int,
    val name: String,
    val overview: String? = null,
    @SerializedName("poster_path") val posterPath: String? = null,
    @SerializedName("first_air_date") val firstAirDate: String? = null,
    @SerializedName("vote_average") val voteAverage: Double? = null,
    @SerializedName("vote_count") val voteCount: Int? = null,
)

data class ExternalIds(@SerializedName("imdb_id") val imdbId: String? = null)

data class TvDetails(
    val id: Int,
    val name: String,
    val overview: String? = null,
    val status: String? = null,
    @SerializedName("poster_path") val posterPath: String? = null,
    @SerializedName("last_episode_to_air") val lastEpisodeToAir: TmdbEpisode? = null,
    @SerializedName("next_episode_to_air") val nextEpisodeToAir: TmdbEpisode? = null,
    val networks: List<Network>? = null,
)

data class Network(val name: String)

data class NetworkInfo(val id: Int, val name: String? = null)

data class TmdbEpisode(
    val id: Int,
    val name: String? = null,
    val overview: String? = null,
    @SerializedName("air_date") val airDate: String? = null,
    @SerializedName("episode_number") val episodeNumber: Int = 0,
    @SerializedName("season_number") val seasonNumber: Int = 0,
    val runtime: Int? = null,
)

data class SeasonDetails(val episodes: List<TmdbEpisode> = emptyList())

data class WatchProvidersResponse(val results: Map<String, RegionProviders>? = null)

data class RegionProviders(
    val link: String? = null,
    val flatrate: List<Provider>? = null,
    val free: List<Provider>? = null,
    val ads: List<Provider>? = null,
)

data class Provider(
    @SerializedName("provider_id") val providerId: Int,
    @SerializedName("provider_name") val providerName: String,
)
