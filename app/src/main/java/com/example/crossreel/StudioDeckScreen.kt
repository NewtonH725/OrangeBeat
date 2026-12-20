package com.example.crossreel

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import com.example.crossreel.ui.theme.*
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * Switch hardware a 2 posizioni posizionato sotto l'header ORANGEBEAT.
 */
@Composable
fun StudioModeSwitch(
    isStudioMode: Boolean,
    hasStudioDraft: Boolean,
    onModeChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = SurfaceContainerLowest,
        border = BorderStroke(1.dp, OutlineVariantColor)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val autoBg by animateColorAsState(
                targetValue = if (!isStudioMode) FlameOrange else SurfaceContainer,
                animationSpec = spring(stiffness = Spring.StiffnessMedium),
                label = "autoTabBg"
            )
            val studioBg by animateColorAsState(
                targetValue = if (isStudioMode) FlameOrange else SurfaceContainer,
                animationSpec = spring(stiffness = Spring.StiffnessMedium),
                label = "studioTabBg"
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(RoundedCornerShape(19.dp))
                    .background(autoBg)
                    .border(
                        1.dp,
                        if (!isStudioMode) FlameOrange else OutlineVariantColor.copy(alpha = 0.5f),
                        RoundedCornerShape(19.dp)
                    )
                    .clickable { onModeChange(false) },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "AUTO",
                    color = if (!isStudioMode) Color.White else TextSecondary,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.sp
                    )
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(44.dp)
                    .clip(RoundedCornerShape(19.dp))
                    .background(studioBg)
                    .border(
                        1.dp,
                        if (isStudioMode) FlameOrange else OutlineVariantColor.copy(alpha = 0.5f),
                        RoundedCornerShape(19.dp)
                    )
                    .clickable { onModeChange(true) },
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    if (hasStudioDraft && !isStudioMode) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(WarmAmber)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text(
                        text = "STUDIO DECK",
                        color = if (isStudioMode) Color.White else TextSecondary,
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.sp
                        )
                    )
                }
            }
        }
    }
}

/**
 * Schermata completa Studio Deck in stile hardware analogico M3 Expressive.
 */
