package com.showtracker.app.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.NotificationsOff
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** Full-screen page for one tracked show: its upcoming episode schedule, plus quick actions. */
@Composable
fun ShowDetailScreen(show: TrackedShow, state: AppState, store: Store, onBack: () -> Unit, onEdit: () -> Unit) {
    val context = LocalContext.current
    val service = store.service(show.serviceId)
    val hour = show.watchHour ?: state.settings.defaultWatchHour
    val minute = show.watchMinute ?: state.settings.defaultWatchMinute
    var refreshing by remember { mutableStateOf(true) }

    BackHandler(onBack = onBack)

    // Pull the latest schedule (and episode descriptions) every time the page opens.
    LaunchedEffect(show.id) {
        refreshing = true
        withContext(Dispatchers.IO) { runCatching { ShowRefresher.refreshOne(context, show.id) } }
        refreshing = false
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
            Text(
                show.name,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (refreshing) CircularProgressIndicator(Modifier.size(20.dp).padding(end = 4.dp), strokeWidth = 2.dp)
            IconButton(onClick = onEdit) { Icon(Icons.Filled.Edit, "Edit show settings") }
        }

        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.Top) {
                    Poster(show.posterPath, 96.dp)
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        ServiceChip(service)
                        Spacer(Modifier.height(8.dp))
                        show.status?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        Text(
                            "Watch time ${formatTime(hour, minute)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                if (show.notify) Icons.Filled.NotificationsActive else Icons.Filled.NotificationsOff,
                                null,
                                Modifier.size(16.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                if (show.notify) "New-episode alerts on" else "Alerts off",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        Button(onClick = { openUrl(context, service.urlFor(show.name)) }) { Text("Open in ${service.name}") }
                    }
                }
            }

            item { SectionHeader("Upcoming episodes (${show.upcoming.size})") }
            if (show.upcoming.isEmpty()) {
                item {
                    Text(
                        when {
                            refreshing -> "Checking for new episodes…"
                            show.status == "Ended" || show.status == "Canceled" -> "This series has ${show.status?.lowercase()}."
                            else -> "No upcoming episodes announced yet. You'll get an alert when new ones are out."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            } else {
                items(show.upcoming, key = { it.id }) { ep ->
                    EpisodeRow(ep, highlight = ep == show.upcoming.first(), timeLabel = formatTime(hour, minute))
                }
            }

            show.latestAired?.let { ep ->
                item { SectionHeader("Latest episode") }
                item { EpisodeRow(ep, highlight = false, timeLabel = null) }
            }
        }
    }
}

@Composable
private fun EpisodeRow(ep: Episode, highlight: Boolean, timeLabel: String?) {
    val days = runCatching { ChronoUnit.DAYS.between(LocalDate.now(), LocalDate.parse(ep.airDate)) }.getOrNull()
    val countdown = when {
        days == null || days < 0 -> null
        days == 0L -> "Out today"
        days == 1L -> "Tomorrow"
        else -> "In $days days"
    }
    ElevatedCard(
        Modifier.fillMaxWidth(),
        colors = if (highlight) CardDefaults.elevatedCardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        else CardDefaults.elevatedCardColors(),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(ep.code, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(8.dp))
                Text(
                    ep.name?.takeIf { it.isNotBlank() } ?: "Episode ${ep.number}",
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (highlight && countdown != null) {
                    Text(countdown, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
            Text(
                friendlyDate(ep.airDate) + (timeLabel?.let { " · watch at $it" } ?: "") +
                    (ep.runtime?.let { " · $it min" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            ep.overview?.let {
                Spacer(Modifier.height(4.dp))
                Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
