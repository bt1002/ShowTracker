package com.showtracker.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.showtracker.app.data.AppState
import com.showtracker.app.data.Store
import com.showtracker.app.data.StreamingServices
import com.showtracker.app.data.Tmdb
import com.showtracker.app.data.TrackedShow
import com.showtracker.app.data.TvSearchResult
import com.showtracker.app.sync.CalendarSync
import com.showtracker.app.sync.ShowRefresher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AddScreen(state: AppState, store: Store, snackbar: SnackbarHostState, onGoToSettings: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<TvSearchResult>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var picking by remember { mutableStateOf<TvSearchResult?>(null) }
    var suggested by remember { mutableStateOf<List<String>>(emptyList()) }
    var adding by remember { mutableStateOf<Int?>(null) }
    var mode by rememberSaveable { mutableIntStateOf(0) }

    if (state.settings.tmdbKey.isBlank()) {
        EmptyState("Add your free TMDB API key in Settings to search for shows.", "Open Settings", onGoToSettings)
        return
    }

    fun search() {
        if (query.isBlank()) return
        focus.clearFocus()
        loading = true
        scope.launch {
            try {
                results = withContext(Dispatchers.IO) { Tmdb.create(state.settings.tmdbKey).searchTv(query.trim()).results }
                if (results.isEmpty()) snackbar.showSnackbar("No shows found")
            } catch (e: Exception) {
                snackbar.showSnackbar("Search failed: ${e.message}")
            } finally {
                loading = false
            }
        }
    }

    // Look up where the show streams in your region, then let the user confirm the service.
    var preferred by remember { mutableStateOf<String?>(null) }

    fun choose(r: TvSearchResult, preferredService: String? = null) {
        preferred = preferredService
        scope.launch {
            suggested = try {
                withContext(Dispatchers.IO) {
                    val prov = Tmdb.create(state.settings.tmdbKey).watchProviders(r.id).results?.get(state.settings.region)
                    val names = (prov?.flatrate.orEmpty() + prov?.ads.orEmpty() + prov?.free.orEmpty()).map { it.providerName }
                    names.mapNotNull { StreamingServices.matchProvider(it, store.allServices)?.id }.distinct()
                }
            } catch (e: Exception) {
                emptyList()
            }
            picking = r
        }
    }

    fun add(r: TvSearchResult, serviceId: String) {
        picking = null
        adding = r.id
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val base = TrackedShow(id = r.id, name = r.name, posterPath = r.posterPath, serviceId = serviceId)
                    val fetched = ShowRefresher.fetch(Tmdb.create(state.settings.tmdbKey), base)
                    // Mark what's already aired as "seen" so we only alert on future episodes (0 = nothing aired yet).
                    store.upsertShow(fetched.copy(lastSeenEpisodeId = fetched.latestAired?.id ?: 0))
                    if (store.current.settings.calendarSync) runCatching { CalendarSync.sync(context) }
                }
                snackbar.showSnackbar("Tracking ${r.name}")
            } catch (e: Exception) {
                snackbar.showSnackbar("Couldn't add: ${e.message}")
            } finally {
                adding = null
            }
        }
    }

    val trackedIds = state.shows.map { it.id }.toSet()

    Column(Modifier.fillMaxSize()) {
        Text(
            "Add a show",
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp),
        )
        TabRow(selectedTabIndex = mode) {
            Tab(selected = mode == 0, onClick = { mode = 0 }, text = { Text("Search") })
            Tab(selected = mode == 1, onClick = { mode = 1 }, text = { Text("Browse by service") })
        }
        if (mode == 1) {
            BrowseContent(state, store, adding) { r, serviceId -> choose(r, serviceId) }
        } else Column {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search any show…") },
                singleLine = true,
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(8.dp))
            Button(onClick = { search() }, enabled = !loading) { Text("Go") }
        }
        if (loading) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) { CircularProgressIndicator() }
        }
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(results, key = { it.id }) { r ->
                val tracked = r.id in trackedIds
                ElevatedCard(Modifier.fillMaxWidth().clickable(enabled = !tracked && adding == null) { choose(r) }) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Poster(r.posterPath, 48.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(r.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            r.firstAirDate?.take(4)?.takeIf { it.isNotBlank() }?.let {
                                Text(it, style = MaterialTheme.typography.labelSmall)
                            }
                            Text(r.overview.orEmpty(), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.width(8.dp))
                        when {
                            adding == r.id -> CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                            tracked -> Icon(Icons.Filled.Check, "Tracking", tint = MaterialTheme.colorScheme.primary)
                            else -> Icon(Icons.Filled.Add, "Add")
                        }
                    }
                }
            }
        }
        }
    }

    picking?.let { r ->
        ServicePickerDialog(
            services = store.allServices,
            selectedId = preferred ?: suggested.firstOrNull(),
            suggested = suggested,
            onDismiss = { picking = null },
        ) { s -> add(r, s.id) }
    }
}