@Composable
fun StudioDeckContent(
    selectedVideos: List<Uri>,
    videoMetadataList: List<VideoMetadata>,
    clips: List<EditClipPlan>,
    canUndo: Boolean,
    audioSession: AndroidAudioSession?,
    selectedSoundtrack: String,
    selectedOrientation: OutputOrientation,
    selectedColorPreset: ColorPreset,
    selectedVfxPreset: VfxPreset,
    selectedDurationSec: Int,
    beatSnapEnabled: Boolean,
    musicVolume: Float,
    outputSpecs: OutputVideoSpecs,
    isGenerating: Boolean,
    generationStatus: String,
    savedVideoUri: Uri?,
    onPickVideos: () -> Unit,
    onGenerateAiDraft: () -> Unit,
    onRecordUndoCheckpoint: () -> Unit,
    onClipsChanged: (List<EditClipPlan>, Boolean) -> Unit,
    onUndo: () -> Unit,
    onToggleBeatSnap: () -> Unit,
    onCycleMusicVolume: () -> Unit,
    onExportReel: () -> Unit,
    onOpenSavedVideo: (Uri) -> Unit
) {
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val tutorialPrefs = remember(context) {
        context.getSharedPreferences(StudioGuideCore.PREFS_NAME, Context.MODE_PRIVATE)
    }
    var showStudioTutorial by remember {
        mutableStateOf(!tutorialPrefs.getBoolean(StudioGuideCore.PREF_SEEN_TOUR_V4, false))
    }

    fun dismissStudioTutorial() {
        tutorialPrefs.edit().putBoolean(StudioGuideCore.PREF_SEEN_TOUR_V4, true).apply()
        showStudioTutorial = false
    }

    var selectedClipIndex by remember { mutableIntStateOf(0) }
    var playheadMs by remember { mutableLongStateOf(0L) }
    var isPlaying by remember { mutableStateOf(false) }
    var showReplaceSheet by remember { mutableStateOf(false) }

    if (showStudioTutorial) {
        LaunchedEffect(Unit) { isPlaying = false }
        StudioTutorialDialog(onDismiss = { dismissStudioTutorial() })
    }

    val positions = remember(clips) { StudioTimelineCore.computeTimelinePositions(clips) }
    val totalDurationMs = remember(positions) { positions.lastOrNull()?.timelineEndMs ?: 0L }

    LaunchedEffect(clips.size) {
        if (clips.isEmpty()) {
            selectedClipIndex = 0
            playheadMs = 0L
            isPlaying = false
        } else if (selectedClipIndex !in clips.indices) {
            selectedClipIndex = clips.lastIndex.coerceAtLeast(0)
        }
    }

    LaunchedEffect(totalDurationMs) {
        if (playheadMs > totalDurationMs) {
            playheadMs = totalDurationMs
        }
    }

    val safeSelectedIndex = selectedClipIndex.coerceIn(0, (clips.size - 1).coerceAtLeast(0))
    val activeClip = clips.getOrNull(safeSelectedIndex)
    val activeClipPos = positions.getOrNull(safeSelectedIndex)

    fun sourceDurationFor(videoIndex: Int): Long {
        return videoMetadataList.getOrNull(videoIndex)?.durationMs ?: 6000L
    }

    if (isGenerating && isPlaying) {
        LaunchedEffect(isGenerating) {
            isPlaying = false
        }
    }

    if (showReplaceSheet && activeClip != null) {
        ReplaceClipSourceSheet(
            videoUris = selectedVideos,
            metadataList = videoMetadataList,
            currentVideoIndex = activeClip.videoIndex,
            onSelectVideo = { newVideoIdx ->
                val meta = videoMetadataList.getOrNull(newVideoIdx)
                val dur = meta?.durationMs ?: 6000L
                val preferredPeak = meta?.actionPeaks?.firstOrNull()
                val updated = StudioTimelineCore.replaceClipSource(
                    clips = clips,
                    clipIndex = safeSelectedIndex,
                    newVideoIndex = newVideoIdx,
                    newSourceDurationMs = dur,
                    preferredCenterMs = preferredPeak
                )
                onClipsChanged(updated, true)
                showReplaceSheet = false
            },
            onPickMoreVideos = {
                showReplaceSheet = false
                onPickVideos()
            },
            onDismiss = { showReplaceSheet = false }
        )
    }

    // 1. Barra rapida sorgenti & Anteprima AI diretta dentro Studio
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = SurfaceContainerLow,
        border = BorderStroke(1.dp, OutlineVariantColor)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (selectedVideos.size >= 2) {
                            "${selectedVideos.size} CLIP PRONTE • ${selectedSoundtrack.uppercase()}"
                        } else {
                            "CARICA ALMENO 2 CLIP VIDEO"
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                    Text(
                        text = if (audioSession != null) {
                            "Traccia ${audioSession.spec.id.uppercase()} • ${audioSession.slicePlan.effectiveBpm} BPM • ${selectedOrientation.ratioLabel}"
                        } else {
                            "Genera l'anteprima AI in Studio prima di esportare"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = TextMuted
                    )
                }

                Spacer(modifier = Modifier.width(8.dp))

                OutlinedButton(
                    onClick = {
                        isPlaying = false
                        showStudioTutorial = true
                    },
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, FlameOrange.copy(alpha = 0.65f)),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = PrimaryContainerColor.copy(alpha = 0.45f),
                        contentColor = FlameOrange
                    ),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.height(36.dp)
                ) {
                    Text(
                        text = "? GUIDA",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Black),
                        color = FlameOrange
                    )
                }

                Spacer(modifier = Modifier.width(6.dp))

                OutlinedButton(
                    onClick = onPickVideos,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, OutlineVariantColor),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(36.dp)
                ) {
                    Text(
                        text = if (selectedVideos.isEmpty()) "CARICA" else "CLIP",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextPrimary
                    )
                }
            }

            if (selectedVideos.size >= 2) {
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = {
                        isPlaying = false
                        onGenerateAiDraft()
                    },
                    enabled = !isGenerating,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = PrimaryContainerColor,
                        contentColor = FlameOrange
                    ),
                    border = BorderStroke(1.dp, FlameOrange.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                ) {
                    Text(
                        text = if (clips.isEmpty()) {
                            "⚡ GENERA ANTEPRIMA AI (${selectedDurationSec}s)"
                        } else {
                            "⚡ RICALCOLA TAGLI AI (${selectedDurationSec}s)"
                        },
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Black,
                            letterSpacing = 0.6.sp
                        )
                    )
                }
            }
        }
    }

    if (clips.isEmpty() || selectedVideos.isEmpty()) {
        Spacer(modifier = Modifier.height(20.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(28.dp),
            color = SurfaceContainerLow,
            border = BorderStroke(1.dp, OutlineVariantColor)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "STUDIO DECK IN ATTESA",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Black),
                    color = Color.White
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Seleziona i tuoi video dalla galleria per montarli manualmente o generare un'anteprima AI da rifinire.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = onPickVideos,
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = FlameOrange)
                ) {
                    Text("SELEZIONA VIDEO", fontWeight = FontWeight.Black, color = Color.White)
                }
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { showStudioTutorial = true },
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, FlameOrange.copy(alpha = 0.65f))
                ) {
                    Text(
                        text = "📖 SCOPRI COME FUNZIONA LO STUDIO",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = FlameOrange
                    )
                }
            }
        }
        return
    }

    Spacer(modifier = Modifier.height(16.dp))

    // 2. Monitor Live Preview sincronizzato (Video + Musica)
    StudioLiveMonitorCard(
        videoUris = selectedVideos,
        clips = clips,
        positions = positions,
        totalDurationMs = totalDurationMs,
        audioSession = audioSession,
        musicVolume = musicVolume,
        outputOrientation = selectedOrientation,
        colorPreset = selectedColorPreset,
        vfxPreset = selectedVfxPreset,
        playheadMs = playheadMs,
        isPlaying = isPlaying,
        isGenerating = isGenerating,
        canUndo = canUndo,
        onPlayheadUpdated = { newPosMs, activeIdx ->
            playheadMs = newPosMs
            if (!isPlaying && activeIdx in clips.indices) {
                selectedClipIndex = activeIdx
            }
        },
        onTogglePlay = {
            if (!isPlaying && playheadMs >= (totalDurationMs - 80L).coerceAtLeast(0L)) {
                playheadMs = 0L
            }
            isPlaying = !isPlaying
        },
        onPrevClip = {
            isPlaying = false
            val targetIdx = (safeSelectedIndex - 1).coerceAtLeast(0)
            selectedClipIndex = targetIdx
            playheadMs = positions.getOrNull(targetIdx)?.timelineStartMs ?: 0L
        },
        onNextClip = {
            isPlaying = false
            val targetIdx = (safeSelectedIndex + 1).coerceAtMost(clips.lastIndex)
            selectedClipIndex = targetIdx
            playheadMs = positions.getOrNull(targetIdx)?.timelineStartMs ?: 0L
        },
        onUndo = {
            isPlaying = false
            onUndo()
        }
    )

    Spacer(modifier = Modifier.height(16.dp))

    // 3. Card Hardware TIMELINE • BEAT-SNAP (Render 2)
    StudioTimelineCard(
        videoUris = selectedVideos,
        clips = clips,
        positions = positions,
        selectedClipIndex = safeSelectedIndex,
        sourceDurationMs = activeClip?.let { sourceDurationFor(it.videoIndex) } ?: 6000L,
        totalDurationMs = totalDurationMs,
        playheadMs = playheadMs,
        beatSnapEnabled = beatSnapEnabled,
        bpm = audioSession?.slicePlan?.effectiveBpm ?: 136,
        beatTimestampsMs = audioSession?.slicePlan?.beatTimestampsMs ?: emptyList(),
        energyBuckets = audioSession?.slicePlan?.energyBuckets ?: FloatArray(0),
        onSelectClip = { idx ->
            isPlaying = false
            selectedClipIndex = idx
            playheadMs = positions.getOrNull(idx)?.timelineStartMs ?: 0L
        },
        onScrubTimeline = { newMs ->
            isPlaying = false
            playheadMs = newMs.coerceIn(0L, totalDurationMs)
            val atPos = StudioTimelineCore.findClipAtTimelineMs(positions, playheadMs)
            if (atPos != null) {
                selectedClipIndex = atPos.index
            }
        },
        onGestureStart = onRecordUndoCheckpoint,
        onSlipClip = { newStartMs, recordUndo ->
            val clip = activeClip ?: return@StudioTimelineCard
            isPlaying = false
            val srcDur = sourceDurationFor(clip.videoIndex)
            val updated = StudioTimelineCore.slipClip(clips, safeSelectedIndex, newStartMs, srcDur)
            onClipsChanged(updated, recordUndo)
            // Posiziona playhead all'inizio della clip così il monitor mostra subito il nuovo frame
            activeClipPos?.let { playheadMs = it.timelineStartMs }
        },
        onTrimClipEnd = { desiredDurMs ->
            val clip = activeClip ?: return@StudioTimelineCard
            isPlaying = false
            val srcDur = sourceDurationFor(clip.videoIndex)
            val updated = StudioTimelineCore.trimClipDuration(
                clips = clips,
                clipIndex = safeSelectedIndex,
                desiredTimelineDurationMs = desiredDurMs,
                sourceVideoDurationMs = srcDur,
                beatSnapEnabled = beatSnapEnabled,
                beatTimestampsMs = audioSession?.slicePlan?.beatTimestampsMs ?: emptyList(),
                trimFromStart = false
            )
            if (updated != clips) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClipsChanged(updated, false)
            }
        },
        onMoveLeft = {
            if (safeSelectedIndex > 0) {
                isPlaying = false
                onClipsChanged(StudioTimelineCore.moveClip(clips, safeSelectedIndex, safeSelectedIndex - 1), true)
                selectedClipIndex = safeSelectedIndex - 1
            }
        },
        onMoveRight = {
            if (safeSelectedIndex < clips.lastIndex) {
                isPlaying = false
                onClipsChanged(StudioTimelineCore.moveClip(clips, safeSelectedIndex, safeSelectedIndex + 1), true)
                selectedClipIndex = safeSelectedIndex + 1
            }
        },
        onAddClip = {
            isPlaying = false
            val nextVideoIdx = clips.size % selectedVideos.size
            val srcDur = sourceDurationFor(nextVideoIdx)
            val newClip = StudioTimelineCore.buildDefaultManualPlan(listOf(srcDur), 1500L)
                .first()
                .copy(
                    videoIndex = nextVideoIdx,
                    section = StudioTimelineCore.sectionForTimelineFraction(0.8f)
                )
            onClipsChanged(clips + newClip, true)
            selectedClipIndex = clips.size
        },
        onDeleteClip = {
            if (clips.size > 1) {
                isPlaying = false
                val updated = StudioTimelineCore.deleteClip(clips, safeSelectedIndex)
                onClipsChanged(updated, true)
                selectedClipIndex = safeSelectedIndex.coerceAtMost(updated.lastIndex)
            }
        }
    )

    Spacer(modifier = Modifier.height(16.dp))

    // 4. Card Hardware RACK CLIP SELEZIONATA (Render 3)
    if (activeClip != null) {
        StudioClipRackCard(
            clip = activeClip,
            clipNumber = safeSelectedIndex + 1,
            globalVfxPreset = selectedVfxPreset,
            musicVolume = musicVolume,
            hasSourceAudio = videoMetadataList.getOrNull(activeClip.videoIndex)?.hasAudio ?: true,
            onGestureStart = onRecordUndoCheckpoint,
            onSpeedChange = { newSpeed ->
                isPlaying = false
                val srcDur = sourceDurationFor(activeClip.videoIndex)
                val updated = StudioTimelineCore.changeClipSpeed(
                    clips = clips,
                    clipIndex = safeSelectedIndex,
                    newSpeed = newSpeed,
                    sourceVideoDurationMs = srcDur,
                    preserveTimelineDuration = beatSnapEnabled
                )
                onClipsChanged(updated, false)
            },
            onClipAudioChange = { newVol ->
                onClipsChanged(StudioTimelineCore.updateClipAudioVolume(clips, safeSelectedIndex, newVol), false)
            },
            onCycleMusicVolume = onCycleMusicVolume,
            onReplace = {
                isPlaying = false
                showReplaceSheet = true
            },
            onSplit = {
                isPlaying = false
                val offsetInClip = activeClipPos?.let { pos ->
                    if (playheadMs in pos.timelineStartMs..pos.timelineEndMs) {
                        playheadMs - pos.timelineStartMs
                    } else null
                }
                val updated = StudioTimelineCore.splitClip(clips, safeSelectedIndex, offsetInClip)
                if (updated.size > clips.size) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onClipsChanged(updated, true)
                }
            },
            onToggleFlash = {
                onClipsChanged(
                    StudioTimelineCore.toggleFlashOverride(clips, safeSelectedIndex, selectedVfxPreset),
                    true
                )
            },
            onToggleKenBurns = {
                onClipsChanged(StudioTimelineCore.toggleKenBurnsOverride(clips, safeSelectedIndex), true)
            }
        )
    }

    Spacer(modifier = Modifier.height(20.dp))

    // 5. Riepilogo Output + Footer BEAT-SNAP & ESPORTA REEL
    OutputSpecsSummaryCard(
        specs = outputSpecs,
        modifier = Modifier.fillMaxWidth()
    )

    Spacer(modifier = Modifier.height(12.dp))

    if (isGenerating) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = SurfaceContainerHigh,
            border = BorderStroke(1.dp, FlameOrange.copy(alpha = 0.5f))
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = FlameOrange,
                    trackColor = SurfaceContainerHighest
                )
                Spacer(modifier = Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        color = FlameOrange,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = generationStatus,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = Color.White
                    )
                }
            }
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier
                    .height(58.dp)
                    .clickable {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onToggleBeatSnap()
                    },
                shape = RoundedCornerShape(20.dp),
                color = SurfaceContainerHigh,
                border = BorderStroke(
                    1.dp,
                    if (beatSnapEnabled) FlameOrange.copy(alpha = 0.7f) else OutlineVariantColor
                )
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    HardwareLed(isOn = beatSnapEnabled)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (beatSnapEnabled) "BEAT-SNAP\nON" else "BEAT-SNAP\nOFF",
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = FontWeight.Black,
                            lineHeight = 13.sp
                        ),
                        color = if (beatSnapEnabled) Color.White else TextMuted
                    )
                }
            }

            Button(
                onClick = {
                    isPlaying = false
                    onExportReel()
                },
                shape = RoundedCornerShape(29.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = FlameOrange,
                    contentColor = Color.White
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(58.dp)
            ) {
                Text(
                    text = "ESPORTA REEL",
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.5.sp
                    )
                )
            }
        }
    }

    if (savedVideoUri != null && !isGenerating) {
        Spacer(modifier = Modifier.height(16.dp))
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenSavedVideo(savedVideoUri) },
            shape = RoundedCornerShape(24.dp),
            color = PrimaryContainerColor,
            border = BorderStroke(1.5.dp, FlameOrange)
        ) {
            Row(
                modifier = Modifier.padding(18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Text(
                    text = "▶  REEL ESPORTATO! TOCCA PER GUARDARLO",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.8.sp
                    ),
                    color = Color.White
                )
            }
        }
    } else if (generationStatus.isNotEmpty() && !isGenerating && generationStatus.startsWith("ERRORE")) {
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = generationStatus,
            color = Color(0xFFFF5252),
            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }

    Spacer(modifier = Modifier.height(28.dp))
}

