package com.rex.rexy.ui.player

import com.rex.rexy.ui.theme.RexyColors
import com.rex.rexy.playback.RexyManualFade
import com.rex.rexy.playback.ManualFadePhase
import androidx.compose.ui.semantics.stateDescription

import com.rex.rexy.R
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Icon
import android.content.Context
import android.media.AudioManager
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import android.os.SystemClock
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RexyVolumeControl(
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme

    val audioManager = remember(context) {
        context.applicationContext.getSystemService(
            Context.AUDIO_SERVICE
        ) as AudioManager
    }

    val stream = AudioManager.STREAM_MUSIC

    val minimum = remember(audioManager) {
        if (Build.VERSION.SDK_INT >= 28) {
            audioManager.getStreamMinVolume(stream)
        } else {
            0
        }
    }

    val maximum = remember(audioManager) {
        audioManager.getStreamMaxVolume(stream)
    }

    val upperBound = maximum.coerceAtLeast(minimum + 1)

    val fixedVolume = remember(audioManager, enabled) {
        audioManager.isVolumeFixed
    }

    val sliderEnabled =
        enabled && maximum > minimum && !fixedVolume

    val initialVolume = remember(audioManager) {
        audioManager.getStreamVolume(stream)
    }

    var volume by remember(audioManager) {
        mutableIntStateOf(initialVolume)
    }

    var sliderValue by remember(audioManager) {
        mutableFloatStateOf(initialVolume.toFloat())
    }

    var isTouching by remember {
        mutableStateOf(false)
    }

    var lastInputAt by remember {
        mutableLongStateOf(0L)
    }

    val volumeRequests = remember(audioManager, enabled) {
        Channel<Int>(Channel.CONFLATED)
    }

    // Process volume changes away from the UI thread.
    LaunchedEffect(audioManager, enabled, volumeRequests) {
        if (!enabled) return@LaunchedEffect

        while (true) {
            val requested = withTimeoutOrNull(150L) {
                volumeRequests.receive()
            }

            if (requested != null) {
                withContext(Dispatchers.IO) {
                    runCatching {
                        audioManager.setStreamVolume(
                            stream,
                            requested,
                            0
                        )
                    }
                }
            } else if (
                !isTouching &&
                SystemClock.elapsedRealtime() - lastInputAt > 200L
            ) {
                val actualVolume = withContext(Dispatchers.IO) {
                    audioManager.getStreamVolume(stream)
                }

                if (
                    !isTouching &&
                    SystemClock.elapsedRealtime() - lastInputAt > 200L
                ) {
                    volume = actualVolume
                    sliderValue = actualVolume.toFloat()
                }
            }
        }
    }

    val thumbSize by animateDpAsState(
        targetValue = if (isTouching) 20.dp else 12.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "Volume thumb response"
    )

    val trackHeight by animateDpAsState(
        targetValue = if (isTouching) 7.dp else 4.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "Volume track response"
    )

    val manualFade by RexyManualFade.state.collectAsState()
    // Keep system volume as the editable baseline, and render the temporary gain separately.
    val displayedValue = minimum + (sliderValue - minimum) * manualFade.displayGain
    val fraction = (
            (displayedValue - minimum) /
                    (upperBound - minimum)
            ).coerceIn(0f, 1f)

    Row(
        modifier = modifier.height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        VolumeSpeakerIcon(
            loud = false,
            muted = displayedValue <= minimum
        )

        Slider(
            value = displayedValue.coerceIn(
                minimum.toFloat(),
                upperBound.toFloat()
            ),

            onValueChange = { value ->
                RexyManualFade.onVolumeAdjustment()
                lastInputAt = SystemClock.elapsedRealtime()

                sliderValue = value

                val requested = value.roundToInt()
                    .coerceIn(minimum, upperBound)

                // Only contact Android when the actual
                // volume level changes.
                if (requested != volume) {
                    volume = requested
                    volumeRequests.trySend(requested)
                }
            },

            onValueChangeFinished = {
                sliderValue = volume.toFloat()
                lastInputAt = SystemClock.elapsedRealtime()
            },

            valueRange =
                minimum.toFloat()..upperBound.toFloat(),

            enabled = sliderEnabled,

            thumb = {
                // Fixed outer size prevents layout shifts.
                Box(
                    modifier = Modifier.size(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(thumbSize)
                            .background(
                                color = colors.onSurface.copy(
                                    alpha = if (sliderEnabled) {
                                        1f
                                    } else {
                                        0.38f
                                    }
                                ),
                                shape = CircleShape
                            )
                    )
                }
            },

            track = {
                // The track grows visually without
                // changing the slider's layout.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(trackHeight)
                            .background(
                                color = colors.onSurface.copy(
                                    alpha = if (colors.background == RexyColors.LightBackground) 0.23f else 0.16f
                                ),
                                shape = CircleShape
                            )
                    ) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .fillMaxWidth(fraction)
                                .fillMaxHeight()
                                .background(
                                    color = colors.onSurface.copy(
                                        alpha = if (sliderEnabled) {
                                            0.85f
                                        } else {
                                            0.38f
                                        }
                                    ),
                                    shape = CircleShape
                                )
                        )
                    }
                }
            },

            modifier = Modifier
                .weight(1f)
                .pointerInput(sliderEnabled) {
                    if (!sliderEnabled) {
                        return@pointerInput
                    }

                    awaitEachGesture {
                        awaitFirstDown(
                            requireUnconsumed = false,
                            pass = PointerEventPass.Initial
                        )

                        isTouching = true

                        try {
                            while (true) {
                                val event = awaitPointerEvent(
                                    PointerEventPass.Initial
                                )

                                if (event.changes.none { it.pressed }) {
                                    break
                                }
                            }
                        } finally {
                            isTouching = false
                        }
                    }
                }
                .semantics {
                    contentDescription = "Media volume"
                    when (manualFade.phase) {
                        ManualFadePhase.FadedPause -> stateDescription = "Playback faded out"
                        ManualFadePhase.PartialOut, ManualFadePhase.PartialIn ->
                            stateDescription = "Temporarily reduced volume"
                        ManualFadePhase.Out -> stateDescription = "Fading out"
                        ManualFadePhase.In, ManualFadePhase.Restore -> stateDescription = "Fading in"
                        else -> Unit
                    }
                }
        )

        VolumeSpeakerIcon(
            loud = true,
            muted = false
        )
    }
}

@Composable
private fun VolumeSpeakerIcon(
    loud: Boolean,
    muted: Boolean
) {
    val tint = MaterialTheme.colorScheme.onSurfaceVariant

    Icon(
        painter = painterResource(when {
            muted -> R.drawable.rexy_volume_muted
            loud -> R.drawable.rexy_volume_high
            else -> R.drawable.rexy_volume_low
        }),
        contentDescription = null,
        tint = tint,
        modifier = Modifier.size(20.dp)
    )
}
