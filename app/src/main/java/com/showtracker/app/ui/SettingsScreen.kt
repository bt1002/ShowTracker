package com.showtracker.app.ui

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.showtracker.app.BuildConfig
import com.showtracker.app.data.AppState
import com.showtracker.app.data.Store
import com.showtracker.app.sync.CalendarSync
import com.showtracker.app.sync.DeviceCalendar
import com.showtracker.app.sync.RefreshWorker
import com.showtracker.app.sync.ShowRefresher
import com.showtracker.app.update.UpdateInfo
import com.showtracker.app.update.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun SettingsScreen(state: AppState, store: Store, snackbar: SnackbarHostState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val s = state.settings
    var key by remember(s.tmdbKey) { mutableStateOf(s.tmdbKey) }
    var region by remember(s.region) { mutableStateOf(s.region) }
    var omdb by remember(s.omdbKey) { mutableStateOf(s.omdbKey) }
    var pickTime by remember { mutableStateOf(false) }
    var calendars by remember { mutableStateOf<List<DeviceCalendar>?>(null) }
    var addService by remember { mutableStateOf(false) }
    var token by remember(s.githubToken) { mutableStateOf(s.githubToken) }
    var updateStatus by remember { mutableStateOf<String?>(null) }
    var pendingUpdate by remember { mutableStateOf<UpdateInfo?>(null) }
    var progress by remember { mutableStateOf<Float?>(null) }

    fun checkForUpdate() {
        updateStatus = "Checking…"
        scope.launch {
            try {
                val info = withContext(Dispatchers.IO) { Updater.check(store.current.settings.githubToken) }
                pendingUpdate = info
                updateStatus = if (info == null) "You're on the latest version." else "Version 1.${info.versionCode} is available."
            } catch (e: Exception) {
                updateStatus = e.message ?: "Couldn't check for updates"
            }
        }
    }

    fun installUpdate(info: UpdateInfo) {
        if (!Updater.canInstall(context)) {
            scope.launch { snackbar.showSnackbar("Allow Show Tracker to install updates, then come back and tap Update again") }
            Updater.openInstallPermissionSettings(context)
            return
        }
        progress = 0f
        scope.launch {
            try {
                val apk = withContext(Dispatchers.IO) {
                    Updater.download(context, info, store.current.settings.githubToken) { p -> progress = p }
                }
                updateStatus = "Installing…"
                withContext(Dispatchers.IO) { Updater.install(context, apk) }
            } catch (e: Exception) {
                updateStatus = "Update failed: ${e.message}"
            } finally {
                progress = null
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(store.exportJson().toByteArray()) }
                }.isSuccess
            }
            snackbar.showSnackbar(if (ok) "Backup saved" else "Couldn't save the backup")
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val restored = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
                        ?.let { store.importJson(it) }
                }.getOrNull()
            }
            if (restored != null) {
                RefreshWorker.runNow(context)
                snackbar.showSnackbar("Restored $restored show(s)")
            } else {
                snackbar.showSnackbar("That file isn't a Show Tracker backup")
            }
        }
    }

    fun loadCalendars() {
        scope.launch {
            val list = withContext(Dispatchers.IO) { CalendarSync.listCalendars(context) }
            if (list.isEmpty()) snackbar.showSnackbar("No writable calendars found. Add a Google account in phone Settings.")
            else calendars = list
        }
    }

    fun syncCalendarNow() {
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { CalendarSync.sync(context) } }
            snackbar.showSnackbar(if (r.isSuccess) "Calendar updated" else "Calendar sync failed: ${r.exceptionOrNull()?.message}")
        }
    }

    val calPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { granted ->
        if (granted.values.all { it }) loadCalendars()
        else scope.launch { snackbar.showSnackbar("Calendar permission is needed to sync your schedule") }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(16.dp))

        // --- TMDB ---
        SectionHeader("Show data (TMDB)")
        Text(
            "Episode dates come from The Movie Database. Get a free API key at themoviedb.org → Settings → API, then paste the \"API Key\" or \"API Read Access Token\" here.",
            style = MaterialTheme.typography.bodySmall,
        )
        TextButton(onClick = { openUrl(context, "https://www.themoviedb.org/settings/api") }) { Text("Get a free key") }
        OutlinedTextField(
            value = key, onValueChange = { key = it }, label = { Text("TMDB API key") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = region, onValueChange = { region = it.uppercase().take(2) },
            label = { Text("Country for streaming availability (e.g. US, GB, CA)") },
            singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = omdb, onValueChange = { omdb = it },
            label = { Text("OMDb key for IMDb ratings (optional)") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        TextButton(onClick = { openUrl(context, "https://www.omdbapi.com/apikey.aspx") }) { Text("Get a free OMDb key") }
        Button(
            onClick = {
                store.updateSettings {
                    it.copy(tmdbKey = key.trim(), region = region.ifBlank { "US" }, omdbKey = omdb.trim())
                }
                scope.launch { snackbar.showSnackbar("Saved") }
            },
            enabled = key.trim() != s.tmdbKey || region != s.region || omdb.trim() != s.omdbKey,
        ) { Text("Save") }

        Divider()

        // --- Schedule & alerts ---
        SectionHeader("Schedule & alerts")
        Row(Modifier.fillMaxWidth().clickable { pickTime = true }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Default watch time")
                Text("Used for your schedule and calendar events", style = MaterialTheme.typography.bodySmall)
            }
            Text(formatTime(s.defaultWatchHour, s.defaultWatchMinute), color = MaterialTheme.colorScheme.primary)
        }
        ToggleRow("New-episode notifications", "Checks every few hours", s.notifications) { v ->
            store.updateSettings { it.copy(notifications = v) }
        }
        OutlinedButton(onClick = {
            scope.launch {
                snackbar.showSnackbar("Checking for new episodes…")
                val r = withContext(Dispatchers.IO) { ShowRefresher.refreshAll(context) }
                snackbar.showSnackbar(r.fold({ "Done — $it new episode(s)" }, { it.message ?: "Refresh failed" }))
            }
        }) { Text("Check for new episodes now") }

        Divider()

        // --- Google Calendar ---
        SectionHeader("Google Calendar")
        Text(
            "Adds each upcoming episode to a calendar at your watch time. Pick a calendar under your Google account and it will sync to Google Calendar automatically.",
            style = MaterialTheme.typography.bodySmall,
        )
        ToggleRow("Sync schedule to calendar", s.calendarName?.let { "Using: $it" } ?: "No calendar chosen", s.calendarSync) { v ->
            if (v) {
                if (CalendarSync.hasPermission(context)) loadCalendars()
                else calPermission.launch(arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR))
            } else {
                scope.launch {
                    withContext(Dispatchers.IO) { runCatching { CalendarSync.clearAll(context) } }
                    store.updateSettings { it.copy(calendarSync = false) }
                    snackbar.showSnackbar("Removed upcoming episodes from your calendar")
                }
            }
        }
        if (s.calendarSync) {
            Row {
                TextButton(onClick = { loadCalendars() }) { Text("Change calendar") }
                TextButton(onClick = { syncCalendarNow() }) { Text("Sync now") }
            }
        }

        Divider()

        // --- Streaming services ---
        SectionHeader("Streaming services")
        Text(
            "Built in: Netflix, Apple TV+, Prime Video, Disney+, Hulu, Max, Peacock, Paramount+, YouTube, Crunchyroll, Starz, MGM+, AMC+, BritBox, Tubi and Pluto TV. Add any other site below.",
            style = MaterialTheme.typography.bodySmall,
        )
        state.customServices.forEach { cs ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(cs.name)
                    Text(cs.searchUrl, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                }
                IconButton(onClick = { store.removeCustomService(cs.id) }) { Icon(Icons.Filled.Delete, "Remove") }
            }
        }
        OutlinedButton(onClick = { addService = true }) { Text("Add a streaming site") }

        Divider()

        // --- Backup ---
        SectionHeader("Backup")
        Text(
            "Saves your shows, settings and TMDB key to a file (for example in Google Drive) so you can restore them after reinstalling or on a new phone.",
            style = MaterialTheme.typography.bodySmall,
        )
        Row {
            OutlinedButton(onClick = { exportLauncher.launch("ShowTracker-backup.json") }) { Text("Export") }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/json", "application/octet-stream", "text/plain")) }) {
                Text("Import")
            }
        }

        Divider()

        // --- Updates ---
        SectionHeader("App updates")
        Text("Installed: version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(8.dp))
        val p = progress
        val info = pendingUpdate
        when {
            p != null -> {
                Text("Downloading… ${(p * 100).toInt()}%")
                LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
            }
            info != null -> Button(onClick = { installUpdate(info) }) { Text("Update to version 1.${info.versionCode}") }
            else -> OutlinedButton(onClick = { checkForUpdate() }) { Text("Check for updates") }
        }
        updateStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp)) }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = token, onValueChange = { token = it },
            label = { Text("GitHub token (only needed while the repo is private)") },
            singleLine = true, visualTransformation = PasswordVisualTransformation(),
            modifier = Modifier.fillMaxWidth(),
        )
        if (token.trim() != s.githubToken) {
            TextButton(onClick = {
                store.updateSettings { it.copy(githubToken = token.trim()) }
                scope.launch { snackbar.showSnackbar("Token saved") }
            }) { Text("Save token") }
        }
        Spacer(Modifier.height(32.dp))
    }

    if (pickTime) {
        TimePickerDialog(s.defaultWatchHour, s.defaultWatchMinute, onDismiss = { pickTime = false }) { h, m ->
            store.updateSettings { it.copy(defaultWatchHour = h, defaultWatchMinute = m) }
            pickTime = false
            if (store.current.settings.calendarSync) syncCalendarNow()
        }
    }

    calendars?.let { list ->
        AlertDialog(
            onDismissRequest = { calendars = null },
            title = { Text("Choose a calendar") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    list.forEach { cal ->
                        Row(
                            Modifier.fillMaxWidth().clickable {
                                store.updateSettings {
                                    it.copy(calendarSync = true, calendarId = cal.id, calendarName = "${cal.name} (${cal.account})")
                                }
                                calendars = null
                                syncCalendarNow()
                            },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = cal.id == s.calendarId, onClick = null)
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(cal.name)
                                Text(
                                    cal.account + if (cal.isGoogle) " · Google" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { calendars = null }) { Text("Cancel") } },
        )
    }

    if (addService) AddServiceDialog(onDismiss = { addService = false }) { name, url ->
        store.addCustomService(name, url)
        addService = false
    }
}

@Composable
private fun Divider() {
    HorizontalDivider(Modifier.padding(vertical = 16.dp))
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun AddServiceDialog(onDismiss: () -> Unit, onAdd: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add a streaming site") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text("Name (e.g. Shudder)") }, singleLine = true)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(url, { url = it }, label = { Text("Website") }, singleLine = true)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Tip: use {q} where the show title should go, e.g. https://www.shudder.com/search?q={q}",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onAdd(name.trim(), url.trim()) }, enabled = name.isNotBlank() && url.isNotBlank()) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TimePickerDialog(hour: Int, minute: Int, onDismiss: () -> Unit, onPick: (Int, Int) -> Unit) {
    val st = rememberTimePickerState(initialHour = hour, initialMinute = minute, is24Hour = false)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Watch time") },
        text = { TimePicker(state = st) },
        confirmButton = { TextButton(onClick = { onPick(st.hour, st.minute) }) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
