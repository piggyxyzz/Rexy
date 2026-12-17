package com.rex.rexy.ui.player

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.rex.rexy.data.local.LocalArtworkReader
import com.rex.rexy.data.local.LocalSong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class LyricImageStyle(
    val crop: LyricImageCrop = LyricImageCrop(),
    val dim: Float = 0.62f,
    val blur: Boolean = false
)

@Composable
internal fun LyricShareSheet(
    song: LocalSong,
    excerpt: String,
    panelTint: State<Color>,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext
    val scope = rememberCoroutineScope()
    val colors = MaterialTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    var background by remember { mutableStateOf(LyricCardBackground.Adaptive) }
    var ratio by remember { mutableStateOf(LyricCardRatio.Square) }
    var artwork by remember { mutableStateOf<LyricShareImage?>(null) }
    var artworkLoading by remember { mutableStateOf(true) }
    val accent = rememberArtworkAccent(song)

    LaunchedEffect(song.uri, song.artworkRevision) {
        try {
            val source = LocalArtworkReader.Source(song.uri, song.artworkRevision)
            val cover = LocalArtworkReader.load(app, source, 1536)
            artwork = cover?.let { withContext(Dispatchers.Default) { LyricShareImage.prepare(it) } }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("LyricShare", "Could not prepare artwork", e)
        } finally {
            artworkLoading = false
        }
    }

    var custom by remember { mutableStateOf<LyricShareImage?>(null) }
    var loadingPhoto by remember { mutableStateOf(false) }
    var artworkStyle by remember { mutableStateOf(LyricImageStyle()) }
    var customStyle by remember { mutableStateOf(LyricImageStyle()) }
    var minimalDark by remember(dark) { mutableStateOf(dark) }
    var showImageControls by remember { mutableStateOf(false) }
    var sharing by remember { mutableStateOf(false) }
    var confirmRights by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            loadingPhoto = true
            scope.launch {
                try {
                    custom = readLyricShareImage(app, uri)
                    customStyle = LyricImageStyle()
                    background = LyricCardBackground.Custom
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Toast.makeText(context, "Couldn’t open this image.", Toast.LENGTH_SHORT).show()
                } finally {
                    loadingPhoto = false
                }
            }
        }
    }
    fun pickPhoto() {
        try {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (e: Exception) {
            Toast.makeText(context, "Couldn’t open the photo picker.", Toast.LENGTH_SHORT).show()
        }
    }

    val image = when (background) {
        LyricCardBackground.Artwork -> artwork
        LyricCardBackground.Custom -> custom
        else -> null
    }
    val style = if (background == LyricCardBackground.Custom) customStyle else artworkStyle
    fun updateImageStyle(updated: LyricImageStyle) {
        if (background == LyricCardBackground.Custom) customStyle = updated else artworkStyle = updated
    }

    val palette = when {
        image != null -> LyricCardPalette(Color.Black.toArgb(), Color.Black.toArgb(), Color.White.toArgb())
        background == LyricCardBackground.Minimal -> {
            val base = if (minimalDark) Color(0xFF19191C) else Color(0xFFF6F4F0)
            val foreground = if (minimalDark) Color.White else Color.Black
            LyricCardPalette(base.toArgb(), base.toArgb(), foreground.toArgb())
        }
        else -> {
            val base = if (dark) Color.Black else Color.White
            val tint = accent ?: colors.primary
            val top = lerp(base, tint, if (dark) 0.37f else 0.30f)
            val bottom = lerp(base, tint, 0.13f)
            val foreground = if (dark) Color.White else Color.Black
            LyricCardPalette(top.toArgb(), bottom.toArgb(), foreground.toArgb())
        }
    }
    val prepared by key(song, excerpt, ratio, palette.foreground) {
        produceState<Result<LyricCardText>?>(null) {
            value = try {
                Result.success(withContext(Dispatchers.Default) {
                    LyricCardText.prepare(app, song.displayTitle, song.displayArtist, excerpt, ratio, palette.foreground)
                })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(e)
            }
        }
    }
    val card = prepared?.getOrNull()?.let { text ->
        LyricShareCard(
            ratio, text, artwork?.original,
            if (style.blur) image?.blurred else image?.original,
            style.crop, style.dim, palette
        )
    }
    val busy = sharing || loadingPhoto

    RexyPlayerSheet(
        title = "Share lyrics",
        panelTint = panelTint,
        onDismiss = onDismiss,
        showCloseButton = true,
        dragToDismiss = true,
        dismissEnabled = !sharing,
        actions = {
            FilledTonalButton(
                enabled = card != null && !busy && !artworkLoading,
                onClick = { confirmRights = true }
            ) { Text(if (sharing) "Preparing…" else "Share image") }
        }
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val previewHeight = minOf(maxWidth / ratio.aspectRatio, maxHeight * 0.53f, 320.dp)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.fillMaxWidth().height(previewHeight),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        card != null -> LyricCardPreview(
                            modifier = Modifier.width(previewHeight * ratio.aspectRatio).fillMaxHeight(),
                            card = card,
                            excerpt = excerpt,
                            image = image?.original,
                            enabled = !busy && showImageControls,
                            onCrop = { updateImageStyle(style.copy(crop = it)) }
                        )
                        prepared?.isFailure == true -> Text(
                            "This card couldn’t be rendered. Try fewer lyrics or a taller layout.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        else -> CircularProgressIndicator()
                    }
                }
                Column(
                    Modifier.fillMaxWidth().weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text("Background", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LyricCardBackground.entries.forEach { option ->
                            FilterChip(
                                selected = background == option,
                                onClick = {
                                    if (option == LyricCardBackground.Custom && custom == null) pickPhoto()
                                    else background = option
                                },
                                enabled = !busy && (option != LyricCardBackground.Artwork || artwork != null),
                                label = { Text(option.name) }
                            )
                        }
                    }
                    if (!artworkLoading && artwork == null) {
                        Text("Album artwork unavailable", style = MaterialTheme.typography.bodySmall)
                    }
                    Text("Format", style = MaterialTheme.typography.labelLarge)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LyricCardRatio.entries.forEach { option ->
                            FilterChip(
                                selected = ratio == option,
                                onClick = { ratio = option },
                                enabled = !busy,
                                label = {
                                    Text(option.label, Modifier.semantics {
                                        contentDescription = "${option.title} ${option.label}"
                                    })
                                }
                            )
                        }
                    }
                    if (background == LyricCardBackground.Minimal) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            FilterChip(!minimalDark, { minimalDark = false }, { Text("Light") }, enabled = !busy)
                            FilterChip(minimalDark, { minimalDark = true }, { Text("Dark") }, enabled = !busy)
                        }
                    }
                    if (image != null) {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.Center) {
                            TextButton(enabled = !busy, onClick = { showImageControls = !showImageControls }) {
                                Text(if (showImageControls) "Hide image adjustments" else "Adjust image")
                            }
                            if (background == LyricCardBackground.Custom) {
                                TextButton(enabled = !busy, onClick = ::pickPhoto) { Text("Change photo") }
                            }
                        }
                        if (showImageControls) {
                            Text("Drag the preview to reposition the image.", style = MaterialTheme.typography.bodySmall)
                            LyricImageSlider("Zoom", style.crop.zoom, 1f..3f, !busy) {
                                updateImageStyle(style.copy(crop = style.crop.copy(zoom = it)))
                            }
                            val fitted = style.crop.fit(image.original.width, image.original.height, LYRIC_CARD_WIDTH.toFloat(), ratio.height.toFloat())
                            if (fitted.width() > LYRIC_CARD_WIDTH + 1f) {
                                LyricImageSlider("Horizontal position", style.crop.x, -1f..1f, !busy) {
                                    updateImageStyle(style.copy(crop = style.crop.copy(x = it)))
                                }
                            }
                            if (fitted.height() > ratio.height + 1f) {
                                LyricImageSlider("Vertical position", style.crop.y, -1f..1f, !busy) {
                                    updateImageStyle(style.copy(crop = style.crop.copy(y = it)))
                                }
                            }
                            LyricImageSlider("Dim", style.dim, 0.58f..0.88f, !busy) {
                                updateImageStyle(style.copy(dim = it))
                            }
                            FilterChip(style.blur, { updateImageStyle(style.copy(blur = !style.blur)) }, { Text("Blur") }, enabled = !busy)
                        }
                    }
                }
            }
        }
    }
    if (confirmRights && card != null) {
        AlertDialog(
            onDismissRequest = { confirmRights = false },
            title = { Text("Permission to share") },
            text = { Text("Only share lyrics and images you have permission to share.") },
            dismissButton = { TextButton(onClick = { confirmRights = false }) { Text("Cancel") } },
            confirmButton = {
                TextButton(onClick = {
                    if (sharing || !confirmRights) return@TextButton
                    confirmRights = false
                    sharing = true
                    scope.launch {
                        try {
                            val intent = lyricShareIntent(app, card)
                            context.startActivity(Intent.createChooser(intent, null))
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            android.util.Log.w("LyricShare", "Could not share card", e)
                            Toast.makeText(context, "Couldn’t share this card. Try again.", Toast.LENGTH_SHORT).show()
                        } finally {
                            sharing = false
                        }
                    }
                }) { Text("I have permission") }
            }
        )
    }
}

