package com.rex.rexy.ui.player

import com.rex.rexy.R
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.rex.rexy.data.lyrics.LyricsSyncDraft
import com.rex.rexy.data.lyrics.LyricsFileExporter
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Icon
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.rex.rexy.data.local.LocalSong
import com.rex.rexy.data.lyrics.LyricLine
import com.rex.rexy.data.lyrics.LyricsRepository
import com.rex.rexy.data.lyrics.LyricsResult
import com.rex.rexy.data.lyrics.LyricsTimingStore
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.rex.rexy.ui.theme.RexyFontFamily
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.runtime.DisposableEffect
import com.rex.rexy.data.settings.RexySettings

@Composable
internal fun RexyLyrics(
    song: LocalSong,
    positionMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
    isPlaying: Boolean,
    onTogglePlayback: () -> Unit,
    readPosition: () -> Long?,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val view = LocalView.current

    val keepScreenAwake = remember(context) {
        RexySettings.keepLyricsScreenAwake(context)
    }

// Respect the user's screen-awake preference.
    if (keepScreenAwake) {
        DisposableEffect(view) {
            val previousKeepScreenOn = view.keepScreenOn

            view.keepScreenOn = true

            onDispose {
                view.keepScreenOn = previousKeepScreenOn
            }
        }
    }

    val timingKey = song.uri.toString()
    val timingScope = rememberCoroutineScope()
    var savedOffsetMs by remember(timingKey) { mutableIntStateOf(0) }
    var timingReady by remember(timingKey) { mutableStateOf(false) }
    var timingSaving by remember(timingKey) { mutableStateOf(false) }

    LaunchedEffect(timingKey) {
        try {
            savedOffsetMs = LyricsTimingStore.load(context.applicationContext, song)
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

    var menuOpen by remember(song.uri) {
        mutableStateOf(false)
    }

    var retry by remember(song.uri, durationMs) {
        mutableIntStateOf(0)
    }

    var result by remember(song.uri, durationMs) {
        mutableStateOf<LyricsResult>(LyricsResult.Loading)
    }

    var isRefreshing by remember(song.uri, durationMs) {
        mutableStateOf(false)
    }

    var editorDraft by remember(timingKey) { mutableStateOf<LyricsSyncDraft?>(null) }
    var editorBusy by remember(timingKey) { mutableStateOf(false) }
    var hasSyncDraft by remember(timingKey) { mutableStateOf(false) }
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

    LaunchedEffect(song.uri, durationMs, retry) {
        if (durationMs <= 0L) {
            return@LaunchedEffect
        }

        val hasExistingLyrics =
            result is LyricsResult.Synced ||
                    result is LyricsResult.Plain

        isRefreshing = true

        if (!hasExistingLyrics) {
            result = LyricsResult.Loading
        }

        val updatedLyrics = LyricsRepository.load(
            context.applicationContext,
            song,
            durationMs,
            forceRefresh = retry > 0,
            allowNetwork =
                RexySettings.autoFetchLyrics(context) ||
                        retry > 0
        )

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

    Box(modifier = modifier) {

        // Preserve the existing lyrics viewport.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 76.dp),
            contentAlignment = Alignment.Center
        ) {
            when (val lyrics = result) {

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
                            color = Color.White.copy(alpha = 0.9f),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold
                        )

                        Text(
                            text = "Fetch lyrics for this song.",
                            color = Color.White.copy(alpha = 0.55f),
                            fontSize = 14.sp,
                            textAlign = TextAlign.Center
                        )

                        Spacer(Modifier.height(6.dp))

                        Surface(
                            onClick = { retry++ },
                            shape = RoundedCornerShape(50),
                            color = Color.White.copy(alpha = 0.12f),
                            border = androidx.compose.foundation.BorderStroke(
                                1.dp,
                                Color.White.copy(alpha = 0.08f)
                            )
                        ) {
                            Text(
                                text = "Fetch lyrics",
                                modifier = Modifier.padding(
                                    horizontal = 24.dp,
                                    vertical = 12.dp
                                ),
                                color = Color.White,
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
                            color = Color.White,
                            strokeWidth = 2.dp
                        )

                        Text(
                            text = "Finding lyrics…",
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 13.sp
                        )
                    }
                }

                is LyricsResult.Synced -> {
                    key(song.uri) {
                        SyncedLyrics(
                            lines = lyrics.lines,
                            positionMs =
                                positionMs - effectiveOffsetMs,
                            onSeek = { timestamp ->
                                onSeek(
                                    (timestamp + effectiveOffsetMs)
                                        .coerceIn(
                                            0L,
                                            durationMs.coerceAtLeast(0L)
                                        )
                                )
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                is LyricsResult.Plain -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            vertical = 20.dp
                        ),
                        verticalArrangement =
                            Arrangement.spacedBy(22.dp)
                    ) {
                        item {
                            Text(
                                text = "Unsynchronized lyrics",
                                fontSize = 12.sp,
                                color = Color.White.copy(
                                    alpha = 0.55f
                                )
                            )
                        }

                        itemsIndexed(
                            lyrics.text.lines().filter {
                                it.isNotBlank()
                            }
                        ) { _, line ->
                            Text(
                                text = line,
                                fontSize = 27.sp,
                                lineHeight = 35.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = RexyFontFamily,
                                color = Color.White.copy(
                                    alpha = 0.85f
                                )
                            )
                        }
                    }
                }

                is LyricsResult.Unavailable -> {
                    Column(
                        horizontalAlignment =
                            Alignment.CenterHorizontally,
                        verticalArrangement =
                            Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(20.dp)
                    ) {
                        Text(
                            text = lyrics.message,
                            color = Color.White.copy(alpha = 0.75f),
                            textAlign = TextAlign.Center,
                            fontSize = 15.sp
                        )

                        TextButton(
                            onClick = { retry++ }
                        ) {
                            Text(
                                text = "Try again",
                                color = Color.White
                            )
                        }
                    }
                }
            }
        }

        // Lyrics options in the song header.
        // Lyrics options in the song header.
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(
                    top = 4.dp,
                    end = 4.dp
                )
        ) {
            val menuInteraction = remember {
                MutableInteractionSource()
            }

            val menuPressed by menuInteraction
                .collectIsPressedAsState()

            val menuGlow by animateFloatAsState(
                targetValue = if (menuPressed) 0.20f else 0.09f,
                animationSpec = tween(
                    if (menuPressed) 100 else 220
                ),
                label = "Lyrics menu glow"
            )

            Box(
                modifier = Modifier
                    .size(48.dp)
                    .semantics {
                        contentDescription = "Lyrics options"
                    }
                    .clickable(
                        interactionSource = menuInteraction,
                        indication = null,
                        role = Role.Button
                    ) {
                        menuOpen = true
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .background(
                            Color.White.copy(alpha = menuGlow),
                            CircleShape
                        )
                        .border(
                            width = 1.dp,
                            color = Color.White.copy(alpha = 0.07f),
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        horizontalArrangement =
                            Arrangement.spacedBy(3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(3) {
                            Box(
                                modifier = Modifier
                                    .size(3.dp)
                                    .background(
                                        Color.White.copy(alpha = 0.94f),
                                        CircleShape
                                    )
                            )
                        }
                    }
                }
            }

            DropdownMenu(
                expanded = menuOpen,
                onDismissRequest = {
                    menuOpen = false
                },
                offset = DpOffset(
                    x = (-4).dp,
                    y = 6.dp
                ),
                shape = RoundedCornerShape(20.dp),
                containerColor = Color(0xFF18181B).copy(alpha = 0.98f),
                tonalElevation = 0.dp,
                shadowElevation = 10.dp,
                border = androidx.compose.foundation.BorderStroke(
                    1.dp,
                    Color.White.copy(alpha = 0.07f)
                )
            ) {
                DropdownMenuItem(
                    text = {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Text(
                                text = "Adjust synchronization",
                                fontFamily = RexyFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 15.sp,
                                color = Color.White.copy(alpha = 0.96f)
                            )

                            Text(
                                text = formatLyricsOffset(savedOffsetMs),
                                fontFamily = RexyFontFamily,
                                fontSize = 12.sp,
                                color = Color.White.copy(alpha = 0.55f)
                            )
                        }
                    },
                    enabled = result is LyricsResult.Synced && timingReady && !timingSaving,
                    onClick = {
                        menuOpen = false
                        draftOffsetMs = savedOffsetMs
                    }
                )

                if (result is LyricsResult.Plain || result is LyricsResult.Synced || hasSyncDraft) {
                    DropdownMenuItem(
                        text = { Text(if (hasSyncDraft) "Resume synchronization" else if (result is LyricsResult.Plain) "Tap to synchronize" else "Edit synchronization", color = Color.White, fontFamily = RexyFontFamily) },
                        enabled = !editorBusy && !isRefreshing && timingReady && !timingSaving && durationMs > 0L,
                        onClick = {
                            menuOpen = false
                            val current = result
                            editorBusy = true
                            timingScope.launch {
                                try {
                                    editorDraft = LyricsRepository.readSyncDraft(context.applicationContext, song)
                                        ?: LyricsSyncDraft.from(current, savedOffsetMs)
                                } catch (e: CancellationException) { throw e }
                                catch (e: Exception) { Toast.makeText(context, e.message ?: "Couldn't open synchronization editor.", Toast.LENGTH_LONG).show() }
                                finally { editorBusy = false }
                            }
                        }
                    )
                }
                if (result is LyricsResult.Synced) {
                    DropdownMenuItem(
                        text = { Text("Export LRC", color = Color.White, fontFamily = RexyFontFamily) },
                        enabled = !exportBusy && !editorBusy && timingReady && !timingSaving && !isRefreshing,
                        onClick = {
                            menuOpen = false
                            val current = result as? LyricsResult.Synced ?: return@DropdownMenuItem
                            exportBusy = true
                            timingScope.launch {
                                try {
                                    val document = LyricsFileExporter.prepare(context.applicationContext, song, current.lines, savedOffsetMs)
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

                DropdownMenuItem(
                    text = {
                        Text(
                            text = if (
                                result is LyricsResult.ManualFetchRequired
                            ) {
                                "Fetch lyrics"
                            } else {
                                "Refresh lyrics"
                            },
                            fontFamily = RexyFontFamily,
                            fontWeight = FontWeight.Medium,
                            fontSize = 15.sp,
                            color = Color.White.copy(alpha = 0.96f)
                        )
                    },
                    enabled = !isRefreshing &&
                            result !is LyricsResult.Loading,
                    onClick = {
                        menuOpen = false
                        retry++
                    }
                )
            }
        }
    }

    editorDraft?.let { draft ->
        key(timingKey) {
            LyricsSyncEditor(
                initial = draft,
                positionMs = positionMs,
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

    draftOffsetMs?.let { offset ->
        LyricsTimingDialog(
            offsetMs = offset,
            onOffsetChange = {
                draftOffsetMs = it.coerceIn(-5000, 5000)
            },
            onDismiss = {
                // Cancel restores the previous timing.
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
private fun SyncedLyrics(
    lines: List<LyricLine>,
    positionMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val displayLines = remember(lines) {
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

                // Merge consecutive instrumental markers.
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
    }

    val activeIndex = displayLines.indexOfLast {
        it.timeMs <= positionMs ||
                (it.timeMs == 0L && it.text.isBlank())
    }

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
    LaunchedEffect(dragging) {
        if (dragging) {
            following = false
        }
    }

    // Follow the current lyric only when requested.
    LaunchedEffect(activeIndex, following, dragging) {
        if (following && !dragging && displayLines.isNotEmpty()) {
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
                    drawRect(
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
                top = viewportHeight * 0.24f,
                bottom = viewportHeight * 0.76f
            ),
            verticalArrangement =
                Arrangement.spacedBy(26.dp)
        ) {
            itemsIndexed(
                items = displayLines,
                key = { index, _ -> index }
            ) { index, line ->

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
                    targetValue = Color.White.copy(
                        alpha = targetAlpha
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
                                color = Color.White.copy(alpha = pressGlow),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable(
                                interactionSource = lyricInteraction,
                                indication = null
                            ) {
                                onSeek(line.timeMs)
                                following = true
                            }
                    )
                }
            }
        }

        // Floating return-to-current-line button.
        AnimatedVisibility(
            visible = !following,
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
                            Color.White.copy(alpha = returnGlow),
                            CircleShape
                        )
                        .border(
                            width = 1.dp,
                            color = Color.White.copy(alpha = 0.10f),
                            shape = CircleShape
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painter = painterResource(R.drawable.rexy_lyrics_return),
                        contentDescription = null,
                        tint = Color.White,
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
                        color = Color.White.copy(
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
            // Animated background dimming.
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
                shadowElevation = 12.dp,
                border = BorderStroke(
                    1.dp,
                    colors.outline
                )
            ) {
                Column(
                    modifier = Modifier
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