@OptIn(UnstableApi::class)
@Composable
private fun StudioLiveMonitorCard(
    videoUris: List<Uri>,
    clips: List<EditClipPlan>,
    positions: List<StudioClipPosition>,
    totalDurationMs: Long,
    audioSession: AndroidAudioSession?,
    musicVolume: Float,
    outputOrientation: OutputOrientation,
    colorPreset: ColorPreset,
    vfxPreset: VfxPreset,
    playheadMs: Long,
    isPlaying: Boolean,
    isGenerating: Boolean,
    canUndo: Boolean,
    onPlayheadUpdated: (Long, Int) -> Unit,
    onTogglePlay: () -> Unit,
    onPrevClip: () -> Unit,
    onNextClip: () -> Unit,
    onUndo: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val videoPlayer = remember(context) {
        val videoLoadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(1500, 4000, 250, 500)
            .setBackBuffer(0, false)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        ExoPlayer.Builder(context)
            .setLoadControl(videoLoadControl)
            .build()
    }
    val musicPlayer = remember(context) {
        val audioLoadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(1500, 4000, 250, 500)
            .setBackBuffer(0, false)
            .build()
        ExoPlayer.Builder(context)
            .setLoadControl(audioLoadControl)
            .build()
    }
    var textureViewRef by remember { mutableStateOf<TextureView?>(null) }
    val surfaceHolderRef = remember { arrayOfNulls<Surface>(1) }
    val cropMatrix = remember { Matrix() }
    var videoSize by remember { mutableStateOf(VideoSize.UNKNOWN) }

    val structureSignature = remember(clips, videoUris) {
        clips.map { Triple(it.videoIndex, it.startTimeMs, it.endTimeMs) } to videoUris.size
    }

    // Ricostruisce la playlist video con debounce 110ms e rilascia i codec durante export/analisi AI
    LaunchedEffect(structureSignature, isGenerating) {
        if (isGenerating) {
            videoPlayer.playWhenReady = false
            videoPlayer.stop()
            videoPlayer.clearMediaItems()
            return@LaunchedEffect
        }
        if (videoPlayer.mediaItemCount > 0) {
            delay(110L)
        }
        val mediaItems = clips.mapNotNull { clip ->
            val uri = videoUris.getOrNull(clip.videoIndex) ?: return@mapNotNull null
            MediaItem.Builder()
                .setUri(uri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(clip.startTimeMs)
                        .setEndPositionMs(clip.endTimeMs)
                        .build()
                )
                .build()
        }
        videoPlayer.setMediaItems(mediaItems)
        videoPlayer.prepare()
    }

    // Aggiorna la traccia musicale di anteprima (rilasciata durante export/analisi AI)
    LaunchedEffect(audioSession?.audioSource?.resId, audioSession?.audioSource?.startOffsetMs, totalDurationMs, isGenerating) {
        if (isGenerating) {
            musicPlayer.playWhenReady = false
            musicPlayer.stop()
            musicPlayer.clearMediaItems()
            return@LaunchedEffect
        }
        val source = audioSession?.audioSource
        if (source != null && totalDurationMs > 0L) {
            val audioUri = Uri.parse("android.resource://${context.packageName}/${source.resId}")
            val startMs = source.startOffsetMs
            val durMs = totalDurationMs.coerceAtMost(60_000L - startMs).coerceAtLeast(350L)
            val audioItem = MediaItem.Builder()
                .setUri(audioUri)
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs(startMs)
                        .setEndPositionMs(startMs + durMs)
                        .build()
                )
                .build()
            musicPlayer.setMediaItem(audioItem)
            musicPlayer.prepare()
        } else {
            musicPlayer.clearMediaItems()
        }
    }

    // Volume musica live
    LaunchedEffect(musicVolume) {
        musicPlayer.volume = musicVolume.coerceIn(0f, 1f)
    }

    // Listener video size, errori codec & fine riproduzione
    DisposableEffect(videoPlayer, musicPlayer) {
        val listener = object : Player.Listener {
            override fun onVideoSizeChanged(newSize: VideoSize) {
                videoSize = newSize
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && isPlaying) {
                    onTogglePlay()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                android.util.Log.w("StudioLiveMonitor", "ExoPlayer preview error: ${error.message}")
                if (isPlaying) {
                    onTogglePlay()
                }
            }
        }
        videoPlayer.addListener(listener)

        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) {
                videoPlayer.playWhenReady = false
                musicPlayer.playWhenReady = false
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            videoPlayer.removeListener(listener)
            videoPlayer.setVideoSurface(null)
            surfaceHolderRef[0]?.release()
            surfaceHolderRef[0] = null
            videoPlayer.release()
            musicPlayer.release()
        }
    }

    // Applica center-crop alla TextureView quando cambiano le dimensioni del video o orientamento
    LaunchedEffect(videoSize, textureViewRef, outputOrientation) {
        val tv = textureViewRef ?: return@LaunchedEffect
        val vw = videoSize.width.toFloat()
        val vh = videoSize.height.toFloat()
        val viewW = tv.width.toFloat()
        val viewH = tv.height.toFloat()
        if (vw > 0f && vh > 0f && viewW > 0f && viewH > 0f) {
            val scaleX = viewW / vw
            val scaleY = viewH / vh
            val maxScale = max(scaleX, scaleY)
            val finalScaleX = (maxScale * vw) / viewW
            val finalScaleY = (maxScale * vh) / viewH
            cropMatrix.reset()
            cropMatrix.setScale(finalScaleX, finalScaleY, viewW / 2f, viewH / 2f)
            tv.setTransform(cropMatrix)
        }
    }

    // Sincronizzazione seek quando in pausa
    LaunchedEffect(playheadMs, isPlaying, positions, isGenerating) {
        if (!isGenerating && !isPlaying && positions.isNotEmpty()) {
            val targetPos = StudioTimelineCore.findClipAtTimelineMs(positions, playheadMs) ?: return@LaunchedEffect
            val clipSpeed = targetPos.clip.speed.toFloat().coerceIn(0.25f, 4f)
            val offsetInTimeline = (playheadMs - targetPos.timelineStartMs).coerceAtLeast(0L)
            val offsetInClipMedia = (offsetInTimeline * clipSpeed).roundToLong()
                .coerceIn(0L, (targetPos.clip.endTimeMs - targetPos.clip.startTimeMs).coerceAtLeast(0L))

            videoPlayer.playWhenReady = false
            musicPlayer.playWhenReady = false
            videoPlayer.setPlaybackParameters(PlaybackParameters(clipSpeed))
            videoPlayer.volume = targetPos.clip.audioVolume.coerceIn(0f, 1f)
            if (targetPos.index < videoPlayer.mediaItemCount) {
                videoPlayer.seekTo(targetPos.index, offsetInClipMedia)
            }
            if (musicPlayer.mediaItemCount > 0) {
                musicPlayer.seekTo(playheadMs.coerceIn(0L, totalDurationMs))
            }
        }
    }

    // Loop di play sincronizzato a ~30fps per aggiornare playhead, speed e audio per-clip
    LaunchedEffect(isPlaying, positions) {
        if (isPlaying && positions.isNotEmpty()) {
            val startTarget = StudioTimelineCore.findClipAtTimelineMs(positions, playheadMs) ?: positions.first()
            val startSpeed = startTarget.clip.speed.toFloat().coerceIn(0.25f, 4f)
            val offsetInTl = (playheadMs - startTarget.timelineStartMs).coerceAtLeast(0L)
            val offsetMedia = (offsetInTl * startSpeed).roundToLong()
            if (startTarget.index < videoPlayer.mediaItemCount) {
                videoPlayer.seekTo(startTarget.index, offsetMedia)
            }
            if (musicPlayer.mediaItemCount > 0) {
                musicPlayer.seekTo(playheadMs.coerceIn(0L, totalDurationMs))
            }
            videoPlayer.setPlaybackParameters(PlaybackParameters(startSpeed))
            videoPlayer.volume = startTarget.clip.audioVolume.coerceIn(0f, 1f)
            videoPlayer.playWhenReady = true
            musicPlayer.playWhenReady = true

            while (isPlaying) {
                val curIdx = videoPlayer.currentMediaItemIndex.coerceIn(0, positions.lastIndex)
                val pos = positions[curIdx]
                val clipSpeed = pos.clip.speed.toFloat().coerceIn(0.25f, 4f)
                videoPlayer.setPlaybackParameters(PlaybackParameters(clipSpeed))
                videoPlayer.volume = pos.clip.audioVolume.coerceIn(0f, 1f)

                val inMediaPos = videoPlayer.currentPosition.coerceAtLeast(0L)
                val timelinePos = (pos.timelineStartMs + (inMediaPos / clipSpeed).roundToLong())
                    .coerceIn(0L, totalDurationMs)
                onPlayheadUpdated(timelinePos, curIdx)
                delay(33L)
            }
        } else {
            videoPlayer.playWhenReady = false
            musicPlayer.playWhenReady = false
        }
    }

    val currentPosInfo = remember(positions, playheadMs) {
        StudioTimelineCore.findClipAtTimelineMs(positions, playheadMs)
    }
    val currentClip = currentPosInfo?.clip
    val relativeInClipMs = currentPosInfo?.let { (playheadMs - it.timelineStartMs).coerceAtLeast(0L) } ?: 0L
    val clipProgress = currentPosInfo?.let {
        if (it.timelineDurationMs > 0L) (relativeInClipMs.toFloat() / it.timelineDurationMs.toFloat()).coerceIn(0f, 1f) else 0f
    } ?: 0f

    val kenBurnsScale = if (currentClip != null && StudioTimelineCore.isKenBurnsEffective(currentClip)) {
        1.0f + 0.12f * clipProgress
    } else {
        1.0f
    }
    val flashAlpha = if (currentClip != null &&
        StudioTimelineCore.isFlashEffective(currentClip, vfxPreset) &&
        relativeInClipMs < 130L
    ) {
        (1f - (relativeInClipMs / 130f)).coerceIn(0f, 1f) * 0.72f
    } else {
        0f
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = SurfaceContainerLow,
        border = BorderStroke(1.dp, OutlineVariantColor),
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Cornice schermo monitor
            val aspectRatio = if (outputOrientation == OutputOrientation.PORTRAIT) 9f / 16f else 16f / 9f
            val monitorHeight = if (outputOrientation == OutputOrientation.PORTRAIT) 250.dp else 185.dp

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(monitorHeight)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color.Black)
                    .border(1.dp, OutlineVariantColor, RoundedCornerShape(18.dp)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(aspectRatio)
                        .clip(RoundedCornerShape(6.dp))
                        .graphicsLayer {
                            scaleX = kenBurnsScale
                            scaleY = kenBurnsScale
                        }
                ) {
                    AndroidView(
                        factory = { ctx ->
                            TextureView(ctx).apply {
                                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                                    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
                                        surfaceHolderRef[0]?.release()
                                        val s = Surface(surface)
                                        surfaceHolderRef[0] = s
                                        videoPlayer.setVideoSurface(s)
                                    }

                                    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) = Unit

                                    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
                                        videoPlayer.setVideoSurface(null)
                                        surfaceHolderRef[0]?.release()
                                        surfaceHolderRef[0] = null
                                        return true
                                    }

                                    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit
                                }
                                textureViewRef = this
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    if (flashAlpha > 0.01f) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.White.copy(alpha = flashAlpha))
                        )
                    }
                }

                // Badge discreto preset Color / VFX attivi nell'angolo
                if (colorPreset != ColorPreset.NONE || (vfxPreset != VfxPreset.NONE && vfxPreset != VfxPreset.FLASH)) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp),
                        shape = RoundedCornerShape(8.dp),
                        color = Color.Black.copy(alpha = 0.7f),
                        border = BorderStroke(1.dp, FlameOrange.copy(alpha = 0.5f))
                    ) {
                        val badgeTxt = listOfNotNull(
                            colorPreset.takeIf { it != ColorPreset.NONE }?.title,
                            vfxPreset.takeIf { it != VfxPreset.NONE && it != VfxPreset.FLASH }?.title
                        ).joinToString(" • ")
                        Text(
                            text = badgeTxt.uppercase(),
                            style = TabularNumberStyle.copy(fontSize = 9.sp, color = WarmAmber),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Barra inferiore monitor: Timecode LED Ambra + Tasti Tape-Deck
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFF100E0C),
                    border = BorderStroke(1.dp, OutlineVariantColor)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)) {
                        Text(
                            text = "${formatTimecode(playheadMs)} / ${formatTimecode(totalDurationMs)}",
                            style = TabularNumberStyle.copy(
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Black,
                                color = WarmAmber
                            )
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(FlameOrange)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = currentClip?.section ?: "STUDIO",
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = TextSecondary
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TapeDeckKey(label = "|◀", onClick = onPrevClip)
                    TapeDeckKey(
                        label = if (isPlaying) "❚❚" else "▶",
                        isAccent = isPlaying,
                        onClick = onTogglePlay
                    )
                    TapeDeckKey(label = "▶|", onClick = onNextClip)
                    TapeDeckKey(label = "↺", enabled = canUndo, onClick = onUndo)
                }
            }
        }
    }
}

