package com.showtracker.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.showtracker.app.data.AppState
import com.showtracker.app.data.Store
import com.showtracker.app.data.StreamingService
import com.showtracker.app.data.StreamingServices
import com.showtracker.app.data.Tmdb
import com.showtracker.app.data.TmdbService
import com.showtracker.app.data.TvSearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

enum class BrowseSort(val label: String) { POPULAR("Popular"), NEW("New"), TOP("Top rated") }

/** Maps our streaming services to TMDB provider ids for one country (fetched once per launch). */
private object ProviderCache {
    private var region: String? = null
    private var ids: Map<String, String> = emptyMap()

    suspend fun get(api: TmdbService, region: String): Map<String, String> {
        if (this.region == region && ids.isNotEmpty()) return ids
        val providers = api.providerList(region).results
        // A service can have several TMDB entries (e.g. with/without ads); join them with "|" (= OR).
        ids = providers
            .mapNotNull { p -> StreamingServices.matchProvider(p.providerName, StreamingServices.builtIn)?.let { it.id to p.providerId } }
            .filter { it.first != "other" }
            .groupBy({ it.first }, { it.second })
            .mapValues { (_, v) -> v.distinct().joinToString("|") }
        this.region = region
        return ids
    }
}

@Composable
fun BrowseContent(
    state: AppState,
    store: Store,
    addingId: Int?,
    onPick: (TvSearchResult, String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val key = state.settings.tmdbKey
    val region = state.settings.region
    // Start on the service you track the most shows on.
    val favorite = state.shows.groupingBy { it.serviceId }.eachCount().filterKeys { it != "other" }
        .maxByOrNull { it.value }?.key ?: "netflix"
    var serviceId by rememberSaveable { mutableStateOf(favorite) }
    var sort by rememberSaveable { mutableStateOf(BrowseSort.POPULAR) }
    var providerIds by remember { mutableStateOf<Map<String, String>?>(null) }
    var results by remember { mutableStateOf<List<TvSearchResult>>(emptyList()) }
    var page by remember { mutableIntStateOf(0) }
    var totalPages by remember { mutableIntStateOf(1) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var menuOpen by remember { mutableStateOf(false) }
    // Bumped on every reset so a slow, outdated response can't overwrite the new list.
    var generation by remember { mutableIntStateOf(0) }
    val grid = rememberLazyGridState()
    val trackedIds = state.shows.map { it.id }.toSet()

    LaunchedEffect(key, region) {
        error = null
        providerIds = try {
            withContext(Dispatchers.IO) { ProviderCache.get(Tmdb.create(key), region) }
        } catch (e: Exception) {
            error = "Couldn't load streaming services: ${e.message}"
            null
        }
    }

    val available: List<StreamingService> = StreamingServices.builtIn.filter { providerIds?.containsKey(it.id) == true }
    if (providerIds != null && available.isNotEmpty() && serviceId !in available.map { it.id }) {
        serviceId = available.first().id
    }

    fun loadMore(reset: Boolean) {
        val ids = providerIds?.get(serviceId) ?: return
        if (loading) return
        if (!reset && page >= totalPages) return
        val next = if (reset) 1 else page + 1
        val myGen = generation
        loading = true
        error = null
        scope.launch {
            try {
                val r = withContext(Dispatchers.IO) {
                    val api = Tmdb.create(key)
                    when (sort) {
                        BrowseSort.POPULAR -> api.discoverTv(ids, region, "popularity.desc", next)
                        BrowseSort.NEW -> api.discoverTv(
                            ids, region, "first_air_date.desc", next,
                            minVotes = 5, airedBefore = LocalDate.now().toString(),
                        )
                        BrowseSort.TOP -> api.discoverTv(ids, region, "vote_average.desc", next, minVotes = 300)
                    }
                }
                if (myGen != generation) return@launch
                val merged = if (reset) r.results else results + r.results
                results = merged.distinctBy { it.id }
                page = r.page
                totalPages = r.totalPages
            } catch (e: Exception) {
                error = "Couldn't load shows: ${e.message}"
            } finally {
                if (myGen == generation) loading = false
            }
        }
    }

    // Reload from the top whenever the service or sort changes.
    LaunchedEffect(serviceId, sort, providerIds) {
        if (providerIds == null) return@LaunchedEffect
        generation++
        results = emptyList()
        page = 0
        totalPages = 1
        loading = false
        grid.scrollToItem(0)
        loadMore(reset = true)
    }

    // Infinite scroll: fetch the next page as you near the bottom.
    val nearEnd by remember {
        derivedStateOf {
            val last = grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= grid.layoutInfo.totalItemsCount - 6
        }
    }
    LaunchedEffect(grid) {
        snapshotFlow { nearEnd }.collect { if (it && results.isNotEmpty()) loadMore(reset = false) }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box {
                val current = store.service(serviceId)
                OutlinedButton(onClick = { menuOpen = true }, enabled = available.isNotEmpty()) {
                    Dot(Color(current.color))
                    Spacer(Modifier.width(8.dp))
                    Text(current.name)
                    Icon(Icons.Filled.ArrowDropDown, null)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    available.forEach { svc ->
                        DropdownMenuItem(
                            text = { Text(svc.name) },
                            leadingIcon = { Dot(Color(svc.color)) },
                            onClick = {
                                serviceId = svc.id
                                menuOpen = false
                            },
                        )
                    }
                }
            }
        }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BrowseSort.entries.forEach { s ->
                FilterChip(selected = sort == s, onClick = { sort = s }, label = { Text(s.label) })
            }
        }

        error?.let {
            Column(Modifier.padding(16.dp)) {
                Text(it, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { loadMore(reset = results.isEmpty()) }) { Text("Try again") }
            }
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(104.dp),
            state = grid,
            contentPadding = PaddingValues(16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(results, key = { it.id }) { r ->
                PosterTile(r, tracked = r.id in trackedIds, adding = addingId == r.id) {
                    if (r.id !in trackedIds && addingId == null) onPick(r, serviceId)
                }
            }
            if (loading) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
            }
        }
    }
}

@Composable
private fun Dot(color: Color) {
    Box(Modifier.size(10.dp).clip(CircleShape).background(color))
}

@Composable
private fun PosterTile(r: TvSearchResult, tracked: Boolean, adding: Boolean, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick)) {
        Box {
            val shape = RoundedCornerShape(10.dp)
            Box(
                Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(shape)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
            ) {
                if (r.posterPath != null) {
                    AsyncImage(
                        model = Tmdb.IMAGE_BASE + r.posterPath,
                        contentDescription = r.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text(r.name, modifier = Modifier.padding(8.dp), style = MaterialTheme.typography.labelMedium)
                }
            }
            if (tracked || adding) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).size(28.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary),
                    contentAlignment = Alignment.Center,
                ) {
                    if (adding) {
                        CircularProgressIndicator(
                            Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Icon(Icons.Filled.Check, "Tracking", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        Text(
            r.name,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp),
        )
        r.firstAirDate?.take(4)?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
