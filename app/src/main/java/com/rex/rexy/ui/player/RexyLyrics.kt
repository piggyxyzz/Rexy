package com.rex.rexy.ui.player

import com.rex.rexy.ui.theme.isLight
import com.rex.rexy.ui.theme.rexyEditorColors
import com.rex.rexy.R
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.rex.rexy.data.lyrics.LyricsSyncDraft
import com.rex.rexy.data.local.stableKey
import com.rex.rexy.data.lyrics.IMPORTED_LYRIC_SOURCE
import com.rex.rexy.data.lyrics.EDITED_LYRIC_SOURCE
import com.rex.rexy.data.lyrics.MAX_LYRICS_PAYLOAD_CHARS
import androidx.compose.runtime.saveable.rememberSaveable
import com.rex.rexy.data.lyrics.LyricsFileExporter
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Icon
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.lyrics.LyricLine
import com.rex.rexy.data.lyrics.LyricsFailure
import com.rex.rexy.data.lyrics.observeLyricsConnectivity
import com.rex.rexy.data.lyrics.LyricsRepository
import com.rex.rexy.data.lyrics.LyricsResult
import com.rex.rexy.data.lyrics.LyricsTimingStore
import com.rex.rexy.data.lyrics.LyricsCalibration
import com.rex.rexy.data.lyrics.timedLines
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.withContext
import com.rex.rexy.ui.theme.RexyFontFamily
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.DisposableEffect
import com.rex.rexy.data.settings.RexySettings
import com.rex.rexy.feature.library.PlaylistConfirmSheet

