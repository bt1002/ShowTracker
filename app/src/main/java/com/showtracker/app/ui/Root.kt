package com.showtracker.app.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.showtracker.app.data.StreamingService
import com.showtracker.app.data.Store
import com.showtracker.app.data.Tmdb
import com.showtracker.app.update.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

private data class Tab(val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("Schedule", Icons.Filled.CalendarMonth),
    Tab("My Shows", Icons.Filled.Tv),
    Tab("Add", Icons.Filled.Search),
    Tab("Settings", Icons.Filled.Settings),
)

@Composable
fun ShowTrackerRoot() {
    val context = LocalContext.current
    val store = remember { Store.get(context) }
    val state by store.state.collectAsStateWithLifecycle()
    // Send first-time users to Settings to paste their TMDB key.
    var tab by rememberSaveable { mutableIntStateOf(if (state.settings.tmdbKey.isBlank()) 3 else 0) }
    val snackbar = remember { SnackbarHostState() }

    // Quietly look for a newer build once per launch.
    LaunchedEffect(Unit) {
        val update = withContext(Dispatchers.IO) {
            runCatching { Updater.check(store.current.settings.githubToken) }.getOrNull()
        }
        if (update != null) {
            val r = snackbar.showSnackbar(
                "Version 1.${update.versionCode} is available",
                actionLabel = "Update",
                duration = SnackbarDuration.Long,
            )
            if (r == SnackbarResult.ActionPerformed) tab = 3
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                tabs.forEachIndexed { i, t ->
                    NavigationBarItem(
                        selected = tab == i,
                        onClick = { tab = i },
                        icon = { Icon(t.icon, contentDescription = t.label) },
                        label = { Text(t.label) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (tab) {
                0 -> ScheduleScreen(state, store, snackbar, onAddShows = { tab = 2 })
                1 -> ShowsScreen(state, store, onAddShows = { tab = 2 })
                2 -> AddScreen(state, store, snackbar, onGoToSettings = { tab = 3 })
                else -> SettingsScreen(state, store, snackbar)
            }
        }
    }
}

// ---------- shared bits ----------

fun openUrl(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, "No app can open this link", Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun ServiceChip(service: StreamingService) {
    val bg = Color(service.color)
    val fg = if (bg.brightness() > 0.5f) Color.Black else Color.White
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(service.name, color = fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun Color.brightness(): Float = 0.299f * red + 0.587f * green + 0.114f * blue

@Composable
fun Poster(path: String?, width: Dp = 56.dp) {
    val mod = Modifier
        .size(width, width * 1.5f)
        .clip(RoundedCornerShape(8.dp))
        .background(MaterialTheme.colorScheme.surfaceVariant)
    if (path != null) {
        AsyncImage(model = Tmdb.IMAGE_BASE + path, contentDescription = null, modifier = mod, contentScale = ContentScale.Crop)
    } else {
        Box(mod)
    }
}

fun friendlyDate(iso: String): String {
    val d = runCatching { LocalDate.parse(iso) }.getOrNull() ?: return iso
    val today = LocalDate.now()
    return when (d) {
        today -> "Today"
        today.plusDays(1) -> "Tomorrow"
        today.minusDays(1) -> "Yesterday"
        else -> {
            val dow = d.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())
            val fmt = if (d.year == today.year) "MMM d" else "MMM d, yyyy"
            "$dow, ${d.format(DateTimeFormatter.ofPattern(fmt))}"
        }
    }
}

fun formatTime(hour: Int, minute: Int): String {
    val h12 = if (hour % 12 == 0) 12 else hour % 12
    return "%d:%02d %s".format(h12, minute, if (hour < 12) "AM" else "PM")
}
