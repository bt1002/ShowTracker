package com.showtracker.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.showtracker.app.data.AppState
import com.showtracker.app.data.Episode
import com.showtracker.app.data.Store
import com.showtracker.app.data.TrackedShow
import com.showtracker.app.sync.ShowRefresher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable
fun ScheduleScreen(state: AppState, store: Store, snackbar: SnackbarHostState, onAddShows: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }
    var opened by rememberSaveable { mutableStateOf<Int?>(null) }
    var editing by remember { mutableStateOf<Int?>(null) }

    // Tapping an episode opens that show's page; back returns to the schedule.
    val openShow = state.shows.firstOrNull { it.id == opened }
    if (openShow != null) {
        ShowDetailScreen(openShow, state, store, onBack = { opened = null }, onEdit = { editing = openShow.id })
        state.shows.firstOrNull { it.id == editing }?.let {
            EditShowDialog(it, state, store, onDismiss = { editing = null })
        }
        return
    }

    fun refresh() {
        if (refreshing) return
        refreshing = true
        scope.launch {
            val r = withContext(Dispatchers.IO) { ShowRefresher.refreshAll(context) }
            refreshing = false
            r.onSuccess { n -> snackbar.showSnackbar(if (n > 0) "$n new episode(s)!" else "Schedule is up to date") }
                .onFailure { snackbar.showSnackbar(it.message ?: "Couldn't refresh") }
        }
    }

    val weekAgo = LocalDate.now().minusDays(7).toString()
    val recent = state.shows.mapNotNull { s -> s.latestAired?.takeIf { it.airDate >= weekAgo }?.let { s to it } }
        .sortedByDescending { it.second.airDate }
    val upcoming = state.shows.flatMap { s -> s.upcoming.map { s to it } }
        .sortedWith(compareBy({ it.second.airDate }, { it.first.name }))
        .groupBy { it.second.airDate }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Watch schedule", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            if (refreshing) {
                CircularProgressIndicator(Modifier.size(24.dp).padding(2.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(12.dp))
            } else {
                IconButton(onClick = { refresh() }) { Icon(Icons.Filled.Refresh, "Refresh") }
            }
        }

        if (state.shows.isEmpty()) {
            EmptyState("You're not tracking any shows yet.", "Find a show", onAddShows)
        } else LazyColumn(
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (recent.isNotEmpty()) {
                item { SectionHeader("Out now — this week") }
                items(recent, key = { "r" + it.second.id }) { (show, ep) ->
                    EpisodeCard(show, ep, store, timeLabel = friendlyDate(ep.airDate)) {
                        opened = show.id
                    }
                }
            }
            if (upcoming.isEmpty()) {
                item {
                    Text(
                        "No upcoming episodes announced yet. Tap refresh to check again.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 16.dp),
                    )
                }
            }
            upcoming.forEach { (date, eps) ->
                item(key = "h$date") { SectionHeader(friendlyDate(date)) }
                items(eps, key = { "u" + it.second.id }) { (show, ep) ->
                    val h = show.watchHour ?: state.settings.defaultWatchHour
                    val m = show.watchMinute ?: state.settings.defaultWatchMinute
                    EpisodeCard(show, ep, store, timeLabel = "Watch at ${formatTime(h, m)}") {
                        opened = show.id
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 12.dp, bottom = 2.dp),
    )
}

@Composable
private fun EpisodeCard(show: TrackedShow, ep: Episode, store: Store, timeLabel: String, onClick: () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Poster(show.posterPath, 44.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(show.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    ep.code + (ep.name?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ServiceChip(store.service(show.serviceId))
                    Spacer(Modifier.width(8.dp))
                    Text(timeLabel, style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
fun EmptyState(message: String, action: String, onAction: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onAction) { Text(action) }
    }
}