@Composable
private fun TapeDeckKey(
    label: String,
    isAccent: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .size(width = 40.dp, height = 38.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (isAccent) FlameOrange else SurfaceContainerHigh,
        border = BorderStroke(
            1.dp,
            if (isAccent) FlameOrange else OutlineVariantColor
        )
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                color = when {
                    !enabled -> TextMuted.copy(alpha = 0.4f)
                    isAccent -> Color.White
                    else -> TextPrimary
                },
                fontWeight = FontWeight.Black,
                fontSize = 13.sp
            )
        }
    }
}

/**
 * Card Hardware TIMELINE • BEAT-SNAP (fedele al Render 2).
 */
@Composable
private fun StudioTimelineCard(
    videoUris: List<Uri>,
    clips: List<EditClipPlan>,
    positions: List<StudioClipPosition>,
    selectedClipIndex: Int,
    sourceDurationMs: Long,
    totalDurationMs: Long,
    playheadMs: Long,
    beatSnapEnabled: Boolean,
    bpm: Int,
    beatTimestampsMs: List<Long>,
    energyBuckets: FloatArray,
    onSelectClip: (Int) -> Unit,
    onScrubTimeline: (Long) -> Unit,
    onGestureStart: () -> Unit,
    onSlipClip: (Long, Boolean) -> Unit,
    onTrimClipEnd: (Long) -> Unit,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
    onAddClip: () -> Unit,
    onDeleteClip: () -> Unit
) {
    val activeClip = clips.getOrNull(selectedClipIndex)
    val activePos = positions.getOrNull(selectedClipIndex)
    val listState = rememberLazyListState()
    val thumbOverlayBrush = remember {
        Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)))
    }

    LaunchedEffect(selectedClipIndex) {
        if (selectedClipIndex in clips.indices) {
            listState.animateScrollToItem(selectedClipIndex)
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = SurfaceContainerLow,
        border = BorderStroke(1.dp, OutlineVariantColor),
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            // Testata Hardware con viti, display digitale e LED MAGNET
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HardwareScrew()
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "TIMELINE • BEAT-SNAP",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Black),
                        color = TextPrimary,
                        letterSpacing = 0.8.sp
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFF100E0C),
                        border = BorderStroke(1.dp, OutlineVariantColor)
                    ) {
                        Text(
                            text = String.format(Locale.US, "%.2f s • %d BPM", totalDurationMs / 1000f, bpm),
                            style = TabularNumberStyle.copy(fontSize = 11.sp, color = WarmAmber),
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        HardwareLed(isOn = beatSnapEnabled)
                        Text(
                            text = "MAGNET",
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextMuted
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Cursore SLIP FINESTRA (scorrimento porzione sorgente a durata invariata)
            if (activeClip != null) {
                val slipFrac = StudioTimelineCore.slipFraction(activeClip, sourceDurationMs)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "SLIP FINESTRA",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = TextSecondary
                    )
                    Text(
                        text = String.format(
                            Locale.US,
                            "%.1fs – %.1fs / %.1fs",
                            activeClip.startTimeMs / 1000f,
                            activeClip.endTimeMs / 1000f,
                            sourceDurationMs / 1000f
                        ),
                        style = TabularNumberStyle.copy(fontSize = 11.sp, color = FlameOrange)
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SmallStepArrow("◀") {
                        onSlipClip(activeClip.startTimeMs - 100L, true)
                    }
                    SlipWindowSlider(
                        fraction = slipFrac,
                        enabled = sourceDurationMs > (activeClip.endTimeMs - activeClip.startTimeMs + 50L),
                        onGestureStart = onGestureStart,
                        onFractionChange = { newFrac ->
                            val newStart = StudioTimelineCore.startTimeFromSlipFraction(
                                clip = activeClip,
                                sourceVideoDurationMs = sourceDurationMs,
                                fraction = newFrac
                            )
                            onSlipClip(newStart, false)
                        },
                        modifier = Modifier.weight(1f)
                    )
                    SmallStepArrow("▶") {
                        onSlipClip(activeClip.startTimeMs + 100L, true)
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
            }

            // Pista Filmstrip con maniglioni Trim metallici 3D sulla clip selezionata
            LazyRow(
                state = listState,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF100E0C))
                    .border(1.dp, OutlineVariantColor, RoundedCornerShape(16.dp))
                    .padding(10.dp)
            ) {
                itemsIndexed(positions) { index, pos ->
                    val isSelected = index == selectedClipIndex
                    val clip = pos.clip
                    val uri = videoUris.getOrNull(clip.videoIndex)
                    val midSourceMs = (clip.startTimeMs + clip.endTimeMs) / 2L
                    val thumb = rememberClipThumbnail(uri = uri, timeMs = midSourceMs)
                    val widthDp = ((pos.timelineDurationMs / 1000f) * 76f).coerceIn(72f, 165f).dp

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isSelected) {
                            KnurledTrimHandle()
                        }

                        Box(
                            modifier = Modifier
                                .width(widthDp)
                                .height(68.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(SurfaceContainer)
                                .border(
                                    width = if (isSelected) 2.dp else 1.dp,
                                    color = if (isSelected) FlameOrange else OutlineVariantColor,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .clickable { onSelectClip(index) }
                        ) {
                            if (thumb != null) {
                                Image(
                                    bitmap = thumb,
                                    contentDescription = "Clip ${index + 1}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(thumbOverlayBrush)
                            )
                            Text(
                                text = String.format(Locale.US, "CLIP %02d", index + 1),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Black
                                ),
                                color = if (isSelected) FlameOrange else Color.White,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            )
                            Text(
                                text = String.format(Locale.US, "%.2fs", pos.timelineDurationMs / 1000f),
                                style = TabularNumberStyle.copy(fontSize = 10.sp, color = Color.White),
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            )
                        }

                        if (isSelected) {
                            TrimRightHandle(
                                currentDurationMs = pos.timelineDurationMs,
                                onGestureStart = onGestureStart,
                                onDragDeltaMs = { deltaMs ->
                                    onTrimClipEnd(pos.timelineDurationMs + deltaMs)
                                }
                            )
                        }
                    }
                }
            }

            // Controlli rapidi ordine / aggiungi / rimuovi clip
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                MiniRackAction(
                    text = "◀ SPOSTA",
                    enabled = selectedClipIndex > 0,
                    modifier = Modifier.weight(1f),
                    onClick = onMoveLeft
                )
                MiniRackAction(
                    text = "SPOSTA ▶",
                    enabled = selectedClipIndex < clips.lastIndex,
                    modifier = Modifier.weight(1f),
                    onClick = onMoveRight
                )
                MiniRackAction(
                    text = "+ AGGIUNGI",
                    enabled = true,
                    modifier = Modifier.weight(1f),
                    onClick = onAddClip
                )
                MiniRackAction(
                    text = "✕ RIMUOVI",
                    enabled = clips.size > 1,
                    modifier = Modifier.weight(1f),
                    onClick = onDeleteClip
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Finestra retroilluminata ambra WAVEFORM & BEAT GRID (Render 2)
            AmberWaveformWindow(
                totalDurationMs = totalDurationMs,
                playheadMs = playheadMs,
                beatTimestampsMs = beatTimestampsMs,
                energyBuckets = energyBuckets,
                onScrub = onScrubTimeline
            )
        }
    }
}

