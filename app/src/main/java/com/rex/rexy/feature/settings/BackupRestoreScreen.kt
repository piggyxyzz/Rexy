package com.rex.rexy.feature.settings

import android.content.Context
import android.text.format.Formatter
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rex.rexy.R
import com.rex.rexy.data.backup.RexyBackupExporter
import com.rex.rexy.data.backup.RexyBackupRestorer
import com.rex.rexy.data.backup.RexyOpenExporter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private data class BackupNotice(
    val title: String,
    val detail: String,
    val warnings: List<String> = emptyList(),
    val failed: Boolean = false
)

@Composable
fun BackupRestoreScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    val prefs = remember(app) {
        app.getSharedPreferences("rexy_backup_ui", Context.MODE_PRIVATE)
    }
    var lastBackup by remember { mutableLongStateOf(prefs.getLong("last_verified_at", 0L)) }
    var lastBytes by remember { mutableLongStateOf(prefs.getLong("last_verified_bytes", 0L)) }
    var operation by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<RexyBackupRestorer.Preview?>(null) }
    var notice by remember { mutableStateOf<BackupNotice?>(null) }
    var playlistChoices by remember { mutableStateOf<List<RexyOpenExporter.PlaylistChoice>?>(null) }
    var pendingPlaylist by rememberSaveable { mutableStateOf<String?>(null) }
    val busy = operation != null

    fun goBack() {
        if (busy) return
        if (preview != null) preview = null else onBack()
    }

    // The parent owns navigation; intercept back only when working or previewing.
    BackHandler(enabled = busy || preview != null) { goBack() }

    val createDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null && operation == null && preview == null) {
            operation = "Creating backup…"
            notice = null
            scope.launch {
                var written = false
                try {
                    val result = RexyBackupExporter.export(app, uri)
                    written = true
                    operation = "Checking restore compatibility…"
                    // Read-back hashing in the exporter verifies the bytes. The
                    // importer also checks schema, limits, and actual payloads.
                    RexyBackupRestorer.inspect(app, uri)
                    val now = System.currentTimeMillis()
                    prefs.edit().putLong("last_verified_at", now)
                        .putLong("last_verified_bytes", result.bytes).apply()
                    lastBackup = now
                    lastBytes = result.bytes
                    notice = BackupNotice(
                        "Backup saved",
                        "${Formatter.formatShortFileSize(app, result.bytes)} · verified and readable by this build.",
                        result.warnings
                    )
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e("RexyBackup", "Backup export or compatibility check failed", e)
                    notice = BackupNotice(
                        if (written) "Backup is not restore-ready" else "Backup not verified",
                        (if (written) "The file was saved, but this build could not validate it for restoration. "
                         else "Do not rely on the selected file. ") + (e.message ?: "Try again."),
                        failed = true
                    )
                } finally {
                    operation = null
                }
            }
        }
    }

    val openDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null && operation == null && preview == null) {
            operation = "Checking backup…"
            notice = null
            scope.launch {
                try {
                    preview = RexyBackupRestorer.inspect(app, uri)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w("RexyBackup", "Backup rejected", e)
                    notice = BackupNotice("Backup rejected",
                        "No data restored. " + (e.message ?: "Invalid file."), failed = true)
                } finally {
                    operation = null
                }
            }
        }
    }

    val playlistDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val token = pendingPlaylist
        pendingPlaylist = null
        if (uri != null && token != null && !busy && preview == null) {
            operation = "Exporting playlist…"
            notice = null
            scope.launch {
                try {
                    val result = RexyOpenExporter.exportPlaylist(app, token, uri)
                    notice = BackupNotice(
                        "Playlist exported",
                        "${result.records} tracks · ${Formatter.formatShortFileSize(app, result.bytes)} · M3U8",
                        if (result.skipped > 0) listOf("${result.skipped} tracks were unavailable or had no exportable path. They remain in Rexy.") else emptyList()
                    )
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    Log.w("RexyExport", "Playlist export failed", e)
                    notice = BackupNotice("Export not verified", e.message ?: "Try again.", failed = true)
                } finally { operation = null }
            }
        }
    }

    val historyDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null && !busy && preview == null) {
            operation = "Exporting listening history…"
            notice = null
            scope.launch {
                try {
                    val result = RexyOpenExporter.exportHistory(app, uri)
                    notice = BackupNotice("Listening history exported",
                        "${result.records} listening events · ${Formatter.formatShortFileSize(app, result.bytes)} · JSON")
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    Log.w("RexyExport", "History export failed", e)
                    notice = BackupNotice("Export not verified", e.message ?: "Try again.", failed = true)
                } finally { operation = null }
            }
        }
    }

    playlistChoices?.let { choices ->
        AlertDialog(
            onDismissRequest = { playlistChoices = null },
            title = { Text("Export playlist") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Choose a playlist or your favorites.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
                        choices.forEach { choice ->
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable {
                                playlistChoices = null
                                pendingPlaylist = choice.token
                                try { playlistDocument.launch(RexyOpenExporter.playlistName(choice)) }
                                catch (_: Exception) {
                                    pendingPlaylist = null
                                    notice = BackupNotice("File picker unavailable", "Try again.", failed = true)
                                }
                            }.padding(vertical = 14.dp, horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(choice.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                Text("${choice.count}", style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { playlistChoices = null }) { Text("Cancel") } }
        )
    }

    val pending = preview
    val scroll = rememberScrollState()
    LaunchedEffect(pending != null) { scroll.scrollTo(0) }
    LaunchedEffect(notice, operation) {
        if (pending == null && (notice != null || operation != null)) scroll.scrollTo(0)
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(scroll)
            .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        TextButton(onClick = { goBack() }, enabled = !busy) {
            Text(if (pending != null) "← Backup & Restore" else "← Settings")
        }

        if (pending == null) {
            Text("Backup & Restore", style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold)

            if (busy) operation?.let { BackupProgress(it) }
            notice?.let { BackupFeedback(it) }

            BackupPanel {
                Column(
                    Modifier.fillMaxWidth().padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        Modifier.size(48.dp)
                            .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.07f),
                                RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(painterResource(R.drawable.rexy_backup_archive), null,
                            modifier = Modifier.size(26.dp))
                    }
                    Text("Your music. Your memories.",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold)
                    Text("Take your personal Rexy data with you, wherever you go.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    BackupDivider()
                    Text("Last verified backup",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        if (lastBackup == 0L) "No backup recorded yet"
                        else DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                            .format(Date(lastBackup)),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium
                    )
                    if (lastBackup > 0L) {
                        Text(Formatter.formatShortFileSize(app, lastBytes),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            BackupPanel {
                Column {
                    BackupAction(
                        icon = R.drawable.rexy_backup_export,
                        title = "Create backup",
                        subtitle = "Save a portable copy of your personal data.",
                        enabled = !busy
                    ) {
                        try { createDocument.launch(RexyBackupExporter.suggestedName()) }
                        catch (_: Exception) {
                            notice = BackupNotice("File picker unavailable", "Try again.", failed = true)
                        }
                    }
                    Box(Modifier.padding(horizontal = 16.dp)) { BackupDivider() }
                    BackupAction(
                        icon = R.drawable.rexy_backup_import,
                        title = "Restore backup",
                        subtitle = "Preview and merge a previous backup.",
                        enabled = !busy
                    ) {
                        try { openDocument.launch(arrayOf("*/*")) }
                        catch (_: Exception) {
                            notice = BackupNotice("File picker unavailable", "Try again.", failed = true)
                        }
                    }
                }
            }
            Text("Export your data", style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold)
            BackupPanel {
                Column {
                    BackupAction(R.drawable.rexy_library_playlist, "Export playlist", "M3U8 · Playlists and favorites", !busy) {
                        operation = "Loading playlists…"
                        notice = null
                        scope.launch {
                            try { playlistChoices = RexyOpenExporter.playlists(app) }
                            catch (e: CancellationException) { throw e }
                            catch (e: Exception) {
                                notice = BackupNotice("Could not load playlists", e.message ?: "Try again.", failed = true)
                            } finally { operation = null }
                        }
                    }
                    Box(Modifier.padding(horizontal = 16.dp)) { BackupDivider() }
                    BackupAction(R.drawable.rexy_backup_export, "Export listening history", "JSON · All recorded listening events", !busy) {
                        try { historyDocument.launch("Rexy-listening-history-${System.currentTimeMillis()}.json") }
                        catch (_: Exception) {
                            notice = BackupNotice("File picker unavailable", "Try again.", failed = true)
                        }
                    }
                }
            }
            Text("These files are for other tools, not Rexy restoration. Playlists contain local file paths; music must be available separately.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text("What's included in a backup", style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold)
            Text(
                "Favorites, playlists, saved lyrics, timing adjustments, listening history and supported preferences.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "Music files are not included. Keep a separate copy of your audio library. Backups are not encrypted; store them somewhere private.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Text("Review backup", style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold)
            Text("Check what will be merged before continuing.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            BackupPanel {
                Column(Modifier.fillMaxWidth().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Library match", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        MatchCount("Matched", pending.matchedSongs, Modifier.weight(1f))
                        MatchCount("Unavailable / unresolved", pending.missingSongs, Modifier.weight(1f))
                    }
                    Text("Unavailable tracks can be matched later if their music files are added.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            BackupPanel {
                Column(Modifier.fillMaxWidth().padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Backup contents", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold)
                    pending.counts.entries.forEachIndexed { index, entry ->
                        if (index != 0) BackupDivider()
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(entry.key, Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium)
                            Spacer(Modifier.width(12.dp))
                            Text(entry.value.toString(), style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
            if (pending.warnings.isNotEmpty()) {
                BackupFeedback(BackupNotice("Backup notes",
                    "Some records may need additional matching.", pending.warnings))
            }
            Text("Existing records and explicitly chosen preferences take priority. Rexy creates a private safety copy before merging. No audio files are changed.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (busy) operation?.let { BackupProgress(it) }
            Button(
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shape = RoundedCornerShape(18.dp),
                enabled = !busy,
                onClick = {
                    operation = "Merging personal data…"
                    notice = null
                    scope.launch {
                        try {
                            val result = RexyBackupRestorer.restore(app, pending)
                            preview = null
                            notice = BackupNotice("Restore complete",
                                "${result.added} new records · ${result.existing} already present or kept unchanged.",
                                result.warnings)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Log.e("RexyBackup", "Restore failed", e)
                            preview = null
                            notice = BackupNotice("Restore did not finish",
                                e.message ?: "Try again.", failed = true)
                        } finally {
                            operation = null
                        }
                    }
                }
            ) {
                Text(if (busy) "Restoring…" else "Merge & restore")
            }
            OutlinedButton(
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                enabled = !busy,
                onClick = { preview = null }
            ) { Text("Cancel") }
        }
    }
}

@Composable
private fun BackupPanel(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        shadowElevation = 0.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)),
        content = content
    )
}

@Composable
private fun BackupDivider() {
    Box(Modifier.fillMaxWidth().height(1.dp)
        .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)))
}

@Composable
private fun BackupAction(icon: Int, title: String, subtitle: String, enabled: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Box(
            Modifier.size(44.dp)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.06f), RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(painterResource(icon), null, modifier = Modifier.size(23.dp),
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.38f))
            Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(painterResource(R.drawable.rexy_library_chevron), null, Modifier.size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun MatchCount(label: String, count: Int, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(count.toString(), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun BackupProgress(label: String) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        Text(label, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun BackupFeedback(notice: BackupNotice) {
    BackupPanel {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(notice.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                color = if (notice.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
            Text(notice.detail, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            notice.warnings.forEach { warning ->
                Text(warning, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
