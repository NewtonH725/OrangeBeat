package com.example.crossreel

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.net.Uri
import android.view.Surface
import android.view.TextureView
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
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
import kotlinx.coroutines.flow.collectLatest
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin

/**
 * Switch hardware continuo a 2 posizioni scavato nella scocca (fedele alla Slide 01).
 */
@Composable
fun StudioModeSwitch(
    isStudioMode: Boolean,
    hasStudioDraft: Boolean,
    onModeChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    HybridPillSwitch(
        isRightSelected = isStudioMode,
        rightHasDraftLed = hasStudioDraft,
        leftLabel = "AUTO",
        rightLabel = "STUDIO DECK",
        onSelectRight = onModeChange,
        modifier = modifier.fillMaxWidth()
    )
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

    // 1. Barra rapida sorgenti & Anteprima AI diretta dentro Studio (Pannello Hardware con viti)
    AnalogRackPanel(
        cornerRadius = 24.dp,
        showScrews = true,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 18.dp)
    ) {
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
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Black),
                    color = TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (audioSession != null) {
                        "${audioSession.spec.id.uppercase()} • ${audioSession.slicePlan.effectiveBpm} BPM • ${selectedOrientation.ratioLabel}"
                    } else {
                        "Genera l'anteprima AI prima di esportare"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            TactileHardwareButton(
                height = 36.dp,
                cornerRadius = 9.dp,
                onClick = {
                    isPlaying = false
                    showStudioTutorial = true
                }
            ) {
                Text(
                    text = "? GUIDA",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Black),
                    color = FlameOrange,
                    modifier = Modifier.padding(horizontal = 10.dp)
                )
            }

            Spacer(modifier = Modifier.width(6.dp))

            TactileHardwareButton(
                height = 36.dp,
                cornerRadius = 9.dp,
                onClick = onPickVideos
            ) {
                Text(
                    text = if (selectedVideos.isEmpty()) "CARICA" else "CLIP (${selectedVideos.size})",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextPrimary,
                    modifier = Modifier.padding(horizontal = 10.dp)
                )
            }
        }

        if (selectedVideos.size >= 2) {
            Spacer(modifier = Modifier.height(10.dp))
            EngravedHardwareDivider()
            Spacer(modifier = Modifier.height(10.dp))

            TactileHardwareButton(
                modifier = Modifier.fillMaxWidth(),
                height = 44.dp,
                cornerRadius = 11.dp,
                enabled = !isGenerating,
                onClick = {
                    isPlaying = false
                    onGenerateAiDraft()
                }
            ) {
                Text(
                    text = if (clips.isEmpty()) {
                        "ANTEPRIMA AI (${selectedDurationSec}s)"
                    } else {
                        "RICALCOLA TAGLI AI (${selectedDurationSec}s)"
                    },
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.8.sp
                    ),
                    color = TextPrimary
                )
            }
        }
    }

    if (clips.isEmpty() || selectedVideos.isEmpty()) {
        Spacer(modifier = Modifier.height(20.dp))
        AnalogRackPanel(
            cornerRadius = 26.dp,
            showScrews = true,
            contentPadding = PaddingValues(28.dp)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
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
                Spacer(modifier = Modifier.height(18.dp))
                TactileHardwareButton(
                    modifier = Modifier.fillMaxWidth(),
                    height = 48.dp,
                    cornerRadius = 16.dp,
                    isAccent = true,
                    onClick = onPickVideos
                ) {
                    Text("SELEZIONA VIDEO", fontWeight = FontWeight.Black, color = Color.White)
                }
                Spacer(modifier = Modifier.height(10.dp))
                TactileHardwareButton(
                    modifier = Modifier.fillMaxWidth(),
                    height = 44.dp,
                    cornerRadius = 14.dp,
                    onClick = { showStudioTutorial = true }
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
        playheadMsProvider = { playheadMs },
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
        positions = positions,
        selectedClipIndex = safeSelectedIndex,
        sourceDurationMs = activeClip?.let { sourceDurationFor(it.videoIndex) } ?: 6000L,
        beatSnapEnabled = beatSnapEnabled,
        onToggleBeatSnap = onToggleBeatSnap,
        onSelectClip = { idx ->
            isPlaying = false
            selectedClipIndex = idx
            playheadMs = positions.getOrNull(idx)?.timelineStartMs ?: 0L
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

    Spacer(modifier = Modifier.height(14.dp))

    // 3b. Card Autonoma WAVEFORM & BEAT GRID (Slide 03 / Img 2)
    AmberWaveformWindow(
        totalDurationMs = totalDurationMs,
        playheadMsProvider = { playheadMs },
        beatTimestampsMs = audioSession?.slicePlan?.beatTimestampsMs ?: emptyList(),
        energyBuckets = audioSession?.slicePlan?.energyBuckets ?: FloatArray(0),
        waveformEnvelope = audioSession?.slicePlan?.waveformEnvelope ?: FloatArray(0),
        dropTimestampsMs = audioSession?.slicePlan?.dropTimestampsMs ?: emptyList(),
        positions = positions,
        isPlaying = isPlaying,
        onScrub = { newMs ->
            isPlaying = false
            playheadMs = newMs.coerceIn(0L, totalDurationMs)
            val atPos = StudioTimelineCore.findClipAtTimelineMs(positions, playheadMs)
            if (atPos != null) {
                selectedClipIndex = atPos.index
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

    // 5. Riepilogo Output Hardware Analogico + Footer BEAT-SNAP & ESPORTA REEL
    StudioOutputSpecsCard(
        specs = outputSpecs,
        modifier = Modifier.fillMaxWidth()
    )

    Spacer(modifier = Modifier.height(12.dp))

    if (isGenerating) {
        GenerationProgressCard(status = generationStatus)
    } else {
        val exportWellShape = remember { RoundedCornerShape(9.dp) }
        RecessedHardwareWell(
            cornerRadius = 12.dp,
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(3.5.dp)
            ) {
                HardwareWellKey(
                    cornerShape = exportWellShape,
                    enabled = !isGenerating,
                    ledState = null,
                    onClick = {
                        isPlaying = false
                        onExportReel()
                    },
                    modifier = Modifier.fillMaxSize()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        HardwareGlowLed(isOn = true, size = 14.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "ESPORTA REEL",
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Black,
                                letterSpacing = 1.5.sp
                            ),
                            color = Color(0xFFF3EFE9)
                        )
                    }
                }
            }
        }
    }

    if (savedVideoUri != null && !isGenerating) {
        Spacer(modifier = Modifier.height(16.dp))
        ExportReadyBanner(
            text = "REEL ESPORTATO! TOCCA PER GUARDARLO",
            showPlayIcon = true,
            onClick = { onOpenSavedVideo(savedVideoUri) }
        )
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
    playheadMsProvider: () -> Long,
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
    val currentPlayheadProvider by rememberUpdatedState(playheadMsProvider)
    val currentIsPlaying by rememberUpdatedState(isPlaying)
    val latestPositions by rememberUpdatedState(positions)
    val latestTotalDurationMs by rememberUpdatedState(totalDurationMs)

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

    // Sincronizzazione seek quando in pausa (snapshotFlow evita recomposition di StudioLiveMonitorCard a 30Hz)
    LaunchedEffect(videoPlayer, musicPlayer, isGenerating) {
        snapshotFlow {
            if (isGenerating || currentIsPlaying || latestPositions.isEmpty()) {
                null
            } else {
                val posMs = currentPlayheadProvider()
                val targetPos = StudioTimelineCore.findClipAtTimelineMs(latestPositions, posMs)
                if (targetPos != null) Triple(posMs, targetPos, latestTotalDurationMs) else null
            }
        }.collectLatest { state ->
            val (posMs, targetPos, totalMs) = state ?: return@collectLatest
            val clipSpeed = targetPos.clip.speed.toFloat().coerceIn(0.25f, 4f)
            val offsetInTimeline = (posMs - targetPos.timelineStartMs).coerceAtLeast(0L)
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
                musicPlayer.seekTo(posMs.coerceIn(0L, totalMs))
            }
        }
    }

    // Loop di play sincronizzato a ~30fps: aggiorna PlaybackParameters/volume solo al cambio clip/parametri
    LaunchedEffect(isPlaying, isGenerating) {
        if (!isGenerating && isPlaying && latestPositions.isNotEmpty()) {
            val startPosMs = currentPlayheadProvider()
            val startTarget = StudioTimelineCore.findClipAtTimelineMs(latestPositions, startPosMs) ?: latestPositions.first()
            var appliedSpeed = startTarget.clip.speed.toFloat().coerceIn(0.25f, 4f)
            var appliedVolume = startTarget.clip.audioVolume.coerceIn(0f, 1f)
            val offsetInTl = (startPosMs - startTarget.timelineStartMs).coerceAtLeast(0L)
            val offsetMedia = (offsetInTl * appliedSpeed).roundToLong()
            if (startTarget.index < videoPlayer.mediaItemCount) {
                videoPlayer.seekTo(startTarget.index, offsetMedia)
            }
            if (musicPlayer.mediaItemCount > 0) {
                musicPlayer.seekTo(startPosMs.coerceIn(0L, latestTotalDurationMs))
            }
            videoPlayer.setPlaybackParameters(PlaybackParameters(appliedSpeed))
            videoPlayer.volume = appliedVolume
            videoPlayer.playWhenReady = true
            musicPlayer.playWhenReady = true

            while (isPlaying && !isGenerating) {
                val activePositions = latestPositions
                if (activePositions.isEmpty()) break
                val curIdx = videoPlayer.currentMediaItemIndex.coerceIn(0, activePositions.lastIndex)
                val pos = activePositions[curIdx]
                val clipSpeed = pos.clip.speed.toFloat().coerceIn(0.25f, 4f)
                val clipVolume = pos.clip.audioVolume.coerceIn(0f, 1f)
                if (clipSpeed != appliedSpeed) {
                    appliedSpeed = clipSpeed
                    videoPlayer.setPlaybackParameters(PlaybackParameters(clipSpeed))
                }
                if (clipVolume != appliedVolume) {
                    appliedVolume = clipVolume
                    videoPlayer.volume = clipVolume
                }

                val inMediaPos = videoPlayer.currentPosition.coerceAtLeast(0L)
                val timelinePos = (pos.timelineStartMs + (inMediaPos / clipSpeed).roundToLong())
                    .coerceIn(0L, latestTotalDurationMs)
                onPlayheadUpdated(timelinePos, curIdx)
                delay(33L)
            }
        } else {
            videoPlayer.playWhenReady = false
            musicPlayer.playWhenReady = false
        }
    }

    AnalogRackPanel(
        cornerRadius = 26.dp,
        showScrews = true,
        contentPadding = PaddingValues(18.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Cornice schermo monitor scavata nella scocca
            val aspectRatio = if (outputOrientation == OutputOrientation.PORTRAIT) 9f / 16f else 16f / 9f
            val monitorHeight = if (outputOrientation == OutputOrientation.PORTRAIT) 248.dp else 184.dp

            RecessedHardwareWell(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(monitorHeight),
                cornerRadius = 18.dp
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxHeight()
                        .aspectRatio(aspectRatio)
                        .clip(RoundedCornerShape(6.dp))
                        .graphicsLayer {
                            val curPosMs = currentPlayheadProvider()
                            val posInfo = StudioTimelineCore.findClipAtTimelineMs(latestPositions, curPosMs)
                            val scale = if (posInfo != null && StudioTimelineCore.isKenBurnsEffective(posInfo.clip)) {
                                val relMs = (curPosMs - posInfo.timelineStartMs).coerceAtLeast(0L)
                                val progress = if (posInfo.timelineDurationMs > 0L) {
                                    (relMs.toFloat() / posInfo.timelineDurationMs.toFloat()).coerceIn(0f, 1f)
                                } else 0f
                                1.0f + 0.12f * progress
                            } else {
                                1.0f
                            }
                            scaleX = scale
                            scaleY = scale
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

                    // Overlay Flash renderizzato in drawBehind (zero recomposition a 30Hz)
                    Spacer(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawBehind {
                                val curPosMs = currentPlayheadProvider()
                                val posInfo = StudioTimelineCore.findClipAtTimelineMs(latestPositions, curPosMs)
                                val relMs = posInfo?.let { (curPosMs - it.timelineStartMs).coerceAtLeast(0L) } ?: 0L
                                if (posInfo != null &&
                                    StudioTimelineCore.isFlashEffective(posInfo.clip, vfxPreset) &&
                                    relMs < 130L
                                ) {
                                    val alpha = (1f - (relMs / 130f)).coerceIn(0f, 1f) * 0.72f
                                    if (alpha > 0.01f) {
                                        drawRect(Color.White, alpha = alpha)
                                    }
                                }
                            }
                    )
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
            EngravedHardwareDivider()
            Spacer(modifier = Modifier.height(12.dp))

            // Barra inferiore monitor: solo questo blocco rilegge playheadMs per il display 7-segmenti
            LiveMonitorTimecodeBar(
                playheadMsProvider = currentPlayheadProvider,
                positions = positions,
                totalDurationMs = totalDurationMs
            )

            Spacer(modifier = Modifier.height(10.dp))

            JoinedTransportGroup(
                isPlaying = isPlaying,
                canPrev = clips.isNotEmpty(),
                canPlayPause = clips.isNotEmpty(),
                canNext = clips.isNotEmpty(),
                canUndo = canUndo,
                onPrev = onPrevClip,
                onPlayPause = onTogglePlay,
                onNext = onNextClip,
                onUndo = onUndo
            )
        }
    }
}

@Composable
private fun LiveMonitorTimecodeBar(
    playheadMsProvider: () -> Long,
    positions: List<StudioClipPosition>,
    totalDurationMs: Long
) {
    val curPlayhead = playheadMsProvider()
    val currentClip = remember(positions, curPlayhead) {
        StudioTimelineCore.findClipAtTimelineMs(positions, curPlayhead)?.clip
    }
    val timecodeText = remember(curPlayhead / 10L, totalDurationMs / 10L) {
        "${formatTimecode(curPlayhead)} / ${formatTimecode(totalDurationMs)}"
    }
    val sectionText = if (currentClip != null) {
        "● ${currentClip.section.uppercase(Locale.US)}"
    } else {
        "STUDIO"
    }
    DotMatrixAmberDisplay(
        topText = timecodeText,
        bottomText = sectionText,
        modifier = Modifier
            .fillMaxWidth()
            .height(74.dp)
    )
}

/**
 * Card Hardware SLIP FINESTRA & TIMELINE • BEAT-SNAP unificata allo stile hardware di tutta l'app.
 */
@Composable
private fun StudioTimelineCard(
    videoUris: List<Uri>,
    positions: List<StudioClipPosition>,
    selectedClipIndex: Int,
    sourceDurationMs: Long,
    beatSnapEnabled: Boolean,
    onToggleBeatSnap: () -> Unit,
    onSelectClip: (Int) -> Unit,
    onGestureStart: () -> Unit,
    onSlipClip: (Long, Boolean) -> Unit,
    onTrimClipEnd: (Long) -> Unit,
    onMoveLeft: () -> Unit,
    onMoveRight: () -> Unit,
    onAddClip: () -> Unit,
    onDeleteClip: () -> Unit
) {
    val activePos = positions.getOrNull(selectedClipIndex)
    val activeClip = activePos?.clip
    val listState = rememberLazyListState()
    val thumbOverlayBrush = remember {
        Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)))
    }
    val unselectedVeilColor = remember { Color.Black.copy(alpha = 0.22f) }

    val slipFrac = if (activeClip != null) {
        StudioTimelineCore.slipFraction(activeClip, sourceDurationMs)
    } else 0.5f
    val slipEnabled = activeClip != null &&
        sourceDurationMs > (activeClip.endTimeMs - activeClip.startTimeMs + 50L)

    val leftWellShape = remember { RoundedCornerShape(topStart = 8.dp, bottomStart = 8.dp, topEnd = 2.dp, bottomEnd = 2.dp) }
    val midWellShape = remember { RoundedCornerShape(2.dp) }
    val rightWellShape = remember { RoundedCornerShape(topStart = 2.dp, bottomStart = 2.dp, topEnd = 8.dp, bottomEnd = 8.dp) }

    LaunchedEffect(selectedClipIndex) {
        if (selectedClipIndex in positions.indices) {
            listState.animateScrollToItem(selectedClipIndex)
        }
    }

    AnalogRackPanel(
        cornerRadius = 26.dp,
        showScrews = true,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 20.dp)
    ) {
        // Testata pannello coerente con RACK CLIP SELEZIONATA
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "SLIP FINESTRA",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Black),
                color = TextPrimary,
                letterSpacing = 0.8.sp
            )
            if (activeClip != null) {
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
        }

        Spacer(modifier = Modifier.height(12.dp))
        EngravedHardwareDivider()
        Spacer(modifier = Modifier.height(14.dp))

        // Sezione 1: Fader SLIP calibrato a tutta larghezza (identico a SpeedHardwareFader)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "POSIZIONE SORGENTE",
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = TextSecondary
            )
            Text(
                text = "${(slipFrac * 100f).roundToInt()}%",
                style = TabularNumberStyle.copy(fontSize = 12.sp, color = FlameOrange)
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        CalibratedAnalogFader(
            fraction = slipFrac,
            tickCount = 12,
            majorEvery = 4,
            enabled = slipEnabled,
            height = 54.dp,
            onGestureStart = onGestureStart,
            onFractionChange = { newFrac ->
                val clip = activeClip ?: return@CalibratedAnalogFader
                val newStart = StudioTimelineCore.startTimeFromSlipFraction(
                    clip = clip,
                    sourceVideoDurationMs = sourceDurationMs,
                    fraction = newFrac
                )
                onSlipClip(newStart, false)
            }
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            val totalSrcSec = (sourceDurationMs / 1000f).coerceAtLeast(0.1f)
            listOf(
                "0.0s",
                String.format(Locale.US, "%.1fs", totalSrcSec * 0.33f),
                String.format(Locale.US, "%.1fs", totalSrcSec * 0.67f),
                String.format(Locale.US, "%.1fs", totalSrcSec)
            ).forEach { label ->
                Text(text = label, style = TabularNumberStyle.copy(fontSize = 10.sp, color = TextMuted))
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        EngravedHardwareDivider()
        Spacer(modifier = Modifier.height(14.dp))

        // Sezione 2: Vano Pellicola a tutta larghezza + Maniglioni Trim coerenti col fader
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(102.dp),
            contentAlignment = Alignment.Center
        ) {
            Spacer(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(84.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .drawWithCache {
                        val cr = CornerRadius(12.dp.toPx())
                        val cavityColor = Color(0xFF0D0C0B)
                        val topRailH = 7.dp.toPx()
                        val topRailColor = Color(0xFF1A1918)
                        val topRailEdge = Color(0xFF2C2A28)
                        val topShadowGrad = Brush.verticalGradient(
                            colors = listOf(Color.Black.copy(alpha = 0.85f), Color.Transparent),
                            startY = topRailH,
                            endY = topRailH + 6.dp.toPx()
                        )
                        val bottomRulerH = 14.dp.toPx()
                        val bottomRulerTop = size.height - bottomRulerH
                        val bottomRulerBg = Color(0xFF121110)
                        val bottomGrooveColor = Color(0xFF070707)
                        val minorTickColor = Color(0xFF3E3C39)
                        val majorTickColor = FlameOrange.copy(alpha = 0.62f)
                        val centerTickColor = FlameOrange.copy(alpha = 0.95f)
                        val lipBrush = Brush.verticalGradient(
                            colors = listOf(Color(0xFF050505), Color.White.copy(alpha = 0.16f))
                        )
                        val lipStroke = Stroke(width = 1.1.dp.toPx())

                        onDrawBehind {
                            drawRoundRect(color = cavityColor, cornerRadius = cr)
                            drawRect(color = topRailColor, size = Size(size.width, topRailH))
                            drawLine(topRailEdge, Offset(0f, topRailH), Offset(size.width, topRailH), 1f)
                            drawRect(
                                brush = topShadowGrad,
                                topLeft = Offset(0f, topRailH),
                                size = Size(size.width, 6.dp.toPx())
                            )
                            drawRect(
                                color = bottomRulerBg,
                                topLeft = Offset(0f, bottomRulerTop),
                                size = Size(size.width, bottomRulerH)
                            )
                            drawLine(
                                color = bottomGrooveColor,
                                start = Offset(0f, bottomRulerTop),
                                end = Offset(size.width, bottomRulerTop),
                                strokeWidth = 1f
                            )
                            val ticks = 36
                            val majorLen = 7.dp.toPx()
                            val minorLen = 4.dp.toPx()
                            for (i in 1 until ticks) {
                                val x = (i.toFloat() / ticks) * size.width
                                val isMajor = i % 6 == 0
                                val col = when {
                                    i == 18 -> centerTickColor
                                    isMajor -> majorTickColor
                                    else -> minorTickColor
                                }
                                val tLen = if (isMajor) majorLen else minorLen
                                drawLine(
                                    color = col,
                                    start = Offset(x, bottomRulerTop + 2f),
                                    end = Offset(x, bottomRulerTop + 2f + tLen),
                                    strokeWidth = if (isMajor) 1.5f else 1.1f
                                )
                            }
                            drawRoundRect(brush = lipBrush, cornerRadius = cr, style = lipStroke)
                        }
                    }
            )

            LazyRow(
                state = listState,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
                contentPadding = PaddingValues(horizontal = 6.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                itemsIndexed(positions) { index, pos ->
                    val isSelected = index == selectedClipIndex
                    val clip = pos.clip
                    val uri = videoUris.getOrNull(clip.videoIndex)
                    val midSourceMs = (clip.startTimeMs + clip.endTimeMs) / 2L
                    val thumb = rememberClipThumbnail(uri = uri, timeMs = midSourceMs)
                    val widthDp = ((pos.timelineDurationMs / 1000f) * 74f).coerceIn(68f, 150f).dp

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (isSelected) {
                            KnurledTrimHandle()
                        }

                        Box(
                            modifier = Modifier
                                .offset(y = (-3.5).dp)
                                .width(widthDp)
                                .height(60.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(SurfaceContainer)
                                .border(
                                    width = 1.dp,
                                    color = if (isSelected) Color(0xFF383532) else Color(0xFF1F1E1D),
                                    shape = RoundedCornerShape(5.dp)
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
                            if (!isSelected) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(unselectedVeilColor)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(thumbOverlayBrush)
                            )
                            Text(
                                text = String.format(Locale.US, "CLIP %02d", index + 1),
                                fontSize = if (isSelected) 10.sp else 9.5.sp,
                                fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Bold,
                                color = if (isSelected) Color(0xFFF3EFEA) else Color(0xFFBDB8B2),
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(horizontal = 6.dp, vertical = 4.dp)
                            )
                        }

                        if (isSelected) {
                            TrimRightHandle(
                                onGestureStart = onGestureStart,
                                onDragDeltaMs = { deltaMs ->
                                    onTrimClipEnd(pos.timelineDurationMs + deltaMs)
                                }
                            )
                        }
                    }
                }
            }
        }

        // Sezione 3: 4 tasti uniti stile trasporto (sinistra) + Tasto fisico MAGNET • BEAT-SNAP (destra)
        Spacer(modifier = Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RecessedHardwareWell(
                cornerRadius = 10.dp,
                modifier = Modifier
                    .weight(1f)
                    .height(56.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(3.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    SlipWellActionKey(
                        icon = MiniRackIcon.MOVE_LEFT,
                        label = "SPOSTA",
                        cornerShape = leftWellShape,
                        enabled = selectedClipIndex > 0,
                        onClick = onMoveLeft,
                        modifier = Modifier.weight(1f)
                    )
                    SlipWellActionKey(
                        icon = MiniRackIcon.MOVE_RIGHT,
                        label = "SPOSTA",
                        cornerShape = midWellShape,
                        enabled = selectedClipIndex < positions.lastIndex,
                        onClick = onMoveRight,
                        modifier = Modifier.weight(1f)
                    )
                    SlipWellActionKey(
                        icon = MiniRackIcon.ADD,
                        label = "AGGIUNGI",
                        cornerShape = midWellShape,
                        enabled = true,
                        onClick = onAddClip,
                        modifier = Modifier.weight(1f)
                    )
                    SlipWellActionKey(
                        icon = MiniRackIcon.REMOVE,
                        label = "RIMUOVI",
                        cornerShape = rightWellShape,
                        enabled = positions.size > 1,
                        onClick = onDeleteClip,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            MagnetBeatSnapKey(
                isOn = beatSnapEnabled,
                onClick = onToggleBeatSnap,
                modifier = Modifier
                    .width(76.dp)
                    .height(56.dp)
            )
        }
    }
}

@Composable
private fun MagnetBeatSnapKey(
    isOn: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val keyShape = remember { RoundedCornerShape(8.dp) }
    RecessedHardwareWell(
        cornerRadius = 10.dp,
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(3.dp)
        ) {
            HardwareWellKey(
                cornerShape = keyShape,
                enabled = true,
                ledState = null,
                onClick = onClick,
                modifier = Modifier.fillMaxSize()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 3.dp, vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        HardwareGlowLed(isOn = isOn, size = 12.dp)
                        Text(
                            text = if (isOn) "ON" else "OFF",
                            fontSize = 8.sp,
                            fontWeight = FontWeight.Black,
                            color = if (isOn) FlameOrange else TextMuted
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "MAGNET\nBEAT-SNAP",
                        fontSize = 7.2.sp,
                        lineHeight = 8.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        textAlign = TextAlign.Center,
                        color = if (isOn) Color(0xFFF3EFE9) else Color(0xFF8C8680)
                    )
                }
            }
        }
    }
}

private enum class MiniRackIcon { MOVE_LEFT, MOVE_RIGHT, ADD, REMOVE }

@Composable
private fun SlipWellActionKey(
    icon: MiniRackIcon,
    label: String,
    cornerShape: RoundedCornerShape,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val contentColor = remember(enabled) {
        if (enabled) Color(0xFFF3EFE9) else Color(0xFF5D5954)
    }
    val iconPath = remember { Path() }

    HardwareWellKey(
        cornerShape = cornerShape,
        enabled = enabled,
        ledState = null,
        onClick = onClick,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Canvas(modifier = Modifier.size(11.dp)) {
                val w = size.width
                val h = size.height
                when (icon) {
                    MiniRackIcon.MOVE_LEFT -> {
                        iconPath.reset()
                        iconPath.moveTo(w * 0.14f, h * 0.50f)
                        iconPath.lineTo(w * 0.86f, h * 0.12f)
                        iconPath.lineTo(w * 0.86f, h * 0.88f)
                        iconPath.close()
                        drawPath(iconPath, contentColor)
                    }
                    MiniRackIcon.MOVE_RIGHT -> {
                        iconPath.reset()
                        iconPath.moveTo(w * 0.86f, h * 0.50f)
                        iconPath.lineTo(w * 0.14f, h * 0.12f)
                        iconPath.lineTo(w * 0.14f, h * 0.88f)
                        iconPath.close()
                        drawPath(iconPath, contentColor)
                    }
                    MiniRackIcon.ADD -> {
                        val sw = (w * 0.18f).coerceAtLeast(1.4f)
                        drawLine(contentColor, Offset(w * 0.5f, h * 0.10f), Offset(w * 0.5f, h * 0.90f), sw, StrokeCap.Round)
                        drawLine(contentColor, Offset(w * 0.10f, h * 0.5f), Offset(w * 0.90f, h * 0.5f), sw, StrokeCap.Round)
                    }
                    MiniRackIcon.REMOVE -> {
                        val sw = (w * 0.18f).coerceAtLeast(1.4f)
                        drawLine(contentColor, Offset(w * 0.16f, h * 0.16f), Offset(w * 0.84f, h * 0.84f), sw, StrokeCap.Round)
                        drawLine(contentColor, Offset(w * 0.84f, h * 0.16f), Offset(w * 0.16f, h * 0.84f), sw, StrokeCap.Round)
                    }
                }
            }
            Text(
                text = label,
                fontSize = 7.8.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 0.2.sp,
                color = contentColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun MetallicTrimHandle(
    width: Dp = 22.dp,
    modifier: Modifier = Modifier
) {
    val capBodyBrush = remember {
        Brush.horizontalGradient(
            0.00f to Color(0xFF4F4B48),
            0.18f to Color(0xFF2D2B29),
            0.50f to Color(0xFF1A1918),
            0.82f to Color(0xFF2D2B29),
            1.00f to Color(0xFF4A4643)
        )
    }
    val gripFractions = remember { floatArrayOf(0.16f, 0.29f, 0.71f, 0.84f) }

    Box(
        modifier = modifier
            .width(width)
            .height(98.dp)
            .shadow(8.dp, RoundedCornerShape(5.dp))
            .clip(RoundedCornerShape(5.dp))
            .drawWithCache {
                val cr = CornerRadius(5.dp.toPx())
                val borderStroke = Stroke(width = 1.2.dp.toPx())
                val coreGrad = Brush.verticalGradient(
                    colors = listOf(Color(0xFFFFD39B), FlameOrange, Color(0xFFD64B00))
                )
                val topBevel = Color.White.copy(alpha = 0.24f)
                val ribHighlight = Color.White.copy(alpha = 0.10f)
                val ribShadow = Color(0xFF0A0908)
                val glowCoreColor = FlameOrange.copy(alpha = 0.45f)
                val coreW = 4.2.dp.toPx()

                onDrawBehind {
                    drawRoundRect(brush = capBodyBrush, cornerRadius = cr)
                    drawLine(
                        color = topBevel,
                        start = Offset(3f, 1.5f),
                        end = Offset(size.width - 3f, 1.5f),
                        strokeWidth = 1.5f
                    )
                    drawRoundRect(color = Color(0xFF070606), cornerRadius = cr, style = borderStroke)

                    for (idx in gripFractions.indices) {
                        val gx = size.width * gripFractions[idx]
                        drawLine(
                            color = ribShadow,
                            start = Offset(gx, size.height * 0.10f),
                            end = Offset(gx, size.height * 0.90f),
                            strokeWidth = 2f
                        )
                        drawLine(
                            color = ribHighlight,
                            start = Offset(gx + 1.6f, size.height * 0.10f),
                            end = Offset(gx + 1.6f, size.height * 0.90f),
                            strokeWidth = 1f
                        )
                    }

                    val coreX = (size.width - coreW) / 2f
                    drawRoundRect(
                        color = glowCoreColor,
                        topLeft = Offset(coreX - 2.2f, size.height * 0.10f),
                        size = Size(coreW + 4.4f, size.height * 0.80f),
                        cornerRadius = CornerRadius(3f)
                    )
                    drawRoundRect(
                        brush = coreGrad,
                        topLeft = Offset(coreX, size.height * 0.12f),
                        size = Size(coreW, size.height * 0.76f),
                        cornerRadius = CornerRadius(2f)
                    )
                }
            }
    )
}

@Composable
private fun KnurledTrimHandle() {
    MetallicTrimHandle(width = 22.dp)
}

@Composable
private fun TrimRightHandle(
    onGestureStart: () -> Unit = {},
    onDragDeltaMs: (Long) -> Unit
) {
    val density = LocalDensity.current
    var accumulatedPx by remember { mutableFloatStateOf(0f) }
    val pxPer100Ms = remember(density) { with(density) { 10.dp.toPx() } }
    val currentOnGestureStart by rememberUpdatedState(onGestureStart)
    val currentOnDragDeltaMs by rememberUpdatedState(onDragDeltaMs)

    MetallicTrimHandle(
        width = 22.dp,
        modifier = Modifier.pointerInput(Unit) {
            detectDragGestures(
                onDragStart = {
                    accumulatedPx = 0f
                    currentOnGestureStart()
                },
                onDragEnd = { accumulatedPx = 0f },
                onDragCancel = { accumulatedPx = 0f }
            ) { change, dragAmount ->
                change.consume()
                accumulatedPx += dragAmount.x
                if (abs(accumulatedPx) >= pxPer100Ms) {
                    val steps = (accumulatedPx / pxPer100Ms).toInt()
                    accumulatedPx -= steps * pxPer100Ms
                    currentOnDragDeltaMs(steps * 100L)
                }
            }
        }
    )
}

@Composable
private fun AmberWaveformWindow(
    totalDurationMs: Long,
    playheadMsProvider: () -> Long,
    beatTimestampsMs: List<Long>,
    energyBuckets: FloatArray,
    waveformEnvelope: FloatArray,
    dropTimestampsMs: List<Long>,
    positions: List<StudioClipPosition>,
    isPlaying: Boolean,
    onScrub: (Long) -> Unit
) {
    val density = LocalDensity.current
    val viewConfig = LocalViewConfiguration.current
    val currentOnScrub by rememberUpdatedState(onScrub)
    val currentPlayheadProvider by rememberUpdatedState(playheadMsProvider)

    var zoomLevel by remember(totalDurationMs) { mutableFloatStateOf(1f) }
    var viewportStartFrac by remember(totalDurationMs) { mutableFloatStateOf(0f) }

    val effectiveDropsMs = remember(dropTimestampsMs, positions, totalDurationMs) {
        if (dropTimestampsMs.isNotEmpty()) {
            dropTimestampsMs
        } else {
            val sectionDrops = positions
                .filter { (it.clip.section == "DROP" || it.clip.section == "CLIMAX") && it.timelineStartMs > 0L }
                .map { it.timelineStartMs }
            if (sectionDrops.isNotEmpty()) {
                sectionDrops
            } else if (totalDurationMs > 0L) {
                listOf((totalDurationMs * 0.70f).roundToLong())
            } else {
                emptyList()
            }
        }
    }

    LaunchedEffect(isPlaying, zoomLevel, totalDurationMs) {
        if (isPlaying && zoomLevel > 1.01f && totalDurationMs > 0L) {
            snapshotFlow { currentPlayheadProvider() }.collect { curMs ->
                val span = 1f / zoomLevel
                val playFrac = (curMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
                if (playFrac < viewportStartFrac || playFrac > viewportStartFrac + span * 0.92f) {
                    viewportStartFrac = (playFrac - span * 0.15f).coerceIn(0f, (1f - span).coerceAtLeast(0f))
                }
            }
        }
    }

    // Pre-allocazione di tutti i Brush/Stroke/Path fuori dal Canvas (zero allocazioni)
    val amberGlassBrush = remember {
        Brush.radialGradient(
            colors = listOf(
                Color(0xFFFFB74D),
                Color(0xFFED8216),
                Color(0xFFC25D08),
                Color(0xFF7A3603)
            ),
            radius = 950f
        )
    }
    val vignetteVBrush = remember {
        Brush.verticalGradient(
            0.0f to Color.Black.copy(alpha = 0.36f),
            0.18f to Color.Transparent,
            0.82f to Color.Transparent,
            1.0f to Color.Black.copy(alpha = 0.36f)
        )
    }
    val vignetteHBrush = remember {
        Brush.horizontalGradient(
            0.0f to Color.Black.copy(alpha = 0.32f),
            0.12f to Color.Transparent,
            0.88f to Color.Transparent,
            1.0f to Color.Black.copy(alpha = 0.32f)
        )
    }
    val waveColor = remember { Color(0xFF1F1205) }
    val beatColor = remember { Color(0xFF542804).copy(alpha = 0.48f) }
    val dropBeamGlowColor = remember { Color(0xFFFFE5B4).copy(alpha = 0.72f) }
    val dropBeamCoreColor = remember { Color(0xFFFFF3D6) }
    val playheadColor = remember { Color(0xFFFF5500) }
    val tickColor = remember { Color(0xFF2B1604) }
    val beatStrokePx = remember(density) { with(density) { 1.dp.toPx() } }
    val dropHaloStrokePx = remember(density) { with(density) { 4.dp.toPx() } }
    val dropCoreStrokePx = remember(density) { with(density) { 1.6.dp.toPx() } }
    val playheadStrokePx = remember(density) { with(density) { 2.5.dp.toPx() } }
    val pointerPath = remember { Path() }

    val spanFrac = 1f / zoomLevel.coerceIn(1f, 8f)
    val clampedViewportStart = viewportStartFrac.coerceIn(0f, (1f - spanFrac).coerceAtLeast(0f))
    val visibleEndFrac = (clampedViewportStart + spanFrac).coerceIn(0f, 1f)
    val isZoomed = zoomLevel > 1.05f

    // Cornice hardware esterna autonoma del quadrante ambra (Slide 03 / Img 2)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(10.dp, RoundedCornerShape(18.dp))
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF1A1918))
            .border(1.5.dp, Color(0xFF070606), RoundedCornerShape(18.dp))
            .padding(horizontal = 10.dp, vertical = 10.dp)
    ) {
        Column {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(116.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(amberGlassBrush)
                    .border(2.dp, Color(0xFF070606), RoundedCornerShape(12.dp))
                    .pointerInput(totalDurationMs) {
                        val touchSlop = viewConfig.touchSlop
                        awaitEachGesture {
                            val firstDown = awaitFirstDown(requireUnconsumed = false)
                            var wasMultiTouch = false
                            var hasDragged = false
                            var abortedForScroll = false
                            val downPos = firstDown.position

                            while (true) {
                                val event = awaitPointerEvent()
                                val pressedCount = event.changes.count { it.pressed }
                                if (pressedCount == 0) break

                                if (pressedCount >= 2) {
                                    wasMultiTouch = true
                                    val zoomChange = event.calculateZoom()
                                    val pan = event.calculatePan()
                                    val centroid = event.calculateCentroid(useCurrent = true)
                                    val wPx = size.width.toFloat().coerceAtLeast(1f)
                                    val oldSpan = 1f / zoomLevel
                                    val newZoom = (zoomLevel * zoomChange).coerceIn(1f, 8f)
                                    val newSpan = 1f / newZoom
                                    val centroidFrac = (centroid.x / wPx).coerceIn(0f, 1f)
                                    val anchorFrac = viewportStartFrac + centroidFrac * oldSpan
                                    val panDeltaFrac = (pan.x / wPx) * newSpan

                                    zoomLevel = newZoom
                                    viewportStartFrac = if (newZoom <= 1.001f) {
                                        0f
                                    } else {
                                        (anchorFrac - centroidFrac * newSpan - panDeltaFrac)
                                            .coerceIn(0f, (1f - newSpan).coerceAtLeast(0f))
                                    }
                                    event.changes.forEach { it.consume() }
                                } else if (!wasMultiTouch && !abortedForScroll) {
                                    val change = event.changes.firstOrNull { it.id == firstDown.id }
                                        ?: event.changes.firstOrNull()
                                    if (change != null && change.pressed) {
                                        val dx = change.position.x - downPos.x
                                        val dy = change.position.y - downPos.y
                                        if (!hasDragged) {
                                            if (abs(dy) > touchSlop && abs(dy) > abs(dx) * 1.15f) {
                                                abortedForScroll = true
                                                continue
                                            }
                                            if (abs(dx) > touchSlop) {
                                                hasDragged = true
                                            }
                                        }
                                        if (hasDragged && totalDurationMs > 0L && size.width > 0) {
                                            change.consume()
                                            val curSpan = 1f / zoomLevel
                                            val curStart = viewportStartFrac.coerceIn(0f, (1f - curSpan).coerceAtLeast(0f))
                                            val localFrac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                            val globalFrac = (curStart + localFrac * curSpan).coerceIn(0f, 1f)
                                            currentOnScrub((totalDurationMs * globalFrac).roundToLong())
                                        }
                                    }
                                }
                            }

                            if (!wasMultiTouch && !hasDragged && !abortedForScroll && totalDurationMs > 0L && size.width > 0) {
                                val curSpan = 1f / zoomLevel
                                val curStart = viewportStartFrac.coerceIn(0f, (1f - curSpan).coerceAtLeast(0f))
                                val localFrac = (downPos.x / size.width.toFloat()).coerceIn(0f, 1f)
                                val globalFrac = (curStart + localFrac * curSpan).coerceIn(0f, 1f)
                                currentOnScrub((totalDurationMs * globalFrac).roundToLong())
                            }
                        }
                    }
                    .drawWithCache {
                        val glarePath = Path().apply {
                            moveTo(0f, 0f)
                            lineTo(size.width * 0.42f, 0f)
                            lineTo(size.width * 0.14f, size.height)
                            lineTo(0f, size.height)
                            close()
                        }
                        val glareBrush = Brush.linearGradient(
                            colors = listOf(Color.White.copy(alpha = 0.22f), Color.Transparent),
                            start = Offset(0f, 0f),
                            end = Offset(size.width * 0.36f, size.height * 0.85f)
                        )
                        onDrawWithContent {
                            drawContent()
                            drawRect(brush = vignetteVBrush)
                            drawRect(brush = vignetteHBrush)
                            drawPath(path = glarePath, brush = glareBrush)
                        }
                    }
            ) {
                val boxWidthDp = maxWidth
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val midY = h / 2f

                    // Tacche millimetriche superiori e inferiori sincronizzate con zoom & pan
                    val totalTicks = (48f * zoomLevel).roundToInt().coerceAtLeast(48)
                    val firstTick = (clampedViewportStart * totalTicks).toInt().coerceAtLeast(0)
                    val lastTick = (visibleEndFrac * totalTicks).toInt().coerceAtMost(totalTicks)
                    for (i in firstTick..lastTick) {
                        val tFrac = i.toFloat() / totalTicks.toFloat()
                        val x = ((tFrac - clampedViewportStart) / spanFrac) * w
                        if (x in 0f..w) {
                            val len = if (i % 4 == 0) 10f else 5f
                            drawLine(tickColor, Offset(x, 0f), Offset(x, len), strokeWidth = 1.4f)
                            drawLine(tickColor, Offset(x, h - len), Offset(x, h), strokeWidth = 1.4f)
                        }
                    }

                    // Linee verticali sui beat musicali visibili nella finestra
                    if (totalDurationMs > 0L) {
                        for (beatMs in beatTimestampsMs) {
                            if (beatMs in 0L..totalDurationMs) {
                                val beatFrac = beatMs.toFloat() / totalDurationMs.toFloat()
                                if (beatFrac in clampedViewportStart..visibleEndFrac) {
                                    val bx = ((beatFrac - clampedViewportStart) / spanFrac) * w
                                    drawLine(
                                        color = beatColor,
                                        start = Offset(bx, 12f),
                                        end = Offset(bx, h - 12f),
                                        strokeWidth = beatStrokePx
                                    )
                                }
                            }
                        }
                    }

                    // Forma d'onda ad alta risoluzione (164 barre con peak-preserving sampling)
                    val bars = 164
                    val barW = (w / bars) * 0.56f
                    val useEnv = waveformEnvelope.isNotEmpty()
                    val useBuckets = !useEnv && energyBuckets.isNotEmpty()
                    for (i in 0 until bars) {
                        val bFrac0 = clampedViewportStart + (i.toFloat() / bars.toFloat()) * spanFrac
                        val bFrac1 = clampedViewportStart + ((i + 1).toFloat() / bars.toFloat()) * spanFrac
                        val energy = if (useEnv) {
                            val lastIdx = waveformEnvelope.lastIndex
                            val exact0 = (bFrac0 * lastIdx).coerceIn(0f, lastIdx.toFloat())
                            val exact1 = (bFrac1 * lastIdx).coerceIn(0f, lastIdx.toFloat())
                            val idx0 = exact0.toInt()
                            val idx1 = exact1.toInt()
                            if (idx1 > idx0) {
                                var peak = 0f
                                for (k in idx0..idx1) {
                                    if (waveformEnvelope[k] > peak) peak = waveformEnvelope[k]
                                }
                                peak.coerceIn(0.08f, 1f)
                            } else {
                                val nextIdx = (idx0 + 1).coerceAtMost(lastIdx)
                                val fracT = exact0 - idx0
                                (waveformEnvelope[idx0] * (1f - fracT) + waveformEnvelope[nextIdx] * fracT)
                                    .coerceIn(0.08f, 1f)
                            }
                        } else if (useBuckets) {
                            val exact = ((bFrac0 + bFrac1) * 0.5f) * (energyBuckets.size - 1)
                            val idx0 = exact.toInt().coerceIn(0, energyBuckets.lastIndex)
                            val idx1 = (idx0 + 1).coerceIn(0, energyBuckets.lastIndex)
                            val t = exact - idx0
                            (energyBuckets[idx0] * (1f - t) + energyBuckets[idx1] * t).coerceIn(0.10f, 1f)
                        } else {
                            0.28f + 0.52f * abs(sin(((bFrac0 + bFrac1) * 0.5f) * 52f))
                        }
                        val amp = (h * 0.39f) * energy
                        val x = (i + 0.5f) * (w / bars) - barW / 2f
                        drawRect(
                            color = waveColor,
                            topLeft = Offset(x, midY - amp),
                            size = Size(barW, amp * 2f)
                        )
                    }

                    // Linee verticali luminose sui DROP reali visibili nella finestra
                    if (totalDurationMs > 0L) {
                        for (dropMs in effectiveDropsMs) {
                            val dropFrac = (dropMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
                            if (dropFrac in clampedViewportStart..visibleEndFrac) {
                                val dx = ((dropFrac - clampedViewportStart) / spanFrac) * w
                                drawLine(
                                    color = dropBeamGlowColor,
                                    start = Offset(dx, 14f),
                                    end = Offset(dx, h - 12f),
                                    strokeWidth = dropHaloStrokePx
                                )
                                drawLine(
                                    color = dropBeamCoreColor,
                                    start = Offset(dx, 14f),
                                    end = Offset(dx, h - 12f),
                                    strokeWidth = dropCoreStrokePx
                                )
                            }
                        }
                    }

                    // Playhead verticale arancione con puntale pentagonale superiore
                    val curPlayheadMs = currentPlayheadProvider()
                    val playFrac = if (totalDurationMs > 0L) {
                        (curPlayheadMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
                    } else 0.5f
                    if (playFrac in clampedViewportStart..visibleEndFrac) {
                        val px = ((playFrac - clampedViewportStart) / spanFrac) * w
                        drawLine(
                            color = playheadColor.copy(alpha = 0.42f),
                            start = Offset(px, 0f),
                            end = Offset(px, h),
                            strokeWidth = playheadStrokePx * 2.4f
                        )
                        drawLine(
                            color = playheadColor,
                            start = Offset(px, 0f),
                            end = Offset(px, h),
                            strokeWidth = playheadStrokePx
                        )
                        pointerPath.reset()
                        pointerPath.moveTo(px - 6f, 0f)
                        pointerPath.lineTo(px + 6f, 0f)
                        pointerPath.lineTo(px + 6f, 9f)
                        pointerPath.lineTo(px, 16f)
                        pointerPath.lineTo(px - 6f, 9f)
                        pointerPath.close()
                        drawPath(pointerPath, playheadColor)
                    }
                }

                // Etichette DROP posizionate dinamicamente sui marker reali visibili
                if (totalDurationMs > 0L) {
                    val widthPx = with(density) { boxWidthDp.toPx() }
                    val badgeHalfPx = with(density) { 22.dp.toPx() }
                    for (dropMs in effectiveDropsMs) {
                        val dropFrac = (dropMs.toFloat() / totalDurationMs.toFloat()).coerceIn(0f, 1f)
                        if (dropFrac in clampedViewportStart..visibleEndFrac) {
                            val relX = ((dropFrac - clampedViewportStart) / spanFrac) * widthPx
                            val xOff = (relX - badgeHalfPx).roundToInt().coerceIn(4, (widthPx - badgeHalfPx * 2f - 4f).roundToInt().coerceAtLeast(4))
                            Text(
                                text = "▼ DROP",
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Black,
                                color = Color(0xFF2B1604),
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .offset { IntOffset(xOff, with(density) { 10.dp.roundToPx() }) }
                            )
                        }
                    }
                }

                // Pillola centrale ◀ SCRUB ▶ visibile solo a 1.0x per non ostruire lo zoom
                if (!isZoomed) {
                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("◀", fontSize = 11.sp, color = FlameOrange)
                        Box(
                            modifier = Modifier
                                .shadow(6.dp, RoundedCornerShape(50))
                                .background(Color(0xFF231F1D), RoundedCornerShape(50))
                                .border(1.dp, Color(0xFF0A0807), RoundedCornerShape(50))
                                .padding(horizontal = 10.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = "◀ SCRUB ▶",
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = 0.8.sp,
                                color = Color(0xFFF3EFE9)
                            )
                        }
                        Text("▶", fontSize = 11.sp, color = FlameOrange)
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Fascia inferiore della cornice con tacche sinistra, vite centrale 3D, DROP / BEAT GRID o ZOOM X.XX ↺
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(26.dp)
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Canvas(modifier = Modifier.width(105.dp).height(10.dp)) {
                    for (i in 0..12) {
                        val x = (i / 12f) * size.width
                        val isMajor = i == 0 || i == 6 || i == 12
                        drawLine(
                            color = Color(0xFF7D766F),
                            start = Offset(x, if (isMajor) 0f else 3f),
                            end = Offset(x, size.height),
                            strokeWidth = if (isMajor) 1.6f else 1f
                        )
                    }
                }
                HardwareScrewIcon(slotAngleDeg = 35f, modifier = Modifier.size(15.dp))
                if (isZoomed) {
                    Text(
                        text = String.format(Locale.US, "ZOOM %.1fx ↺", zoomLevel),
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Black,
                        color = FlameOrange,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                zoomLevel = 1f
                                viewportStartFrac = 0f
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("DROP", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color(0xFFB5AEA7))
                        Text("BEAT GRID", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color(0xFFB5AEA7))
                    }
                }
            }
        }
    }
}

/**
 * Card Hardware RACK CLIP SELEZIONATA (fedele alla Slide 4).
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

    AnalogRackPanel(
        cornerRadius = 26.dp,
        showScrews = true,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 20.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "RACK CLIP SELEZIONATA",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Black),
                color = TextPrimary,
                letterSpacing = 0.8.sp
            )

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = FlameOrange
            ) {
                Text(
                    text = String.format(Locale.US, "CLIP %02d", clipNumber),
                    style = TabularNumberStyle.copy(
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        color = Color(0xFF120B05)
                    ),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        EngravedHardwareDivider()
        Spacer(modifier = Modifier.height(14.dp))

        // Sezione 1: Fader Velocità calibrato 0.5x .. 2.0x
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

        Spacer(modifier = Modifier.height(14.dp))
        EngravedHardwareDivider()
        Spacer(modifier = Modifier.height(16.dp))

        // Sezione 2: Manopola Anisotropica Tornita + Display Vetro Ambra MUSICA
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.weight(1f)
            ) {
                AnisotropicRotaryKnob(
                    value = if (hasSourceAudio) clip.audioVolume else 0f,
                    enabled = hasSourceAudio,
                    size = 98.dp,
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

            DotMatrixAmberDisplay(
                topText = "MUSICA",
                bottomText = "${(musicVolume * 100f).roundToInt()}%",
                onClick = onCycleMusicVolume,
                modifier = Modifier
                    .weight(1f)
                    .height(72.dp)
            )
        }

        Spacer(modifier = Modifier.height(16.dp))
        EngravedHardwareDivider()
        Spacer(modifier = Modifier.height(14.dp))

        // Sezione 3: Pulsantiera 2x2 stile Campionatore Hardware 3D con micro-LED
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

/**
 * Pannello Rack Analogico "SPECIFICHE OUTPUT FINALE" per Studio Deck con 3 schermi LCD dot-matrix.
 */
@Composable
private fun StudioOutputSpecsCard(
    specs: OutputVideoSpecs,
    modifier: Modifier = Modifier
) {
    AnalogRackPanel(
        modifier = modifier,
        cornerRadius = 26.dp,
        showScrews = true,
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Start,
            verticalAlignment = Alignment.CenterVertically
        ) {
            HardwareGlowLed(isOn = true, size = 12.dp)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "SPECIFICHE OUTPUT FINALE",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Black),
                color = TextPrimary,
                letterSpacing = 0.8.sp
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        EngravedHardwareDivider()
        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = "RISOLUZIONE",
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
            color = TextSecondary
        )
        Spacer(modifier = Modifier.height(6.dp))
        DotMatrixAmberDisplay(
            topText = "${specs.resolutionLabel} PX",
            bottomText = specs.formatBadge,
            textScale = 0.90f,
            modifier = Modifier
                .fillMaxWidth()
                .height(68.dp)
        )

        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "FRAME RATE",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(6.dp))
                DotMatrixAmberDisplay(
                    topText = specs.frameRateLabel,
                    bottomText = "COSTANTE",
                    textScale = 0.90f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(68.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "PROFONDITÀ COLORE",
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(6.dp))
                DotMatrixAmberDisplay(
                    topText = specs.colorDepthLabel,
                    bottomText = specs.colorSpaceBadge,
                    textScale = 0.90f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(68.dp)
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
    var lastHapticSpeed by remember { mutableDoubleStateOf(speed) }

    val frac = ((speed - StudioTimelineCore.MIN_SPEED) / (StudioTimelineCore.MAX_SPEED - StudioTimelineCore.MIN_SPEED))
        .toFloat()
        .coerceIn(0f, 1f)

    Column {
        CalibratedAnalogFader(
            fraction = frac,
            tickCount = 12,
            majorEvery = 4,
            enabled = true,
            height = 54.dp,
            onGestureStart = onGestureStart,
            onFractionChange = { f ->
                val raw = StudioTimelineCore.MIN_SPEED +
                    f * (StudioTimelineCore.MAX_SPEED - StudioTimelineCore.MIN_SPEED)
                val stepped = ((raw * 10.0).roundToInt() / 10.0)
                if (stepped != lastHapticSpeed) {
                    lastHapticSpeed = stepped
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onSpeedChange(stepped)
                }
            }
        )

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
private fun RackTactilePad(
    label: String,
    ledOn: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val padShape = remember { RoundedCornerShape(8.dp) }
    RecessedHardwareWell(
        cornerRadius = 10.dp,
        modifier = modifier.height(58.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(3.dp)
        ) {
            HardwareWellKey(
                cornerShape = padShape,
                enabled = true,
                ledState = ledOn,
                onClick = onClick,
                modifier = Modifier.fillMaxSize()
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Black,
                        letterSpacing = 0.7.sp
                    ),
                    color = Color(0xFFF3EFE9)
                )
            }
        }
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