@Composable
private fun KnurledTrimHandle() {
    val handleBrush = remember {
        Brush.horizontalGradient(
            listOf(Color(0xFF3E3C3A), Color(0xFF1F1D1B), Color(0xFF3E3C3A))
        )
    }
    Box(
        modifier = Modifier
            .width(12.dp)
            .height(74.dp)
            .shadow(4.dp, RoundedCornerShape(4.dp))
            .background(handleBrush, RoundedCornerShape(4.dp))
            .border(1.dp, Color.Black, RoundedCornerShape(4.dp)),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(3.dp)
                .height(48.dp)
                .background(FlameOrange, RoundedCornerShape(1.5.dp))
        )
    }
}

@Composable
private fun TrimRightHandle(
    currentDurationMs: Long,
    onGestureStart: () -> Unit = {},
    onDragDeltaMs: (Long) -> Unit
) {
    val density = LocalDensity.current
    val handleBrush = remember {
        Brush.horizontalGradient(
            listOf(Color(0xFF3E3C3A), Color(0xFF1F1D1B), Color(0xFF3E3C3A))
        )
    }
    var accumulatedPx by remember { mutableFloatStateOf(0f) }
    val pxPer100Ms = remember(density) { with(density) { 10.dp.toPx() } }

    Box(
        modifier = Modifier
            .width(16.dp)
            .height(74.dp)
            .shadow(4.dp, RoundedCornerShape(4.dp))
            .background(handleBrush, RoundedCornerShape(4.dp))
            .border(1.dp, Color.Black, RoundedCornerShape(4.dp))
            .pointerInput(currentDurationMs) {
                detectDragGestures(
                    onDragStart = {
                        accumulatedPx = 0f
                        onGestureStart()
                    },
                    onDragEnd = { accumulatedPx = 0f },
                    onDragCancel = { accumulatedPx = 0f }
                ) { change, dragAmount ->
                    change.consume()
                    accumulatedPx += dragAmount.x
                    if (abs(accumulatedPx) >= pxPer100Ms) {
                        val steps = (accumulatedPx / pxPer100Ms).toInt()
                        accumulatedPx -= steps * pxPer100Ms
                        onDragDeltaMs(steps * 100L)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(3.5.dp)
                .height(50.dp)
                .background(FlameOrange, RoundedCornerShape(1.5.dp))
        )
    }
}

@Composable
private fun SlipWindowSlider(
    fraction: Float,
    enabled: Boolean,
    onGestureStart: () -> Unit = {},
    onFractionChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val slotBrush = remember {
        Brush.verticalGradient(listOf(Color(0xFF050505), Color(0xFF191715), Color(0xFF050505)))
    }
    val capBrush = remember {
        Brush.horizontalGradient(listOf(Color(0xFF423F3C), Color(0xFF1D1B19), Color(0xFF423F3C)))
    }

    BoxWithConstraints(
        modifier = modifier
            .height(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(slotBrush)
            .border(1.dp, OutlineVariantColor, RoundedCornerShape(8.dp))
    ) {
        val widthPx = constraints.maxWidth.toFloat()
        val thumbW = 28.dp
        val thumbPx = with(density) { thumbW.toPx() }
        val usable = (widthPx - thumbPx).coerceAtLeast(1f)
        val offsetPx = (fraction.coerceIn(0f, 1f) * usable)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .align(Alignment.Center)
                .background(FlameOrange.copy(alpha = if (enabled) 0.45f else 0.15f))
        )

        Box(
            modifier = Modifier
                .offset { IntOffset(offsetPx.roundToInt(), 0) }
                .align(Alignment.CenterStart)
                .width(thumbW)
                .height(24.dp)
                .background(capBrush, RoundedCornerShape(5.dp))
                .border(1.dp, Color.Black, RoundedCornerShape(5.dp)),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .width(3.dp)
                    .height(14.dp)
                    .background(if (enabled) FlameOrange else TextMuted, RoundedCornerShape(1.dp))
            )
        }

        if (enabled) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                onGestureStart()
                                val f = ((offset.x - thumbPx / 2f) / usable).coerceIn(0f, 1f)
                                onFractionChange(f)
                            }
                        ) { change, _ ->
                            change.consume()
                            val f = ((change.position.x - thumbPx / 2f) / usable).coerceIn(0f, 1f)
                            onFractionChange(f)
                        }
                    }
            )
        }
    }
}

