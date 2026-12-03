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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.showtracker.app.data.AppState
import com.showtracker.app.data.StreamingService
import com.showtracker.app.data.Store
import com.showtracker.app.data.TrackedShow
import com.showtracker.app.sync.CalendarSync
import kotlin.concurrent.thread

@Composable
fun ShowsScreen(state: AppState, store: Store, onAddShows: () -> Unit) {
    var editing by remember { mutableStateOf<Int?>(null) }

    Column(Modifier.fillMaxSize()) {
        Text(
            "My shows (${state.shows.size})",
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
        )
        if (state.shows.isEmpty()) {
            EmptyState("Add shows from Netflix, Apple TV+, Disney+, Max and more.", "Find a show", onAddShows)
        } else LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(state.shows, key = { it.id }) { show ->
                ShowRow(show, store) { editing = show.id }
            }
        }
    }

    val current = state.shows.firstOrNull { it.id == editing }
    if (current != null) {
        EditShowDialog(current, state, store, onDismiss = { editing = null })
    }
}

@Composable
private fun ShowRow(show: TrackedShow, store: Store, onClick: () -> Unit) {
    ElevatedCard(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Poster(show.posterPath, 48.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(show.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val next = show.upcoming.firstOrNull()
                val line = when {
                    next != null -> "Next: ${next.code} · ${friendlyDate(next.airDate)}"
                    show.status == "Ended" || show.status == "Canceled" -> "Series ${show.status?.lowercase()}"
                    else -> "No new episodes announced"
                }
                Text(line, style = MaterialTheme.typography.bodySmall)
                Spacer(Modifier.height(4.dp))
                ServiceChip(store.service(show.serviceId))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditShowDialog(show: TrackedShow, state: AppState, store: Store, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var pickTime by remember { mutableStateOf(false) }
    var pickService by remember { mutableStateOf(false) }
    val service = store.service(show.serviceId)
    val h = show.watchHour ?: state.settings.defaultWatchHour
    val m = show.watchMinute ?: state.settings.defaultWatchMinute

    fun resyncCalendar() {
        if (store.current.settings.calendarSync) thread { runCatching { CalendarSync.sync(context) } }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(show.name) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Streaming on", style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 6.dp)) {
                    ServiceChip(service)
                    Spacer(Modifier.width(8.dp))
                    TextButton(onClick = { pickService = true }) { Text("Change") }
                }
                OutlinedButton(onClick = { openUrl(context, service.urlFor(show.name)) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Open in ${service.name}")
                }
                Spacer(Modifier.height(12.dp))
                Text("My watch time", style = MaterialTheme.typography.labelLarge)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        formatTime(h, m) + if (show.watchHour == null) " (default)" else "",
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { pickTime = true }) { Text("Set") }
                    if (show.watchHour != null) {
                        TextButton(onClick = {
                            store.updateShow(show.id) { it.copy(watchHour = null, watchMinute = null) }
                            resyncCalendar()
                        }) { Text("Reset") }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("New-episode alerts", modifier = Modifier.weight(1f))
                    Switch(checked = show.notify, onCheckedChange = { v -> store.updateShow(show.id) { it.copy(notify = v) } })
                }
                show.latestAired?.let {
                    Spacer(Modifier.height(8.dp))
                    Text("Latest: ${it.code} · ${friendlyDate(it.airDate)}", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        dismissButton = {
            TextButton(onClick = {
                store.removeShow(show.id)
                resyncCalendar()
                onDismiss()
            }) { Text("Stop tracking", color = Color(0xFFD32F2F)) }
        },
    )

    if (pickTime) {
        TimePickerDialog(h, m, onDismiss = { pickTime = false }) { hh, mm ->
            store.updateShow(show.id) { it.copy(watchHour = hh, watchMinute = mm) }
            pickTime = false
            resyncCalendar()
        }
    }
    if (pickService) {
        ServicePickerDialog(store.allServices, show.serviceId, suggested = emptyList(), onDismiss = { pickService = false }) { s ->
            store.updateShow(show.id) { it.copy(serviceId = s.id) }
            pickService = false
            resyncCalendar()
        }
    }
}

/** Radio list of every streaming service, with TMDB-detected ones listed first. */
@Composable
fun ServicePickerDialog(
    services: List<StreamingService>,
    selectedId: String?,
    suggested: List<String>,
    onDismiss: () -> Unit,
    onPick: (StreamingService) -> Unit,
) {
    val ordered = services.sortedByDescending { it.id in suggested }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Where do you watch it?") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                ordered.forEach { s ->
                    Row(
                        Modifier.fillMaxWidth().clickable { onPick(s) }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = s.id == selectedId, onClick = { onPick(s) })
                        Text(s.name, modifier = Modifier.weight(1f))
                        if (s.id in suggested) {
                            Text("Available", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