@Composable
private fun LyricCardPreview(
    card: LyricShareCard,
    excerpt: String,
    image: android.graphics.Bitmap?,
    enabled: Boolean,
    onCrop: (LyricImageCrop) -> Unit,
    modifier: Modifier = Modifier
) {
    val currentCrop by rememberUpdatedState(card.crop)
    val updateCrop by rememberUpdatedState(onCrop)
    Canvas(
        modifier.semantics {
            role = Role.Image
            contentDescription = excerpt
        }
            .then(if (image != null && enabled) Modifier.pointerInput(image, card.ratio) {
                var start = LyricImageCrop()
                var crop = start
                detectDragGestures(
                    onDragStart = {
                        start = currentCrop
                        crop = start
                    },
                    onDragCancel = { updateCrop(start) }
                ) { change, delta ->
                    change.consume()
                    val width = size.height * card.ratio.aspectRatio
                    val height = size.height.toFloat()
                    val fitted = crop.fit(image.width, image.height, width, height)
                    val xOverflow = fitted.width() - width
                    val yOverflow = fitted.height() - height
                    crop = crop.copy(
                        x = if (xOverflow > 1f) (crop.x + 2f * delta.x / xOverflow).coerceIn(-1f, 1f) else crop.x,
                        y = if (yOverflow > 1f) (crop.y + 2f * delta.y / yOverflow).coerceIn(-1f, 1f) else crop.y
                    )
                    updateCrop(crop)
                }
            } else Modifier)
    ) {
        val scale = size.height / card.ratio.height
        drawIntoCanvas {
            val canvas = it.nativeCanvas
            canvas.save()
            canvas.translate((size.width - LYRIC_CARD_WIDTH * scale) / 2f, 0f)
            canvas.scale(scale, scale)
            card.draw(canvas)
            canvas.restore()
        }
    }
}

@Composable
private fun LyricImageSlider(
    label: String, value: Float, range: ClosedFloatingPointRange<Float>, enabled: Boolean, onChange: (Float) -> Unit
) {
    Text(label, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 4.dp))
    Slider(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.semantics { contentDescription = label },
        enabled = enabled,
        valueRange = range
    )
}