@Composable
private fun AmberWaveformWindow(
    totalDurationMs: Long,
    playheadMs: Long,
    beatTimestampsMs: List<Long>,
    energyBuckets: FloatArray,
    onScrub: (Long) -> Unit
) {
    val density = LocalDensity.current

    // Pre-allocazione di tutti i Brush/Stroke fuori dal Canvas (zero allocazioni)
    val amberGlassBrush = remember {
        Brush.radialGradient(
            colors = listOf(
                Color(0xFFF39624),
                Color(0xFFD37311),
                Color(0xFF853D04),
                Color(0xFF261000)
            ),
            radius = 900f
        )
    }
    val waveColor = remember { Color(0xFF1E1306) }
    val beatColor = remember { Color(0xFF422204).copy(alpha = 0.55f) }
    val playheadColor = remember { FlameOrange }
    val tickColor = remember { Color(0xFF2A1604) }
    val beatStrokePx = remember(density) { with(density) { 1.dp.toPx() } }
    val playheadStrokePx = remember(density) { with(density) { 2.5.dp.toPx() } }

    Column {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(82.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(amberGlassBrush)
                .border(2.dp, Color(0xFF0A0908), RoundedCornerShape(14.dp))
                .pointerInput(totalDurationMs) {
                    detectTapGestures { offset ->
                        if (totalDurationMs > 0L && size.width > 0) {
                            val frac = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                            onScrub((totalDurationMs * frac).roundToLong())
                        }
                    }
                }
                .pointerInput(totalDurationMs) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        if (totalDurationMs > 0L && size.width > 0) {
                            val frac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                            onScrub((totalDurationMs * frac).roundToLong())
                        }
                    }
                }
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                val midY = h / 2f

                // Tacche millimetriche superiori e inferiori
                val totalTicks = 36
                for (i in 1 until totalTicks) {
                    val x = (i.toFloat() / totalTicks) * w
                    val len = if (i % 4 == 0) 8f else 4f
                    drawLine(tickColor, Offset(x, 0f), Offset(x, len), strokeWidth = 1.5f)
                    drawLine(tickColor, Offset(x, h - len), Offset(x, h), strokeWidth = 1.5f)
                }

                // Linee verticali sui beat musicali
                if (totalDurationMs > 0L) {
                    for (beatMs in beatTimestampsMs) {
                        if (beatMs in 0L..totalDurationMs) {
                            val bx = (beatMs.toFloat() / totalDurationMs.toFloat()) * w
                            drawLine(
                                color = beatColor,
                                start = Offset(bx, 10f),
                                end = Offset(bx, h - 10f),
                                strokeWidth = beatStrokePx
                            )
                        }
                    }
                }

                // Forma d'onda simmetrica basata su energyBuckets (o pattern deterministico di fallback)
                val bars = 64
                val barW = (w / bars) * 0.62f
                for (i in 0 until bars) {
                    val frac = i.toFloat() / bars.toFloat()
                    val energy = if (energyBuckets.isNotEmpty()) {
                        val idx = (frac * (energyBuckets.size - 1)).toInt().coerceIn(0, energyBuckets.lastIndex)
                        energyBuckets[idx].coerceIn(0.15f, 1f)
                    } else {
                        0.35f + 0.45f * abs(sin(i * 0.45f))
                    }
                    val amp = (h * 0.38f) * energy
                    val x = (i + 0.5f) * (w / bars) - barW / 2f
                    drawRoundRect(
                        color = waveColor,
                        topLeft = Offset(x, midY - amp),
                        size = Size(barW, amp * 2f),
                        cornerRadius = CornerRadius(2f, 2f)
                    )
                }

                // Playhead verticale arancione
                val playFrac = if (totalDurationMs > 0L) (playheadMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f) else 0f
                val px = playFrac * w
                drawLine(
                    color = playheadColor,
                    start = Offset(px, 0f),
                    end = Offset(px, h),
                    strokeWidth = playheadStrokePx
                )
                drawCircle(
                    color = playheadColor,
                    radius = 5f,
                    center = Offset(px, 6f)
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("INTRO", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = TextMuted)
            Text("DROP", fontSize = 9.sp, fontWeight = FontWeight.Black, color = FlameOrange)
            Text("BEAT GRID", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = TextMuted)
        }
    }
}