@Composable
internal fun RexyLyrics(
    song: LocalSong,
    panelTint: State<Color>,
    playbackPosition: State<Long>,
    isOpen: Boolean,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    isPlaying: Boolean,
    onTogglePlayback: () -> Unit,
    readPosition: () -> Long?,
    onSaveMoment: (MomentSelection) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val view = LocalView.current

    val keepScreenAwake = remember(context) {
        RexySettings.keepLyricsScreenAwake(context)
    }

    if (keepScreenAwake) {
        DisposableEffect(view) {
            val previousKeepScreenOn = view.keepScreenOn

            view.keepScreenOn = true

            onDispose {
                view.keepScreenOn = previousKeepScreenOn
            }
        }
    }

    val timingKey = "${song.uri}:${song.stableKey}"
    val timingScope = rememberCoroutineScope()
    var savedOffsetMs by remember(timingKey) { mutableIntStateOf(0) }
    var calibration by remember(timingKey) { mutableStateOf<LyricsCalibration?>(null) }
    var timingReady by remember(timingKey) { mutableStateOf(false) }
    var timingSaving by remember(timingKey) { mutableStateOf(false) }

    LaunchedEffect(timingKey) {
        try {
            val timing = LyricsTimingStore.load(context.applicationContext, song)
            savedOffsetMs = timing?.offsetMs?.coerceIn(-5000, 5000) ?: 0
            calibration = timing?.calibration
            timingReady = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("RexyLyricsTiming", "Could not load timing", e)
            Toast.makeText(context, "Couldn't load saved timing.", Toast.LENGTH_SHORT).show()
        }
    }

    var draftOffsetMs by remember(timingKey) {
        mutableStateOf<Int?>(null)
    }

    val effectiveOffsetMs =
        draftOffsetMs ?: savedOffsetMs

    var retry by remember(timingKey, durationMs) {
        mutableIntStateOf(0)
    }

    var result by remember(timingKey) {
        mutableStateOf<LyricsResult>(LyricsResult.Loading)
    }

    var isRefreshing by remember(timingKey, durationMs) {
        mutableStateOf(false)
    }

    var manualRequest by remember(timingKey, durationMs) { mutableStateOf(false) }
    var lastFailure by remember(timingKey, durationMs) { mutableStateOf<LyricsFailure?>(null) }
    var retriedAfterReconnect by remember(song.uri) { mutableStateOf(false) }

    var importing by remember(timingKey) { mutableStateOf(false) }
    var lyricsRevision by remember(timingKey) { mutableIntStateOf(0) }
    var pendingImportKey by rememberSaveable { mutableStateOf<String?>(null) }
    val latestTimingKey by rememberUpdatedState(timingKey)
    var sourceChoices by remember(timingKey, isOpen) { mutableStateOf<Map<String, LyricsResult>?>(null) }
    var pastedLyrics by remember(timingKey, isOpen) { mutableStateOf<String?>(null) }
    var pasteError by remember(timingKey, isOpen) { mutableStateOf<String?>(null) }

    fun importLyrics(
        target: String,
        read: suspend () -> LyricsResult,
        onImported: () -> Unit = {},
        onFailure: (Exception) -> Unit = {
            Toast.makeText(context, it.message ?: "Couldn’t import lyrics.", Toast.LENGTH_LONG).show()
        }
    ) {
        if (importing || target != timingKey) return
        importing = true
        timingScope.launch {
            try {
                val imported = read()
                if (latestTimingKey == target) {
                    lyricsRevision++
                    result = imported
                    lastFailure = null
                    onImported()
                    Toast.makeText(context, "Lyrics imported", Toast.LENGTH_SHORT).show()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (latestTimingKey == target) onFailure(e)
            } finally {
                importing = false
            }
        }
    }

    val importPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = pendingImportKey
        pendingImportKey = null
        if (uri != null && target != null && target == timingKey) {
            importLyrics(target, read = { LyricsRepository.importFile(context.applicationContext, song, uri) })
        }
    }

    fun chooseLyricsFile() {
        if (pendingImportKey != null || importing) return
        pendingImportKey = timingKey
        try {
            importPicker.launch(arrayOf("*/*"))
        } catch (_: Exception) {
            pendingImportKey = null
            Toast.makeText(context, "Couldn’t open the file picker.", Toast.LENGTH_SHORT).show()
        }
    }

    fun openPasteLyrics() {
        // Only read the clipboard in response to the explicit Paste lyrics action.
        val text = runCatching {
            val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip
            if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text?.toString() else null
        }.getOrNull().orEmpty()
        pasteError = if (text.length > MAX_LYRICS_PAYLOAD_CHARS) "Clipboard text is too large." else null
        pastedLyrics = text.takeIf { it.length <= MAX_LYRICS_PAYLOAD_CHARS }.orEmpty()
    }

    fun requestRefresh(manual: Boolean) {
        if (isRefreshing || importing || durationMs <= 0L) return
        isRefreshing = true
        lastFailure = null
        manualRequest = manual
        retry++
    }

    LaunchedEffect(timingKey, durationMs, isOpen, lastFailure) {
        val canRetryOnReconnect = when (lastFailure) {
            LyricsFailure.Offline, LyricsFailure.Timeout, LyricsFailure.ServiceUnavailable -> true
            else -> false
        }
        if (!isOpen || retriedAfterReconnect || !canRetryOnReconnect ||
            !RexySettings.autoFetchLyrics(context)) return@LaunchedEffect

        var wasOffline = lastFailure == LyricsFailure.Offline
        context.applicationContext.observeLyricsConnectivity().firstOrNull { connected ->
            if (!connected) wasOffline = true
            connected && wasOffline
        } ?: return@LaunchedEffect
        if (!isRefreshing && RexySettings.autoFetchLyrics(context)) {
            retriedAfterReconnect = true
            requestRefresh(manual = false)
        }
    }

    var editorDraft by remember(timingKey) { mutableStateOf<LyricsSyncDraft?>(null) }
    var editorBusy by remember(timingKey) { mutableStateOf(false) }
    var textEditorSource by remember(timingKey) { mutableStateOf<LyricsResult?>(null) }
    var textEditorError by remember(timingKey) { mutableStateOf<String?>(null) }
    var hasSyncDraft by remember(timingKey) { mutableStateOf(false) }
    var confirmDiscardDraft by remember(timingKey) { mutableStateOf(false) }
    var discardDraftError by remember(timingKey) { mutableStateOf<String?>(null) }
    LaunchedEffect(timingKey) {
        try { hasSyncDraft = LyricsRepository.readSyncDraft(context.applicationContext, song) != null }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* Opening the editor will report invalid drafts. */ }
    }
    var exportBusy by remember { mutableStateOf(false) }
    var exportDocument by remember { mutableStateOf<LyricsFileExporter.Document?>(null) }
    val exportPicker = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val document = exportDocument
        exportDocument = null
        if (uri == null || document == null) { exportBusy = false }
        else timingScope.launch {
            try {
                LyricsFileExporter.write(context.applicationContext, uri, document)
                Toast.makeText(context, "Lyrics exported", Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { Toast.makeText(context, e.message ?: "Couldn't export lyrics.", Toast.LENGTH_LONG).show() }
            finally { exportBusy = false }
        }
    }

    LaunchedEffect(timingKey, durationMs, retry) {
        if (durationMs <= 0L) {
            return@LaunchedEffect
        }
        if (retry > 0 && !manualRequest && !isOpen) {
            isRefreshing = false
            return@LaunchedEffect
        }

        val loadLyricsRevision = lyricsRevision
        val hasExistingLyrics =
            result is LyricsResult.Synced ||
                    result is LyricsResult.Plain

        isRefreshing = true

        val updatedLyrics = try {
            LyricsRepository.load(
                context.applicationContext,
                song,
                durationMs,
                forceRefresh = retry > 0,
                allowNetwork = RexySettings.autoFetchLyrics(context) || manualRequest
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("RexyLyrics", "Could not load saved lyrics: ${e.javaClass.simpleName}")
            LyricsResult.Unavailable(LyricsFailure.LoadFailed)
        }
        if (importing || loadLyricsRevision != lyricsRevision) {
            isRefreshing = false
            return@LaunchedEffect
        }
        lastFailure = (updatedLyrics as? LyricsResult.Unavailable)?.reason

        if (
            updatedLyrics is LyricsResult.Unavailable &&
            hasExistingLyrics
        ) {
            Toast.makeText(
                context,
                "Couldn't refresh. Keeping saved lyrics.",
                Toast.LENGTH_SHORT
            ).show()
        } else {
            result = updatedLyrics

            if (
                retry > 0 &&
                (updatedLyrics is LyricsResult.Synced ||
                        updatedLyrics is LyricsResult.Plain)
            ) {
                Toast.makeText(
                    context,
                    if (hasExistingLyrics) {
                        "Lyrics refreshed"
                    } else {
                        "Lyrics downloaded"
                    },
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        isRefreshing = false
    }

    val source = result as? LyricsResult.Synced
    val timedResult = remember(result, calibration, effectiveOffsetMs, durationMs) {
        if (source == null) result else source.copy(
            lines = source.timedLines(calibration, effectiveOffsetMs, durationMs)
        )
    }
    var calibrating by remember(timingKey, source) { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current
    val shareText = remember(result) {
        when (val lyrics = result) {
            is LyricsResult.Synced -> lyrics.lines.map { it.text }
            is LyricsResult.Plain -> lyrics.text.lines()
            else -> emptyList()
        }
    }
    val vocalIndices = remember(shareText) { shareText.indices.filter { shareText[it].isNotBlank() } }
    val canShareLyrics = result.fromLocalFile && vocalIndices.isNotEmpty() && !editorBusy && !importing
    var selection by remember(timingKey, result, isOpen) { mutableStateOf<IntRange?>(null) }
    var customizationOpen by remember(timingKey, result, isOpen) { mutableStateOf(false) }

    fun startSharing(index: Int?) {
        if (!isOpen || !canShareLyrics) return
        val start = index?.takeIf { it in vocalIndices.indices } ?: 0
        selection = start..start
    }

    fun selectLine(index: Int) {
        val current = selection ?: return
        val next = adjustLyricShareSelection(current, index)
        if (next != current) {
            selection = next
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    BackHandler(enabled = isOpen && selection != null && !customizationOpen) {
        selection = null
    }


    Box(modifier = modifier) {

        Column(Modifier.fillMaxSize().padding(top = 76.dp)) {
            selection?.let { selected ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp).semantics {
                        stateDescription = "${selected.last - selected.first + 1} of $MAX_SHARED_LYRIC_LINES lines selected"
                        liveRegion = LiveRegionMode.Polite
                    },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    LyricsTimingAction("Cancel", onClick = { selection = null })
                    LyricsTimingAction("Continue", onClick = { customizationOpen = true }, prominent = true)
                }
            }

            AnimatedContent(
                targetState = timedResult,
                contentKey = { it::class },
                transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(150)) },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentAlignment = Alignment.Center,
                label = "Lyrics content"
            ) { lyrics ->
                when (lyrics) {

                    LyricsResult.ManualFetchRequired -> {
                        Column(
                            horizontalAlignment =
                                Alignment.CenterHorizontally,
                            verticalArrangement =
                                Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(24.dp)
                        ) {
                            Text(
                                text = "No saved lyrics",
                                color = colors.onSurface.copy(alpha = 0.9f),
                                fontSize = 20.sp,
                                fontWeight = FontWeight.SemiBold
                            )

                            Text(
                                text = "Fetch lyrics for this song.",
                                color = colors.onSurface.copy(alpha = 0.55f),
                                fontSize = 14.sp,
                                textAlign = TextAlign.Center
                            )

                            Spacer(Modifier.height(6.dp))

                            Surface(
                                onClick = { requestRefresh(manual = true) },
                                enabled = !isRefreshing,
                                shape = RoundedCornerShape(50),
                                color = colors.onSurface.copy(alpha = 0.12f),
                                border = androidx.compose.foundation.BorderStroke(
                                    1.dp,
                                    colors.onSurface.copy(alpha = 0.08f)
                                )
                            ) {
                                Text(
                                    text = "Fetch lyrics",
                                    modifier = Modifier.padding(
                                        horizontal = 24.dp,
                                        vertical = 12.dp
                                    ),
                                    color = colors.onSurface,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    LyricsResult.Loading -> {
                        Column(
                            horizontalAlignment =
                                Alignment.CenterHorizontally,
                            verticalArrangement =
                                Arrangement.spacedBy(14.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                color = colors.onSurface,
                                strokeWidth = 2.dp
                            )

                            Text(
                                text = "Finding lyrics…",
                                color = colors.onSurface.copy(alpha = 0.65f),
                                fontSize = 13.sp
                            )
                        }
                    }

                    is LyricsResult.Synced -> {
                        key(song.uri) {
                            SyncedLyrics(
                                lines = lyrics.lines,
                                positionMs = if (selection == null) playbackPosition.value else 0L,
                                onSeek = { timestamp ->
                                    onSeek(lyricPlaybackPosition(timestamp, 0, durationMs))
                                },
                                panelTint = panelTint,
                                captureMoment = { line ->
                                    MomentSelection(
                                        lyricPlaybackPosition(line.timeMs, 0, durationMs),
                                        line.text
                                    )
                                },
                                onSaveMoment = onSaveMoment,
                                shareSelection = selection,
                                onShare = ::startSharing,
                                shareEnabled = canShareLyrics && lyrics.fromLocalFile,
                                onSelectLine = ::selectLine,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    is LyricsResult.Plain -> PlainLyrics(
                        text = lyrics.text,
                        panelTint = panelTint,
                        shareSelection = selection,
                        onShare = ::startSharing,
                        shareEnabled = canShareLyrics && lyrics.fromLocalFile,
                        onSelectLine = ::selectLine
                    )

                    is LyricsResult.Unavailable -> LyricsUnavailableState(
                        failure = lyrics.reason,
                        panelTint = panelTint.value,
                        retrying = isRefreshing,
                        onRetry = { requestRefresh(manual = true) }
                    )
                }
            }
        }

        if (selection == null) RexyOverflowMenu(
            description = "Lyrics options",
            panelTint = panelTint,
            modifier = Modifier.align(Alignment.TopEnd).padding(top = 4.dp, end = 4.dp)
        ) {
            var importMenu by remember { mutableStateOf(false) }
            val canImport = !editorBusy && !importing && pendingImportKey == null
            if (importMenu) {
                RexyPopupItem("Back", divider = true, dismissOnClick = false, leadingIcon = R.drawable.rexy_back) {
                    importMenu = false
                }
                RexyPopupItem(
                    "Choose file",
                    divider = true,
                    enabled = canImport,
                    leadingIcon = R.drawable.rexy_library_folder,
                    onClick = ::chooseLyricsFile
                )
                RexyPopupItem("Paste lyrics", enabled = canImport, leadingIcon = R.drawable.rexy_clipboard, onClick = ::openPasteLyrics)
            } else {
                RexyPopupItem("Share lyrics", divider = true, enabled = canShareLyrics, leadingIcon = R.drawable.rexy_share) {
                    val index = (timedResult as? LyricsResult.Synced)?.let {
                        activeVocalIndex(lyricDisplayLines(it.lines), playbackPosition.value)
                    }
                    startSharing(index)
                }
                RexyPopupItem(
                    "Import lyrics",
                    divider = true,
                    enabled = canImport,
                    dismissOnClick = false,
                    leadingIcon = R.drawable.rexy_backup_import
                ) { importMenu = true }
                if (vocalIndices.isNotEmpty()) {
                    RexyPopupItem(
                        "Edit lyrics",
                        divider = true,
                        leadingIcon = R.drawable.rexy_edit,
                        enabled = !editorBusy && !isRefreshing && !importing && pendingImportKey == null &&
                            (result !is LyricsResult.Synced || (timingReady && !timingSaving))
                    ) {
                        textEditorError = null
                        textEditorSource = result
                    }
                    RexyPopupItem(
                        "Choose lyrics source",
                        divider = true,
                        leadingIcon = R.drawable.rexy_library_playlist,
                        enabled = !editorBusy && !isRefreshing && !importing
                    ) {
                        if (!editorBusy) {
                            editorBusy = true
                            timingScope.launch {
                                try {
                                    val choices = LyricsRepository.availableSources(context.applicationContext, song)
                                    if (latestTimingKey == timingKey && choices.isNotEmpty()) sourceChoices = choices
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (_: Exception) {
                                    Toast.makeText(context, "Couldn’t open saved lyrics.", Toast.LENGTH_SHORT).show()
                                } finally {
                                    editorBusy = false
                                }
                            }
                        }
                    }
                }
                val canAdjust = result is LyricsResult.Synced && timingReady && !timingSaving
                RexyPopupItem(
                    divider = true,
                    leadingIcon = R.drawable.rexy_sliders,
                    modifier = Modifier.widthIn(min = 264.dp),
                    text = {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "Adjust synchronization",
                                fontFamily = RexyFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp
                            )

                            Text(
                                text = formatLyricsOffset(savedOffsetMs),
                                fontFamily = RexyFontFamily,
                                fontSize = 12.sp,
                                color = if (canAdjust) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    LocalContentColor.current
                                }
                            )
                        }
                    },
                    enabled = canAdjust,
                    onClick = {
                        draftOffsetMs = savedOffsetMs
                    }
                )

                if (result is LyricsResult.Plain || result is LyricsResult.Synced || hasSyncDraft) {
                    RexyPopupItem(
                        divider = true,
                        leadingIcon = R.drawable.rexy_library_history,
                        text = { Text(if (hasSyncDraft) "Resume synchronization" else if (result is LyricsResult.Plain) "Tap to synchronize" else "Edit synchronization", fontFamily = RexyFontFamily) },
                        enabled = !editorBusy && !isRefreshing && timingReady && !timingSaving && durationMs > 0L,
                        onClick = {
                            val current = timedResult
                            editorBusy = true
                            timingScope.launch {
                                try {
                                    val saved = LyricsRepository.readSyncDraft(context.applicationContext, song)
                                    if (latestTimingKey == timingKey) {
                                        hasSyncDraft = saved != null
                                        editorDraft = saved ?: LyricsSyncDraft.from(current)
                                    }
                                } catch (e: CancellationException) { throw e }
                                catch (e: Exception) { Toast.makeText(context, e.message ?: "Couldn't open synchronization editor.", Toast.LENGTH_LONG).show() }
                                finally { editorBusy = false }
                            }
                        }
                    )
                }
                if (hasSyncDraft) {
                    RexyPopupItem(
                        "Discard draft",
                        divider = true,
                        leadingIcon = R.drawable.rexy_trash,
                        enabled = !editorBusy && !importing && pendingImportKey == null,
                        onClick = {
                            discardDraftError = null
                            confirmDiscardDraft = true
                        }
                    )
                }
                if (result is LyricsResult.Synced) {
                    RexyPopupItem(
                        divider = true,
                        leadingIcon = R.drawable.rexy_backup_export,
                        text = { Text("Export LRC", fontFamily = RexyFontFamily) },
                        enabled = !exportBusy && !editorBusy && timingReady && !timingSaving && !isRefreshing,
                        onClick = {
                            val current = timedResult as? LyricsResult.Synced ?: return@RexyPopupItem
                            exportBusy = true
                            timingScope.launch {
                                try {
                                    val document = LyricsFileExporter.prepare(context.applicationContext, song, current.lines)
                                    exportDocument = document
                                    exportPicker.launch(document.name)
                                } catch (e: CancellationException) { throw e }
                                catch (e: Exception) {
                                    exportDocument = null
                                    exportBusy = false
                                    Toast.makeText(context, e.message ?: "Couldn't export lyrics.", Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    )
                }

                val fetchRequired = result is LyricsResult.ManualFetchRequired
                RexyPopupItem(
                    if (fetchRequired) "Fetch lyrics" else "Refresh lyrics",
                    leadingIcon = if (fetchRequired) R.drawable.rexy_cloud_download else R.drawable.rexy_refresh,
                    enabled = !isRefreshing && !importing &&
                            result !is LyricsResult.Loading,
                    onClick = { requestRefresh(manual = true) }
                )
            }
        }
    }

    pastedLyrics?.let { text ->
        RexyPlayerSheet(
            title = "Paste lyrics",
            panelTint = panelTint,
            onDismiss = { pastedLyrics = null; pasteError = null },
            dismissEnabled = !importing,
            actions = { close ->
                TextButton(onClick = close, enabled = !importing) { Text("Cancel") }
                LyricsTimingAction(
                    text = "Import",
                    enabled = !importing && text.isNotBlank(),
                    prominent = true,
                    onClick = {
                        pasteError = null
                        importLyrics(
                            timingKey,
                            read = { LyricsRepository.importText(context.applicationContext, song, text) },
                            onImported = close,
                            onFailure = { pasteError = it.message ?: "Couldn’t import lyrics." }
                        )
                    }
                )
            }
        ) { _ ->
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    colors = rexyEditorColors(),
                    value = text,
                    onValueChange = { input ->
                        if (input.length <= MAX_LYRICS_PAYLOAD_CHARS) {
                            pastedLyrics = input
                            pasteError = null
                        } else {
                            pasteError = "Lyrics are too large to import."
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !importing,
                    label = { Text("Lyrics") },
                    shape = RoundedCornerShape(16.dp),
                    minLines = 3,
                    maxLines = 8
                )
                Text(
                    "LRC timestamps are detected automatically.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                pasteError?.let { Text(it, color = colors.error, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }

    textEditorSource?.let { base ->
        LyricsTextEditor(
            base = base,
            panelTint = panelTint,
            saving = editorBusy,
            error = textEditorError,
            onDismiss = { textEditorSource = null; textEditorError = null },
            onSave = { edited, close ->
                if (!editorBusy) {
                    editorBusy = true
                    textEditorError = null
                    timingScope.launch {
                        try {
                            val saved = withContext(NonCancellable) {
                                LyricsRepository.saveEditedLyrics(
                                    context.applicationContext, song, base, edited, calibration
                                )
                            }
                            if (latestTimingKey == timingKey) {
                                lyricsRevision++
                                result = saved
                                lastFailure = null
                                close()
                                Toast.makeText(context, "Lyrics saved", Toast.LENGTH_SHORT).show()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            if (latestTimingKey == timingKey) {
                                textEditorError = e.message ?: "Couldn’t save lyrics."
                            }
                        } finally {
                            editorBusy = false
                        }
                    }
                }
            }
        )
    }

    sourceChoices?.let { choices ->
        RexyPlayerSheet(
            title = "Lyrics source",
            panelTint = panelTint,
            onDismiss = { sourceChoices = null }
        ) { close ->
            choices.forEach { (sourceKey, lyrics) ->
                TextButton(
                    onClick = chooseSource@{
                        if (editorBusy || importing) return@chooseSource
                        editorBusy = true
                        timingScope.launch(start = CoroutineStart.UNDISPATCHED) {
                            try {
                                withContext(NonCancellable) {
                                    LyricsRepository.selectSource(context.applicationContext, song, sourceKey)
                                }
                                ensureActive()
                                if (latestTimingKey == timingKey) {
                                    lyricsRevision++
                                    result = lyrics
                                    lastFailure = null
                                    close()
                                }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                Toast.makeText(context, "Couldn’t save lyrics source.", Toast.LENGTH_SHORT).show()
                            } finally {
                                editorBusy = false
                            }
                        }
                    },
                    enabled = !editorBusy && !importing,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(when (sourceKey) {
                        "user" -> "My synchronization"
                        EDITED_LYRIC_SOURCE -> "Edited lyrics"
                        IMPORTED_LYRIC_SOURCE -> "Imported lyrics"
                        "embedded" -> "Embedded in audio"
                        else -> "Downloaded"
                    })
                }
            }
        }
    }

    val shareSelection = selection
    if (isOpen && customizationOpen && shareSelection != null && result.fromLocalFile) {
        val excerpt = remember(shareSelection, shareText) {
            shareSelection.joinToString("\n") { shareText[vocalIndices[it]] }
        }
        LyricShareSheet(
            song = song,
            excerpt = excerpt,
            panelTint = panelTint,
            onDismiss = { customizationOpen = false }
        )
    }

    if (confirmDiscardDraft) {
        key(timingKey) {
            PlaylistConfirmSheet(
                title = "Discard synchronization draft?",
                message = "Your saved draft progress will be deleted. Existing lyrics and timing will stay unchanged.",
                action = "Discard draft",
                busy = editorBusy,
                error = discardDraftError,
                panelTint = panelTint,
                onDismiss = {
                    confirmDiscardDraft = false
                    discardDraftError = null
                }
            ) { close ->
                if (!editorBusy) {
                    editorBusy = true
                    discardDraftError = null
                    timingScope.launch {
                        try {
                            withContext(NonCancellable) {
                                LyricsRepository.discardSyncDraft(context.applicationContext, song)
                            }
                            if (latestTimingKey == timingKey) {
                                hasSyncDraft = false
                                close()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            if (latestTimingKey == timingKey) {
                                discardDraftError = e.message ?: "Couldn't discard draft."
                            }
                        } finally {
                            editorBusy = false
                        }
                    }
                }
            }
        }
    }

    editorDraft?.let { draft ->
        key(timingKey) {
            val canCalibrate = remember(source) {
                val first = source?.lines?.firstOrNull { it.text.isNotBlank() }
                first != null && source.lines.any { it.text.isNotBlank() && it.timeMs > first.timeMs }
            }
            LyricsSyncEditor(
                onCalibrate = if (canCalibrate) ({ calibrating = true }) else null,
                initial = draft,
                hasSavedDraft = hasSyncDraft,
                panelTint = panelTint,
                positionMs = playbackPosition.value,
                durationMs = durationMs,
                isPlaying = isPlaying,
                readPosition = readPosition,
                onTogglePlayback = onTogglePlayback,
                onSeek = onSeek,
                saving = editorBusy,
                onSave = { completed ->
                    if (!editorBusy) {
                        editorBusy = true
                        timingScope.launch {
                            try {
                                val synced = withContext(NonCancellable) {
                                    LyricsRepository.saveUserSync(context.applicationContext, song, completed)
                                }
                                calibration = null
                                savedOffsetMs = 0
                                draftOffsetMs = null
                                result = synced
                                hasSyncDraft = false
                                editorDraft = null
                                Toast.makeText(context, "Synchronized lyrics saved", Toast.LENGTH_SHORT).show()
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { Toast.makeText(context, e.message ?: "Couldn't save lyrics.", Toast.LENGTH_LONG).show() }
                            finally { editorBusy = false }
                        }
                    }
                },
                onKeep = { pending ->
                    if (!editorBusy) {
                        editorBusy = true
                        timingScope.launch {
                            try {
                                withContext(NonCancellable) { LyricsRepository.keepSyncDraft(context.applicationContext, song, pending) }
                                hasSyncDraft = true
                                editorDraft = null
                                Toast.makeText(context, "Draft saved", Toast.LENGTH_SHORT).show()
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { Toast.makeText(context, e.message ?: "Couldn't save draft.", Toast.LENGTH_LONG).show() }
                            finally { editorBusy = false }
                        }
                    }
                },
                onDismiss = { editorDraft = null }
            )
        }
    }

    if (calibrating && source != null && editorDraft != null) {
        LyricsCalibrationSheet(
            source = source,
            saved = calibration,
            offsetMs = savedOffsetMs,
            panelTint = panelTint,
            position = playbackPosition,
            durationMs = durationMs,
            readPosition = readPosition,
            isPlaying = isPlaying,
            onTogglePlayback = onTogglePlayback,
            onSeek = onSeek,
            onSave = { marks ->
                withContext(NonCancellable) {
                    LyricsTimingStore.saveCalibration(context.applicationContext, song, marks)
                    calibration = marks
                }
            },
            onDismiss = { applied ->
                calibrating = false
                if (applied) editorDraft = null
            }
        )
    }

    draftOffsetMs?.let { offset ->
        LyricsTimingDialog(
            offsetMs = offset,
            panelTint = panelTint,
            onOffsetChange = {
                draftOffsetMs = it.coerceIn(-5000, 5000)
            },
            onDismiss = {
                draftOffsetMs = null
            },
            onSave = {
                val previous = savedOffsetMs
                savedOffsetMs = offset
                draftOffsetMs = null
                timingSaving = true
                timingScope.launch {
                    try {
                        // An explicitly saved adjustment should survive closing lyrics.
                        withContext(NonCancellable) {
                            LyricsTimingStore.save(context.applicationContext, song, offset)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        savedOffsetMs = previous
                        android.util.Log.e("RexyLyricsTiming", "Could not save timing", e)
                        Toast.makeText(context, "Couldn't save timing.", Toast.LENGTH_SHORT).show()
                    } finally {
                        timingSaving = false
                    }
                }
            }
        )
    }
}


@Composable
internal fun LyricsUnavailableState(
    failure: LyricsFailure,
    panelTint: Color,
    retrying: Boolean,
    onRetry: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.widthIn(max = 320.dp).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            painter = painterResource(R.drawable.rexy_lyrics_cloud_off),
            contentDescription = null,
            tint = colors.onSurfaceVariant.copy(alpha = 0.75f),
            modifier = Modifier.size(28.dp)
        )
        Text(
            text = when (failure) {
                LyricsFailure.NoMatch -> "No matching lyrics"
                LyricsFailure.Instrumental -> "Instrumental track"
                else -> "Lyrics temporarily unavailable"
            },
            style = MaterialTheme.typography.titleMedium,
            color = colors.onSurface,
            textAlign = TextAlign.Center
        )
        Text(
            text = failure.message,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Surface(
            onClick = onRetry,
            enabled = !retrying,
            shape = CircleShape,
            color = panelTint,
            contentColor = colors.onSurface,
            border = BorderStroke(1.dp, colors.onSurface.copy(alpha = 0.12f))
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (retrying) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        color = colors.onSurfaceVariant,
                        strokeWidth = 2.dp
                    )
                }
                Text(
                    text = if (retrying) "Retrying…" else "Try again",
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

internal fun lyricPlaybackPosition(timestampMs: Long, offsetMs: Int, durationMs: Long): Long =
    (timestampMs + offsetMs).coerceIn(0L, durationMs.coerceAtLeast(0L))

private fun lyricDisplayLines(lines: List<LyricLine>): List<LyricLine> =
    buildList<LyricLine> {
        val firstVocal = lines.firstOrNull {
            it.text.isNotBlank()
        }

        // Instrumental introduction.
        if (
            firstVocal != null &&
            firstVocal.timeMs >= 4_000L
        ) {
            add(LyricLine(0L, ""))
        }

        for (line in lines) {
            val previous = lastOrNull()

            if (
                line.text.isBlank() &&
                previous?.text?.isBlank() == true
            ) {
                continue
            }

            // Estimate unmarked instrumental sections.
            if (
                line.text.isNotBlank() &&
                previous != null &&
                previous.text.isNotBlank() &&
                line.timeMs - previous.timeMs >= 12_000L
            ) {
                add(
                    LyricLine(
                        timeMs = previous.timeMs +
                                (previous.text.trim()
                                    .split(Regex("\\s+"))
                                    .size * 350L)
                                    .coerceIn(1_500L, 5_000L),
                        text = ""
                    )
                )
            }

            add(line)
        }
    }

private fun activeVocalIndex(lines: List<LyricLine>, positionMs: Long): Int? {
    val active = lines.indexOfLast { it.timeMs <= positionMs }
    if (active < 0 || lines[active].text.isBlank()) return null
    return lines.take(active).count { it.text.isNotBlank() }
}

@Composable
internal fun SyncedLyrics(
    lines: List<LyricLine>,
    positionMs: Long,
    onSeek: (Long) -> Unit,
    panelTint: State<Color> = rememberUpdatedState(MaterialTheme.colorScheme.surface),
    captureMoment: (LyricLine) -> MomentSelection,
    onSaveMoment: (MomentSelection) -> Unit,
    modifier: Modifier = Modifier,
    shareSelection: IntRange? = null,
    onShare: ((Int) -> Unit)? = null,
    onSelectLine: (Int) -> Unit = {},
    shareEnabled: Boolean = true
) {
    val colors = MaterialTheme.colorScheme
    val minimumAlpha = if (colors.background.luminance() > 0.5f) 0.54f else 0f
    val displayLines = remember(lines) { lyricDisplayLines(lines) }
    val vocalIndices = remember(displayLines) {
        var vocal = 0
        displayLines.map { if (it.text.isNotBlank()) vocal++ else -1 }
    }
    val activeIndex = displayLines.indexOfLast { it.timeMs <= positionMs }
    val selecting = shareSelection != null

    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex =
            activeIndex.coerceAtLeast(0)
    )

    var following by remember {
        mutableStateOf(true)
    }

    val dragging by listState.interactionSource
        .collectIsDraggedAsState()

    // Manual browsing pauses synchronization.
    LaunchedEffect(dragging, selecting) {
        if (dragging && !selecting) {
            following = false
        }
    }

    val initialSelection = remember(selecting) { shareSelection?.first }
    LaunchedEffect(initialSelection) {
        if (initialSelection != null) {
            following = true
            val index = vocalIndices.indexOf(initialSelection)
            if (index >= 0 && listState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
                listState.scrollToItem(index)
            }
        }
    }

    LaunchedEffect(activeIndex, following, dragging, selecting) {
        if (!selecting && following && !dragging && displayLines.isNotEmpty()) {
            listState.animateScrollToItem(
                activeIndex.coerceAtLeast(0)
            )
        }
    }

    BoxWithConstraints(modifier = modifier) {
        val viewportHeight = maxHeight

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    compositingStrategy =
                        CompositingStrategy.Offscreen
                }
                .drawWithContent {
                    drawContent()

                    // Fade the edges without covering
                    // the artwork-derived background.
                    if (!selecting) drawRect(
                        brush = Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.13f to Color.Black,
                            0.85f to Color.Black,
                            1f to Color.Transparent
                        ),
                        blendMode = BlendMode.DstIn
                    )
                },
            contentPadding = PaddingValues(
                top = if (selecting) 12.dp else viewportHeight * 0.24f,
                bottom = if (selecting) 20.dp else viewportHeight * 0.76f
            ),
            verticalArrangement =
                Arrangement.spacedBy(if (selecting) 8.dp else 26.dp)
        ) {
            itemsIndexed(
                items = displayLines,
                key = { index, _ -> index }
            ) { index, line ->

                if (selecting) {
                    if (line.text.isNotBlank()) {
                        val vocalIndex = vocalIndices[index]
                        SelectableShareLyric(
                            line = line.text,
                            selected = vocalIndex in requireNotNull(shareSelection),
                            onClick = { onSelectLine(vocalIndex) }
                        )
                    }
                    return@itemsIndexed
                }
                val active = index == activeIndex
                val distance = abs(index - activeIndex)

                val targetAlpha = when {
                    active -> 1f

                    !following -> 0.65f

                    index < activeIndex -> when (distance) {
                        1 -> 0.32f
                        2 -> 0.20f
                        else -> 0.12f
                    }

                    else -> when (distance) {
                        1 -> 0.55f
                        2 -> 0.36f
                        3 -> 0.24f
                        else -> 0.16f
                    }
                }

                val color by animateColorAsState(
                    targetValue = colors.onSurface.copy(
                        alpha = targetAlpha.coerceAtLeast(minimumAlpha)
                    ),
                    animationSpec = tween(320),
                    label = "Lyric focus"
                )

                val scale by animateFloatAsState(
                    targetValue = when {
                        active -> 1f
                        !following -> 0.97f
                        distance == 1 -> 0.96f
                        else -> 0.93f
                    },
                    animationSpec = tween(320),
                    label = "Lyric scale"
                )

                if (line.text.isBlank()) {
                    val nextTimestamp =
                        displayLines.getOrNull(index + 1)?.timeMs
                            ?: line.timeMs

                    val gapMs = nextTimestamp - line.timeMs

                    val progress = if (gapMs > 0L) {
                        (
                                (positionMs - line.timeMs).toFloat() /
                                        gapMs.toFloat()
                                ).coerceIn(0f, 1f)
                    } else {
                        0f
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(16.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        AnimatedVisibility(
                            visible = active &&
                                    following &&
                                    gapMs >= 4_000L,
                            enter = fadeIn(tween(220)) +
                                    scaleIn(tween(220), initialScale = 0.85f),
                            exit = fadeOut(tween(180)) +
                                    scaleOut(tween(180), targetScale = 0.85f)
                        ) {
                            InstrumentalWaitingDots(
                                progress = progress
                            )
                        }
                    }
                } else {
                    val lyricInteraction = remember {
                        MutableInteractionSource()
                    }

                    val lyricPressed by lyricInteraction
                        .collectIsPressedAsState()

                    val pressGlow by animateFloatAsState(
                        targetValue = if (lyricPressed) 0.12f else 0f,
                        animationSpec = tween(
                            durationMillis = if (lyricPressed) 100 else 240
                        ),
                        label = "Lyric press glow"
                    )

                    var moment by remember(line) { mutableStateOf<MomentSelection?>(null) }
                    val menu = rememberRexyPopupState()
                    Box {
                        Text(
                            text = line.text,
                            fontFamily = RexyFontFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 29.sp,
                            lineHeight = 37.sp,
                            color = color,
                            modifier = Modifier
                                .fillMaxWidth()
                                .graphicsLayer {
                                    scaleX = scale
                                    scaleY = scale

                                    transformOrigin =
                                        TransformOrigin(
                                            0f,
                                            0.5f
                                        )
                                }
                                .background(
                                    color = colors.onSurface.copy(alpha = pressGlow),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .combinedClickable(
                                    interactionSource = lyricInteraction,
                                    indication = null,
                                    onClickLabel = "Seek to lyric",
                                    onLongClickLabel = "Lyric options",
                                    onLongClick = {
                                        moment = captureMoment(line)
                                        menu.open()
                                    },
                                    onClick = {
                                        onSeek(line.timeMs)
                                        following = true
                                    }
                                )
                        )
                        Box(Modifier.align(Alignment.TopEnd).size(34.dp)) {
                            RexyAnimatedPopup(menu, panelTint) {
                                RexyPopupItem("Save moment", divider = onShare != null, onClick = { moment?.let(onSaveMoment) })
                                if (onShare != null) RexyPopupItem("Share lyrics", enabled = shareEnabled) { onShare(vocalIndices[index]) }
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = !following && !selecting,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(bottom = 8.dp, end = 4.dp),
            enter = fadeIn(tween(220)) +
                    scaleIn(tween(220), initialScale = 0.85f),
            exit = fadeOut(tween(180)) +
                    scaleOut(tween(180), targetScale = 0.85f)
        ) {
            val returnInteraction = remember {
                MutableInteractionSource()
            }

            val returnPressed by returnInteraction
                .collectIsPressedAsState()

            val returnGlow by animateFloatAsState(
                targetValue = if (returnPressed) 0.28f else 0.14f,
                animationSpec = tween(
                    if (returnPressed) 100 else 220
                ),
                label = "Return lyrics glow"
            )

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .semantics {
                        contentDescription = "Return to current line"
                    }
                    .clickable(
                        interactionSource = returnInteraction,
                        indication = null,
                        role = Role.Button
                    ) {
                        following = true
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(
                            colors.onSurface.copy(alpha = returnGlow),
                            CircleShape
                        )
                        .border(
                            width = 1.dp,
                            color = colors.onSurface.copy(alpha = 0.10f),
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.rexy_lyrics_return),
                        contentDescription = null,
                        tint = colors.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun InstrumentalWaitingDots(
    progress: Float
) {
    val colors = MaterialTheme.colorScheme
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.semantics {
            contentDescription = "Waiting for next lyric"
        }
    ) {
        repeat(3) { index ->
            val fill = (
                    progress * 3f - index
                    ).coerceIn(0f, 1f)

            val alpha by animateFloatAsState(
                targetValue = 0.22f + fill * 0.78f,
                animationSpec = tween(180),
                label = "Instrumental dot $index"
            )

            Box(
                modifier = Modifier
                    .size(11.dp)
                    .background(
                        color = colors.onSurface.copy(
                            alpha = alpha
                        ),
                        shape = CircleShape
                    )
            )
        }
    }
}
private fun formatLyricsOffset(offsetMs: Int): String {
    return if (offsetMs == 0) {
        "0.0 s"
    } else {
        String.format(
            Locale.US,
            "%+.1f s",
            offsetMs / 1000f
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LyricsTimingDialog(
    offsetMs: Int,
    panelTint: State<Color>,
    onOffsetChange: (Int) -> Unit,
    onDismiss: () -> Unit,
    onSave: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(24.dp)

    val progress = remember {
        Animatable(0f)
    }

    var closeAction by remember {
        mutableStateOf<Boolean?>(null)
    }

    fun close(save: Boolean) {
        if (closeAction == null) {
            closeAction = save
        }
    }

    LaunchedEffect(closeAction) {
        val action = closeAction

        if (action == null) {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(190)
            )
        } else {
            progress.animateTo(
                targetValue = 0f,
                animationSpec = tween(150)
            )

            if (action) {
                onSave()
            } else {
                onDismiss()
            }
        }
    }

    Dialog(
        onDismissRequest = { close(false) },
        properties = DialogProperties(
            dismissOnBackPress = true,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        val window = (
                LocalView.current.parent
                        as? DialogWindowProvider
                )?.window

        // Use Rexy's animation instead of the window animation.
        SideEffect {
            window?.setWindowAnimations(0)
            window?.setDimAmount(0f)
        }

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Color.Black.copy(
                            alpha = 0.48f * progress.value
                        )
                    )
                    .clickable(
                        interactionSource = null,
                        indication = null
                    ) {
                        close(false)
                    }
            )

            Surface(
                modifier = Modifier
                    .padding(24.dp)
                    .widthIn(max = 380.dp)
                    .fillMaxWidth()
                    .graphicsLayer {
                        alpha = progress.value

                        val scale =
                            0.97f + 0.03f * progress.value

                        scaleX = scale
                        scaleY = scale
                    },
                shape = shape,
                color = colors.surface,
                contentColor = colors.onSurface,
                tonalElevation = 0.dp,
                shadowElevation = if (colors.isLight) 3.dp else 12.dp,
                border = BorderStroke(
                    1.dp,
                    colors.outline
                )
            ) {
                Column(
                    modifier = Modifier
                        .artworkPanelSurface(panelTint, colors.surface)
                        .verticalScroll(rememberScrollState())
                        .padding(22.dp),
                    horizontalAlignment =
                        Alignment.CenterHorizontally,
                    verticalArrangement =
                        Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = "Adjust synchronization",
                        fontFamily = RexyFontFamily,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onSurface
                    )

                    Spacer(Modifier.height(6.dp))

                    Text(
                        text = formatLyricsOffset(offsetMs),
                        fontFamily = RexyFontFamily,
                        fontSize = 38.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface
                    )

                    Text(
                        text = when {
                            offsetMs > 0 ->
                                "Lyrics appear later"

                            offsetMs < 0 ->
                                "Lyrics appear earlier"

                            else ->
                                "Original timing"
                        },
                        fontFamily = RexyFontFamily,
                        fontSize = 13.sp,
                        color = colors.onSurfaceVariant
                    )

                    Slider(
                        value = offsetMs.toFloat(),
                        onValueChange = { value ->
                            onOffsetChange(
                                (value / 100f)
                                    .roundToInt() * 100
                            )
                        },
                        valueRange = -5000f..5000f,
                        enabled = closeAction == null,

                        thumb = {
                            Box(
                                modifier = Modifier.size(24.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(16.dp)
                                        .background(
                                            colors.onSurface,
                                            CircleShape
                                        )
                                )
                            }
                        },

                        track = {
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(12.dp)
                            ) {
                                val middle = size.width / 2f

                                val fraction =
                                    (offsetMs + 5000f) / 10000f

                                val thumbX =
                                    size.width * fraction

                                val y = size.height / 2f

                                drawLine(
                                    color = colors.onSurface
                                        .copy(alpha = 0.16f),
                                    start = Offset(0f, y),
                                    end = Offset(size.width, y),
                                    strokeWidth = 4.dp.toPx(),
                                    cap = StrokeCap.Round
                                )

                                if (offsetMs != 0) {
                                    drawLine(
                                        color = colors.onSurface
                                            .copy(alpha = 0.85f),
                                        start = Offset(middle, y),
                                        end = Offset(thumbX, y),
                                        strokeWidth = 4.dp.toPx(),
                                        cap = StrokeCap.Round
                                    )
                                }

                                drawCircle(
                                    color = colors.onSurface
                                        .copy(alpha = 0.45f),
                                    radius = 2.dp.toPx(),
                                    center = Offset(middle, y)
                                )
                            }
                        }
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement =
                            Arrangement.SpaceBetween
                    ) {
                        LyricsTimingAction(
                            text = "−0.1s",
                            enabled = closeAction == null &&
                                    offsetMs > -5000,
                            onClick = {
                                onOffsetChange(offsetMs - 100)
                            }
                        )

                        LyricsTimingAction(
                            text = "Reset",
                            enabled = closeAction == null,
                            onClick = {
                                onOffsetChange(0)
                            }
                        )

                        LyricsTimingAction(
                            text = "+0.1s",
                            enabled = closeAction == null &&
                                    offsetMs < 5000,
                            onClick = {
                                onOffsetChange(offsetMs + 100)
                            }
                        )
                    }

                    Text(
                        text = "Changes apply live while music plays.\nSaved for this song only.",
                        fontFamily = RexyFontFamily,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        color = colors.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(6.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement =
                            Arrangement.spacedBy(10.dp)
                    ) {
                        LyricsTimingAction(
                            text = "Cancel",
                            modifier = Modifier.weight(1f),
                            enabled = closeAction == null,
                            onClick = {
                                close(false)
                            }
                        )

                        LyricsTimingAction(
                            text = "Done",
                            modifier = Modifier.weight(1f),
                            enabled = closeAction == null,
                            prominent = true,
                            onClick = {
                                close(true)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsTimingAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    prominent: Boolean = false
) {
    val colors = MaterialTheme.colorScheme

    TextButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.textButtonColors(
            containerColor = if (prominent) {
                colors.onSurface
            } else {
                colors.onSurface.copy(alpha = 0.07f)
            },
            contentColor = if (prominent) {
                colors.surface
            } else {
                colors.onSurface
            },
            disabledContentColor =
                colors.onSurface.copy(alpha = 0.3f)
        ),
        contentPadding = PaddingValues(
            horizontal = 12.dp,
            vertical = 10.dp
        )
    ) {
        Text(
            text = text,
            fontFamily = RexyFontFamily,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