/**
 * Card Hardware RACK CLIP SELEZIONATA (fedele al Render 3).
 */
@Composable
private fun StudioClipRackCard(
    clip: EditClipPlan,
    clipNumber: Int,
    globalVfxPreset: VfxPreset,
    musicVolume: Float,
    hasSourceAudio: Boolean,
    onGestureStart: () -> Unit,
    onSpeedChange: (Double) -> Unit,
    onClipAudioChange: (Float) -> Unit,
    onCycleMusicVolume: () -> Unit,
    onReplace: () -> Unit,
    onSplit: () -> Unit,
    onToggleFlash: () -> Unit,
    onToggleKenBurns: () -> Unit
) {
    val flashOn = StudioTimelineCore.isFlashEffective(clip, globalVfxPreset)
    val kenBurnsOn = StudioTimelineCore.isKenBurnsEffective(clip)

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        color = SurfaceContainerLow,
        border = BorderStroke(1.dp, OutlineVariantColor),
        tonalElevation = 1.dp
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HardwareScrew()
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "RACK CLIP SELEZIONATA",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Black),
                        color = TextPrimary,
                        letterSpacing = 0.8.sp
                    )
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = FlameOrange
                ) {
                    Text(
                        text = String.format(Locale.US, "CLIP %02d", clipNumber),
                        style = TabularNumberStyle.copy(
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Black,
                            color = Color.White
                        ),
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Sezione 1: Fader Velocità 0.5x .. 2.0x
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "VELOCITÀ",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextSecondary
                )
                Text(
                    text = String.format(Locale.US, "%.2fx", clip.speed),
                    style = TabularNumberStyle.copy(fontSize = 12.sp, color = FlameOrange)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            SpeedHardwareFader(
                speed = clip.speed,
                onGestureStart = onGestureStart,
                onSpeedChange = onSpeedChange
            )

            Spacer(modifier = Modifier.height(16.dp))

            // Sezione 2: Potenziometro Rotativo AUDIO CLIP + Display MUSICA
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f)
                ) {
                    RotaryAudioKnob(
                        value = if (hasSourceAudio) clip.audioVolume else 0f,
                        enabled = hasSourceAudio,
                        onGestureStart = onGestureStart,
                        onValueChange = onClipAudioChange
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = if (hasSourceAudio) {
                            "AUDIO CLIP ${(clip.audioVolume * 100f).roundToInt()}%"
                        } else {
                            "CLIP SENZA AUDIO"
                        },
                        style = TabularNumberStyle.copy(
                            fontSize = 11.sp,
                            color = if (hasSourceAudio && clip.audioVolume > 0.01f) FlameOrange else TextSecondary
                        )
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onCycleMusicVolume() },
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF100E0C),
                    border = BorderStroke(1.dp, OutlineVariantColor)
                ) {
                    Column(
                        modifier = Modifier.padding(vertical = 14.dp, horizontal = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = "MUSICA",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextMuted
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "${(musicVolume * 100f).roundToInt()}%",
                            style = TabularNumberStyle.copy(
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Black,
                                color = WarmAmber
                            )
                        )
                        Text(
                            text = "TOCCA PER VARIARE",
                            fontSize = 8.sp,
                            color = TextMuted
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Sezione 3: Pulsantiera 2x2 stile Campionatore Hardware con micro-LED
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                RackTactilePad(
                    label = "SOSTITUISCI",
                    ledOn = false,
                    modifier = Modifier.weight(1f),
                    onClick = onReplace
                )
                RackTactilePad(
                    label = "DIVIDI",
                    ledOn = false,
                    modifier = Modifier.weight(1f),
                    onClick = onSplit
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                RackTactilePad(
                    label = "FLASH DROP",
                    ledOn = flashOn,
                    modifier = Modifier.weight(1f),
                    onClick = onToggleFlash
                )
                RackTactilePad(
                    label = "KEN BURNS",
                    ledOn = kenBurnsOn,
                    modifier = Modifier.weight(1f),
                    onClick = onToggleKenBurns
                )
            }
        }
    }
}

@Composable
private fun SpeedHardwareFader(
    speed: Double,
    onGestureStart: () -> Unit = {},
    onSpeedChange: (Double) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    var lastHapticSpeed by remember { mutableDoubleStateOf(speed) }

    val faderCapBrush = remember {
        Brush.horizontalGradient(
            listOf(Color(0xFF3E3C3A), Color(0xFF181716), Color(0xFF3A3836))
        )
    }
    val slotBrush = remember {
        Brush.verticalGradient(listOf(Color(0xFF040404), Color(0xFF141312), Color(0xFF060606)))
    }
    val activeTickColor = remember { FlameOrange }
    val inactiveTickColor = remember { Color(0xFF55504B) }

    Column {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
        ) {
            val widthPx = constraints.maxWidth.toFloat()
            val thumbW = 34.dp
            val thumbPx = with(density) { thumbW.toPx() }
            val usable = (widthPx - thumbPx).coerceAtLeast(1f)
            val frac = ((speed - StudioTimelineCore.MIN_SPEED) / (StudioTimelineCore.MAX_SPEED - StudioTimelineCore.MIN_SPEED))
                .toFloat()
                .coerceIn(0f, 1f)
            val thumbOffset = frac * usable

            Canvas(modifier = Modifier.fillMaxSize()) {
                val steps = 12
                for (i in 0..steps) {
                    val tFrac = i.toFloat() / steps.toFloat()
                    val x = (thumbPx / 2f) + tFrac * usable
                    val isMajor = i % 4 == 0
                    drawLine(
                        color = if (tFrac <= frac + 0.01f) activeTickColor else inactiveTickColor,
                        start = Offset(x, size.height - if (isMajor) 10f else 6f),
                        end = Offset(x, size.height),
                        strokeWidth = if (isMajor) 2.5f else 1.5f
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(3.dp))
                    .background(slotBrush)
                    .border(1.dp, OutlineVariantColor, RoundedCornerShape(3.dp))
            )

            Box(
                modifier = Modifier
                    .offset { IntOffset(thumbOffset.roundToInt(), 0) }
                    .align(Alignment.CenterStart)
                    .width(thumbW)
                    .height(38.dp)
                    .shadow(6.dp, RoundedCornerShape(4.dp))
                    .background(faderCapBrush, RoundedCornerShape(4.dp))
                    .border(1.dp, Color.Black, RoundedCornerShape(4.dp)),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .width(3.5.dp)
                        .height(26.dp)
                        .background(FlameOrange, RoundedCornerShape(1.dp))
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDragStart = { offset ->
                                onGestureStart()
                                val f = ((offset.x - thumbPx / 2f) / usable).coerceIn(0f, 1f)
                                val raw = StudioTimelineCore.MIN_SPEED +
                                    f * (StudioTimelineCore.MAX_SPEED - StudioTimelineCore.MIN_SPEED)
                                val stepped = ((raw * 10.0).roundToInt() / 10.0)
                                if (stepped != lastHapticSpeed) {
                                    lastHapticSpeed = stepped
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSpeedChange(stepped)
                                }
                            }
                        ) { change, _ ->
                            change.consume()
                            val f = ((change.position.x - thumbPx / 2f) / usable).coerceIn(0f, 1f)
                            val raw = StudioTimelineCore.MIN_SPEED +
                                f * (StudioTimelineCore.MAX_SPEED - StudioTimelineCore.MIN_SPEED)
                            val stepped = ((raw * 10.0).roundToInt() / 10.0)
                            if (stepped != lastHapticSpeed) {
                                lastHapticSpeed = stepped
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSpeedChange(stepped)
                            }
                        }
                    }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            listOf("0.5x", "1.0x", "1.5x", "2.0x").forEach { label ->
                Text(text = label, style = TabularNumberStyle.copy(fontSize = 10.sp, color = TextMuted))
            }
        }
    }
}

@Composable
private fun RotaryAudioKnob(
    value: Float,
    enabled: Boolean,
    onGestureStart: () -> Unit = {},
    onValueChange: (Float) -> Unit
) {
    val haptic = LocalHapticFeedback.current
    var lastIntPct by remember { mutableIntStateOf((value * 100f).roundToInt()) }

    val knobBrush = remember {
        Brush.radialGradient(
            colors = listOf(Color(0xFF3A3734), Color(0xFF1A1917), Color(0xFF0C0B0A))
        )
    }
    val activeArcColor = remember { FlameOrange }
    val inactiveTickColor = remember { Color(0xFF4A4642) }

    Box(
        modifier = Modifier
            .size(92.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectDragGestures(
                    onDragStart = { onGestureStart() }
                ) { change, _ ->
                    change.consume()
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val dx = change.position.x - cx
                    val dy = change.position.y - cy
                    // Mappatura angolare -135° .. +135° (con 0° in alto)
                    val angleDeg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat() + 90f
                    val normalized = when {
                        angleDeg > 180f -> angleDeg - 360f
                        else -> angleDeg
                    }.coerceIn(-135f, 135f)
                    val newVal = ((normalized + 135f) / 270f).coerceIn(0f, 1f)
                    val pct = (newVal * 100f).roundToInt()
                    if (abs(pct - lastIntPct) >= 3) {
                        lastIntPct = pct
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    onValueChange(newVal)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val outerR = size.minDimension / 2f - 4f
            val totalTicks = 20
            for (i in 0..totalTicks) {
                val tFrac = i.toFloat() / totalTicks.toFloat()
                val deg = -225f + tFrac * 270f
                val rad = Math.toRadians(deg.toDouble())
                val p1 = Offset(
                    center.x + (outerR - 7f) * cos(rad).toFloat(),
                    center.y + (outerR - 7f) * sin(rad).toFloat()
                )
                val p2 = Offset(
                    center.x + outerR * cos(rad).toFloat(),
                    center.y + outerR * sin(rad).toFloat()
                )
                drawLine(
                    color = if (enabled && tFrac <= value + 0.01f) activeArcColor else inactiveTickColor,
                    start = p1,
                    end = p2,
                    strokeWidth = 3f,
                    cap = StrokeCap.Round
                )
            }

            // Corpo manopola circolare
            val bodyR = outerR - 12f
            drawCircle(brush = knobBrush, radius = bodyR, center = center)
            drawCircle(color = Color.Black, radius = bodyR, center = center, style = Stroke(width = 2f))

            // Tacca luminosa indicatore
            val valDeg = -225f + value.coerceIn(0f, 1f) * 270f
            val valRad = Math.toRadians(valDeg.toDouble())
            val indStart = Offset(
                center.x + (bodyR * 0.35f) * cos(valRad).toFloat(),
                center.y + (bodyR * 0.35f) * sin(valRad).toFloat()
            )
            val indEnd = Offset(
                center.x + (bodyR - 4f) * cos(valRad).toFloat(),
                center.y + (bodyR - 4f) * sin(valRad).toFloat()
            )
            drawLine(
                color = if (enabled) activeArcColor else TextMuted,
                start = indStart,
                end = indEnd,
                strokeWidth = 4f,
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
private fun RackTactilePad(
    label: String,
    ledOn: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(54.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = SurfaceContainer,
        border = BorderStroke(
            1.dp,
            if (ledOn) FlameOrange.copy(alpha = 0.7f) else OutlineVariantColor
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (ledOn) FlameOrange else Color(0xFF3A3633))
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.6.sp
                ),
                color = if (ledOn) Color.White else TextPrimary,
                modifier = Modifier.align(Alignment.Center)
            )
        }
    }
}

@Composable
private fun MiniRackAction(
    text: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = SurfaceContainer,
        border = BorderStroke(1.dp, OutlineVariantColor)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = text,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                color = if (enabled) TextPrimary else TextMuted.copy(alpha = 0.4f),
                maxLines = 1
            )
        }
    }
}

@Composable
private fun SmallStepArrow(
    symbol: String,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .size(30.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp),
        color = SurfaceContainerHigh,
        border = BorderStroke(1.dp, OutlineVariantColor)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(text = symbol, color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Black)
        }
    }
}

@Composable
private fun HardwareLed(isOn: Boolean) {
    Box(
        modifier = Modifier
            .size(9.dp)
            .clip(CircleShape)
            .background(if (isOn) FlameOrange else Color(0xFF332E2A))
            .border(1.dp, Color.Black, CircleShape)
    )
}

@Composable
private fun HardwareScrew() {
    Box(
        modifier = Modifier
            .size(10.dp)
            .clip(CircleShape)
            .background(Color(0xFF121110))
            .border(1.dp, Color(0xFF3E3A36), CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .width(6.dp)
                .height(1.dp)
                .background(Color(0xFF3E3A36))
        )
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReplaceClipSourceSheet(
    videoUris: List<Uri>,
    metadataList: List<VideoMetadata>,
    currentVideoIndex: Int,
    onSelectVideo: (Int) -> Unit,
    onPickMoreVideos: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = SurfaceContainerLow,
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "SOSTITUISCI CON CLIP SORGENTE",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Black),
                color = Color.White
            )
            Text(
                text = "Scegli quale video caricato inserire in questo taglio senza perdere il sincronismo sui beat.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )

            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 280.dp)
            ) {
                itemsIndexed(videoUris) { idx, uri ->
                    val durMs = metadataList.getOrNull(idx)?.durationMs ?: 4000L
                    val thumb = rememberClipThumbnail(uri = uri, timeMs = durMs / 2L)
                    val isCurrent = idx == currentVideoIndex

                    Box(
                        modifier = Modifier
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(SurfaceContainer)
                            .border(
                                width = if (isCurrent) 2.dp else 1.dp,
                                color = if (isCurrent) FlameOrange else OutlineVariantColor,
                                shape = RoundedCornerShape(14.dp)
                            )
                            .clickable { onSelectVideo(idx) }
                    ) {
                        if (thumb != null) {
                            Image(
                                bitmap = thumb,
                                contentDescription = "Sorgente ${idx + 1}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.25f))
                        )
                        Text(
                            text = String.format(Locale.US, "VID %02d\n%.1fs", idx + 1, durMs / 1000f),
                            style = TabularNumberStyle.copy(fontSize = 10.sp, color = Color.White),
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(6.dp)
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = onPickMoreVideos,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, FlameOrange),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(46.dp)
            ) {
                Text(
                    text = "+ AGGIUNGI ALTRI VIDEO DALLA GALLERIA",
                    color = FlameOrange,
                    fontWeight = FontWeight.Black,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}

private fun formatTimecode(ms: Long): String {
    val safe = ms.coerceAtLeast(0L)
    val totalSec = safe / 1000L
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    val centis = (safe % 1000L) / 10L
    return String.format(Locale.US, "%02d:%02d.%02d", mins, secs, centis)
}
