package com.example.crossreel

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.crossreel.ui.theme.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            CrossReelTheme {
                var showSplash by remember { mutableStateOf(true) }

                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = if (showSplash) Color.Black else AppBackground
                ) {
                    LaunchedEffect(Unit) {
                        delay(2000L)
                        showSplash = false
                    }

                    if (showSplash) {
                        SplashScreen()
                    } else {
                        MainScreen()
                    }
                }
            }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_UI_HIDDEN) {
            StudioThumbnailLoader.clearCache()
        }
    }
}

@Composable
fun SplashScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Image(
                painter = painterResource(id = R.drawable.splash_logo),
                contentDescription = "OrangeBeat Logo",
                modifier = Modifier
                    .fillMaxWidth(0.65f)
                    .aspectRatio(1f)
            )

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = buildAnnotatedString {
                    withStyle(style = SpanStyle(color = Color.White)) {
                        append("ORANGE")
                    }
                    withStyle(style = SpanStyle(color = FlameOrange)) {
                        append("BEAT")
                    }
                },
                fontWeight = FontWeight.Black,
                fontSize = 22.sp,
                letterSpacing = 4.sp
            )
        }

        Text(
            text = BuildConfig.VERSION_NAME,
            color = TextMuted,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.sp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 32.dp)
        )
    }
}

@Composable
fun MainScreen(modifier: Modifier = Modifier) {
    val soundtracks = remember { listOf("Rock", "Metal", "Techno", "Dubstep") }

    var selectedOrientation by remember { mutableStateOf(OutputOrientation.PORTRAIT) }
    var selectedVideos by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var totalUsableSourceMs by remember { mutableLongStateOf(0L) }
    var detectedOutputFps by remember { mutableIntStateOf(OutputVideoSpecs.DEFAULT_OUTPUT_FPS) }
    var selectedDuration by remember { mutableIntStateOf(15) }
    var selectedDirectorStyle by remember { mutableStateOf(DirectorStyle.BALANCED) }
    var selectedSoundtrack by remember { mutableStateOf("Rock") }
    var selectedColorPreset by remember { mutableStateOf(ColorPreset.NONE) }
    var selectedVfxPreset by remember { mutableStateOf(VfxPreset.NONE) }

    val outputSpecs by remember(selectedOrientation, detectedOutputFps) {
        derivedStateOf {
            OutputVideoSpecs.from(
                orientation = selectedOrientation,
                detectedFps = detectedOutputFps
            )
        }
    }

    var savedVideoUri by remember { mutableStateOf<Uri?>(null) }
    var showShootingGuide by remember { mutableStateOf(false) }

    // Stato condiviso tra modalità AUTO e STUDIO DECK (cache ConcurrentHashMap 100% thread-safe)
    var isStudioMode by remember { mutableStateOf(false) }
    val analyzedVideoCache = remember { ConcurrentHashMap<Uri, VideoMetadata>() }
    var analyzedCacheVersion by remember { mutableIntStateOf(0) }
    var studioClips by remember { mutableStateOf<List<EditClipPlan>>(emptyList()) }
    var studioUndoStack by remember { mutableStateOf<List<List<EditClipPlan>>>(emptyList()) }
    var studioAudioSession by remember { mutableStateOf<AndroidAudioSession?>(null) }
    var studioAudioGenre by remember { mutableStateOf<String?>(null) }
    var studioAudioDurationSec by remember { mutableIntStateOf(-1) }
    var studioMusicVolume by remember { mutableFloatStateOf(1.0f) }
    var beatSnapEnabled by remember { mutableStateOf(true) }
    var isGenerating by remember { mutableStateOf(false) }
    var generationStatus by remember { mutableStateOf("") }

    fun recordStudioUndoCheckpoint() {
        if (studioClips.isEmpty()) return
        if (studioUndoStack.lastOrNull() == studioClips) return
        studioUndoStack = (studioUndoStack + listOf(studioClips)).takeLast(25)
    }

    fun updateStudioClips(newClips: List<EditClipPlan>, recordUndo: Boolean = true) {
        if (newClips == studioClips) return
        if (recordUndo) {
            recordStudioUndoCheckpoint()
        }
        studioClips = newClips
    }

    fun undoStudioClips() {
        val prev = studioUndoStack.lastOrNull() ?: return
        studioUndoStack = studioUndoStack.dropLast(1)
        studioClips = prev
    }

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    val view = LocalView.current

    var pendingUpdate by remember { mutableStateOf<AppUpdater.UpdateInfo?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var dismissedUpdateVersion by remember { mutableStateOf<String?>(null) }
    var lastUpdateCheckMs by remember { mutableLongStateOf(0L) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var isDownloadingUpdate by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var downloadedMb by remember { mutableFloatStateOf(0f) }
    var totalMb by remember { mutableFloatStateOf(0f) }
    var downloadFailed by remember { mutableStateOf(false) }
    var downloadAttempt by remember { mutableIntStateOf(0) }

    suspend fun runUpdateCheck() {
        if (isCheckingUpdate || isDownloadingUpdate || showUpdateDialog) return
        val now = System.currentTimeMillis()
        if (lastUpdateCheckMs > 0L && now - lastUpdateCheckMs < 60_000L) return
        isCheckingUpdate = true
        lastUpdateCheckMs = now
        try {
            val candidate = AppUpdater.checkForUpdate(context)
            if (candidate != null && candidate.versionName != dismissedUpdateVersion) {
                pendingUpdate = candidate
                downloadFailed = false
                showUpdateDialog = true
            }
        } finally {
            isCheckingUpdate = false
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                scope.launch { runUpdateCheck() }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(pendingUpdate?.versionName, showUpdateDialog, downloadAttempt) {
        val update = pendingUpdate
        if (showUpdateDialog && update != null && !update.isReady && !downloadFailed) {
            isDownloadingUpdate = true
            downloadProgress = 0f
            downloadedMb = 0f
            totalMb = (update.expectedBytes / (1024f * 1024f)).coerceAtLeast(0f)
            val ok = AppUpdater.downloadUpdate(update) { downloaded, total ->
                scope.launch(Dispatchers.Main) {
                    downloadedMb = downloaded / (1024f * 1024f)
                    if (total > 0L) {
                        totalMb = total / (1024f * 1024f)
                        downloadProgress = (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    }
                }
            }
            if (ok) {
                pendingUpdate = update.copy(isReady = true)
            } else {
                downloadFailed = true
            }
            isDownloadingUpdate = false
        }
    }

    if (showUpdateDialog && pendingUpdate != null) {
        val update = pendingUpdate!!
        UpdatePromptDialog(
            update = update,
            downloadFailed = downloadFailed,
            downloadProgress = downloadProgress,
            downloadedMb = downloadedMb,
            totalMb = totalMb,
            onInstall = {
                if (AppUpdater.installApk(context, update.apkFile)) {
                    showUpdateDialog = false
                }
            },
            onRetry = {
                downloadFailed = false
                downloadAttempt++
            },
            onDismiss = {
                dismissedUpdateVersion = update.versionName
                showUpdateDialog = false
            }
        )
    }

    if (showShootingGuide) {
        ShootingGuideBottomSheet(onDismiss = { showShootingGuide = false })
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetMultipleContents()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) {
            selectedVideos = uris
            totalUsableSourceMs = 0L
            detectedOutputFps = OutputVideoSpecs.DEFAULT_OUTPUT_FPS
            return@rememberLauncherForActivityResult
        }

        scope.launch(Dispatchers.IO) {
            var extractedFps: Int? = null
            var accumulatedUsableMs = 0L
            val validUris = uris.filter { uri ->
                val probe = AndroidMediaHelper.probeVideoMetadata(
                    context = context,
                    uri = uri,
                    detectFps = extractedFps == null
                ) ?: return@filter false

                if (probe.durationMs >= AiDirectorCore.MIN_IMPORT_CLIP_DURATION_MS) {
                    accumulatedUsableMs += AiDirector.computeUsableDurationMs(probe.durationMs)
                    if (!analyzedVideoCache.containsKey(uri)) {
                        analyzedVideoCache[uri] = VideoMetadata(
                            uri = uri,
                            durationMs = probe.durationMs,
                            hasAudio = probe.hasAudio
                        )
                    }
                    if (extractedFps == null && probe.fps != null) {
                        extractedFps = probe.fps
                    }
                    true
                } else {
                    false
                }
            }

            withContext(Dispatchers.Main) {
                if (validUris.size < uris.size) {
                    Toast.makeText(
                        context,
                        "Le clip inferiori a 1,5 secondi sono state scartate per garantire un montaggio di qualità.",
                        Toast.LENGTH_LONG
                    ).show()
                }
                selectedVideos = validUris
                totalUsableSourceMs = accumulatedUsableMs
                detectedOutputFps = extractedFps ?: OutputVideoSpecs.DEFAULT_OUTPUT_FPS
                analyzedCacheVersion++
                if (validUris.isEmpty() || studioClips.any { it.videoIndex !in validUris.indices }) {
                    studioClips = emptyList()
                    studioUndoStack = emptyList()
                }
            }
        }
    }

    DisposableEffect(isGenerating) {
        view.keepScreenOn = isGenerating
        onDispose {
            view.keepScreenOn = false
        }
    }

    fun buildCachedMetadataList(): List<VideoMetadata> =
        selectedVideos.map { uri ->
            analyzedVideoCache[uri] ?: VideoMetadata(uri = uri, durationMs = 5000L)
        }

    // Cache intelligente AI: esegue Motion (SAD) + ML Kit Pose in un singolo passaggio SOLO per video non analizzati
    suspend fun ensureEnrichedMetadata(
        uris: List<Uri>,
        onStatus: (String) -> Unit
    ): List<VideoMetadata> {
        val baseMeta = withContext(Dispatchers.IO) {
            uris.map { uri ->
                val existing = analyzedVideoCache[uri]
                if (existing != null && existing.durationMs > 0L) {
                    existing
                } else {
                    val probe = AndroidMediaHelper.probeVideoMetadata(context, uri)
                    VideoMetadata(
                        uri = uri,
                        durationMs = probe?.durationMs?.takeIf { it > 0L } ?: 5000L,
                        hasAudio = probe?.hasAudio ?: true
                    )
                }
            }
        }

        val missingToAnalyze = baseMeta.filter { meta ->
            val cached = analyzedVideoCache[meta.uri]
            cached == null || (cached.motionTimeline.isEmpty() && cached.poseSampledTimestampsMs == null)
        }

        if (missingToAnalyze.isNotEmpty()) {
            onStatus("ANALISI AI DEI VIDEO (MOTION & POSE)...")
            val motionAnalyzer = MotionAnalyzer()
            val analysisSemaphore = Semaphore(3)
            val sharedPoseDetector = createSingleImagePoseDetector()

            try {
                val newlyEnriched = coroutineScope {
                    missingToAnalyze.map { video ->
                        async {
                            analysisSemaphore.withPermit {
                                val analysis = motionAnalyzer.analyzeMotionAndPoseDetailed(
                                    context = context,
                                    videoUri = video.uri,
                                    durationMs = video.durationMs,
                                    poseDetector = sharedPoseDetector
                                )
                                video.copy(
                                    motionScore = analysis.globalMotionScore,
                                    actionPeaks = analysis.actionPeaksMs,
                                    motionTimeline = analysis.motionTimeline,
                                    subjectPresenceTimestampsMs = analysis.subjectTimestampsMs,
                                    poseSampledTimestampsMs = analysis.poseSampledTimestampsMs
                                )
                            }
                        }
                    }.awaitAll()
                }
                newlyEnriched.forEach { enriched ->
                    analyzedVideoCache[enriched.uri] = enriched
                }
                withContext(Dispatchers.Main) {
                    analyzedCacheVersion++
                }
            } finally {
                runCatching { sharedPoseDetector.close() }
            }
        }

        return baseMeta.map { analyzedVideoCache[it.uri] ?: it }
    }

    suspend fun prepareAiStudioDraft(
        onStatus: (String) -> Unit
    ): Pair<List<VideoMetadata>, AndroidAudioSession> {
        val enrichedMetadataList = ensureEnrichedMetadata(selectedVideos, onStatus)
        onStatus("ANALISI DROP & BEAT ON-DEVICE...")
        val targetDurationMs = selectedDuration * 1000L
        val audioSession = AndroidAudioEngine.prepareSession(
            context = context,
            genreInput = selectedSoundtrack,
            targetDurationMs = targetDurationMs
        )
        onStatus("CALCOLO TAGLI INTELLIGENTI...")
        val clips = AiDirector().generateEditPlanClips(
            videos = enrichedMetadataList,
            beatTimestamps = audioSession.slicePlan.beatTimestampsMs,
            targetDurationSec = selectedDuration,
            audioEnergyBuckets = audioSession.slicePlan.energyBuckets,
            directorStyle = selectedDirectorStyle
        )
        studioClips = clips
        studioUndoStack = emptyList()
        studioAudioSession = audioSession
        studioAudioGenre = selectedSoundtrack
        studioAudioDurationSec = selectedDuration
        return enrichedMetadataList to audioSession
    }

    fun launchStudioTask(
        initialStatus: String,
        settingsLabel: () -> String,
        editPlanJsonProvider: () -> String? = { null },
        clearSavedVideo: Boolean = true,
        block: suspend () -> Unit
    ) {
        if (isGenerating) return
        isGenerating = true
        if (clearSavedVideo) {
            savedVideoUri = null
        }
        generationStatus = initialStatus
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ErrorLogger.log(
                    context = context,
                    error = e,
                    settings = settingsLabel(),
                    editPlanJson = editPlanJsonProvider()
                )
                generationStatus = "ERRORE: ${e.message?.uppercase()}"
            } finally {
                isGenerating = false
            }
        }
    }

    // Inizializza la timeline manuale e mantiene sincronizzata la traccia audio in Studio Deck
    LaunchedEffect(isStudioMode, selectedVideos, selectedSoundtrack, selectedDuration) {
        if (isStudioMode && selectedVideos.isNotEmpty()) {
            if (studioClips.isEmpty()) {
                val baseMeta = withContext(Dispatchers.IO) {
                    selectedVideos.map { uri ->
                        analyzedVideoCache[uri] ?: run {
                            val probe = AndroidMediaHelper.probeVideoMetadata(context, uri)
                            VideoMetadata(
                                uri = uri,
                                durationMs = probe?.durationMs?.takeIf { it > 0L } ?: 5000L,
                                hasAudio = probe?.hasAudio ?: true
                            ).also { analyzedVideoCache[uri] = it }
                        }
                    }
                }
                studioClips = StudioTimelineCore.buildDefaultManualPlan(
                    sourceDurationsMs = baseMeta.map { it.durationMs },
                    targetDurationMs = selectedDuration * 1000L
                )
                analyzedCacheVersion++
            }
            val needsAudioRefresh = studioAudioSession == null ||
                studioAudioGenre != selectedSoundtrack ||
                studioAudioDurationSec != selectedDuration
            if (needsAudioRefresh) {
                studioAudioSession = AndroidAudioEngine.prepareSession(
                    context = context,
                    genreInput = selectedSoundtrack,
                    targetDurationMs = selectedDuration * 1000L
                )
                studioAudioGenre = selectedSoundtrack
                studioAudioDurationSec = selectedDuration
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(AppBackground)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(scrollState)
            .padding(horizontal = 20.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // APP HEADER M3 EXPRESSIVE
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = buildAnnotatedString {
                        withStyle(style = SpanStyle(color = Color.White)) {
                            append("ORANGE")
                        }
                        withStyle(style = SpanStyle(color = FlameOrange)) {
                            append("BEAT")
                        }
                    },
                    fontWeight = FontWeight.Black,
                    fontSize = 26.sp,
                    letterSpacing = 1.5.sp
                )
                Text(
                    text = "AI REEL STUDIO • ON-DEVICE",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextMuted,
                    letterSpacing = 1.sp
                )
            }

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = SurfaceContainerHigh,
                border = BorderStroke(1.dp, OutlineVariantColor)
            ) {
                Text(
                    text = BuildConfig.VERSION_NAME,
                    style = TabularNumberStyle.copy(fontSize = 11.sp, color = FlameOrange),
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        StudioModeSwitch(
            isStudioMode = isStudioMode,
            hasStudioDraft = studioClips.isNotEmpty(),
            onModeChange = { targetStudio -> isStudioMode = targetStudio }
        )

        Spacer(modifier = Modifier.height(20.dp))

        if (!isStudioMode) {
            AutoDeckContent(
                soundtracks = soundtracks,
                selectedOrientation = selectedOrientation,
                selectedVideos = selectedVideos,
                totalUsableSourceMs = totalUsableSourceMs,
                selectedDuration = selectedDuration,
                selectedDirectorStyle = selectedDirectorStyle,
                selectedSoundtrack = selectedSoundtrack,
                selectedColorPreset = selectedColorPreset,
                selectedVfxPreset = selectedVfxPreset,
                outputSpecs = outputSpecs,
                isGenerating = isGenerating,
                generationStatus = generationStatus,
                savedVideoUri = savedVideoUri,
                hasStudioDraft = studioClips.isNotEmpty(),
                onSelectOrientation = { selectedOrientation = it },
                onPickVideos = { launcher.launch("video/*") },
                onOpenShootingGuide = { showShootingGuide = true },
                onDurationChange = { selectedDuration = it },
                onSelectDirectorStyle = { selectedDirectorStyle = it },
                onSelectSoundtrack = { selectedSoundtrack = it },
                onSelectColorPreset = { selectedColorPreset = it },
                onSelectVfxPreset = { selectedVfxPreset = it },
                onGenerateReel = {
                    var lastPlanJson: String? = null
                    launchStudioTask(
                        initialStatus = "ESTRAZIONE METADATI CLIP...",
                        settingsLabel = {
                            "orientamento=${selectedOrientation.name}, regia=${selectedDirectorStyle.name}, clip=${selectedVideos.size}, durata=${selectedDuration}s, musica=$selectedSoundtrack, colore=${selectedColorPreset.name}, vfx=${selectedVfxPreset.name}"
                        },
                        editPlanJsonProvider = { lastPlanJson }
                    ) {
                        val (enrichedMetadataList, audioSession) = prepareAiStudioDraft { status ->
                            generationStatus = status
                        }
                        lastPlanJson = AiDirectorCore.toJsonString(studioClips)
                        generationStatus = "MONTAGGIO MEDIA3 IN CORSO..."
                        val finalVideoUri = VideoEditor(context).executeEditPlan(
                            videos = enrichedMetadataList,
                            clips = studioClips,
                            audioSource = audioSession.audioSource,
                            targetDurationMs = selectedDuration * 1000L,
                            colorPreset = selectedColorPreset,
                            vfxPreset = selectedVfxPreset,
                            outputOrientation = selectedOrientation,
                            musicVolume = studioMusicVolume
                        )
                        savedVideoUri = finalVideoUri
                        generationStatus = "REEL COMPLETATO CON SUCCESSO!"
                    }
                },
                onOpenAiPreviewInStudio = {
                    launchStudioTask(
                        initialStatus = "PREPARAZIONE ANTEPRIMA AI...",
                        settingsLabel = {
                            "studio_preview orientamento=${selectedOrientation.name}, regia=${selectedDirectorStyle.name}, clip=${selectedVideos.size}, durata=${selectedDuration}s"
                        },
                        clearSavedVideo = false
                    ) {
                        prepareAiStudioDraft { status -> generationStatus = status }
                        isStudioMode = true
                        generationStatus = ""
                        scrollState.animateScrollTo(0)
                    }
                },
                onOpenSavedVideo = { uri -> openVideo(context, uri) },
                onSwitchToStudio = {
                    isStudioMode = true
                    scope.launch { scrollState.animateScrollTo(0) }
                }
            )
        } else {
            val cachedMetaList = remember(selectedVideos, analyzedCacheVersion) {
                buildCachedMetadataList()
            }

            StudioDeckContent(
                selectedVideos = selectedVideos,
                videoMetadataList = cachedMetaList,
                clips = studioClips,
                canUndo = studioUndoStack.isNotEmpty(),
                audioSession = studioAudioSession,
                selectedSoundtrack = selectedSoundtrack,
                selectedOrientation = selectedOrientation,
                selectedColorPreset = selectedColorPreset,
                selectedVfxPreset = selectedVfxPreset,
                selectedDurationSec = selectedDuration,
                beatSnapEnabled = beatSnapEnabled,
                musicVolume = studioMusicVolume,
                outputSpecs = outputSpecs,
                isGenerating = isGenerating,
                generationStatus = generationStatus,
                savedVideoUri = savedVideoUri,
                onPickVideos = { launcher.launch("video/*") },
                onGenerateAiDraft = {
                    launchStudioTask(
                        initialStatus = "GENERAZIONE TAGLI AI IN STUDIO...",
                        settingsLabel = { "studio_ai_draft clip=${selectedVideos.size}, durata=${selectedDuration}s" },
                        clearSavedVideo = false
                    ) {
                        prepareAiStudioDraft { status -> generationStatus = status }
                        generationStatus = ""
                    }
                },
                onRecordUndoCheckpoint = { recordStudioUndoCheckpoint() },
                onClipsChanged = { newClips, recordUndo -> updateStudioClips(newClips, recordUndo) },
                onUndo = { undoStudioClips() },
                onToggleBeatSnap = { beatSnapEnabled = !beatSnapEnabled },
                onCycleMusicVolume = {
                    studioMusicVolume = when {
                        studioMusicVolume > 0.9f -> 0.75f
                        studioMusicVolume > 0.65f -> 0.50f
                        studioMusicVolume > 0.35f -> 0.25f
                        else -> 1.0f
                    }
                },
                onExportReel = {
                    val exportPlanJson = AiDirectorCore.toJsonString(studioClips)
                    launchStudioTask(
                        initialStatus = "MONTAGGIO STUDIO MEDIA3 IN CORSO...",
                        settingsLabel = {
                            "studio_export orientamento=${selectedOrientation.name}, clips=${studioClips.size}, musica=$selectedSoundtrack"
                        },
                        editPlanJsonProvider = { exportPlanJson }
                    ) {
                        val metadataForExport = buildCachedMetadataList()
                        val effectiveTargetMs = StudioTimelineCore.totalTimelineDurationMs(studioClips)
                            .coerceAtLeast(selectedDuration * 1000L)
                        val activeAudio = studioAudioSession ?: AndroidAudioEngine.prepareSession(
                            context = context,
                            genreInput = selectedSoundtrack,
                            targetDurationMs = effectiveTargetMs
                        ).also {
                            studioAudioSession = it
                            studioAudioGenre = selectedSoundtrack
                            studioAudioDurationSec = selectedDuration
                        }

                        val finalVideoUri = VideoEditor(context).executeEditPlan(
                            videos = metadataForExport,
                            clips = studioClips,
                            audioSource = activeAudio.audioSource,
                            targetDurationMs = effectiveTargetMs,
                            colorPreset = selectedColorPreset,
                            vfxPreset = selectedVfxPreset,
                            outputOrientation = selectedOrientation,
                            musicVolume = studioMusicVolume
                        )
                        savedVideoUri = finalVideoUri
                        generationStatus = "REEL STUDIO ESPORTATO!"
                    }
                },
                onOpenSavedVideo = { uri -> openVideo(context, uri) }
            )
        }
    }
}

private fun openVideo(context: Context, videoUri: Uri) {
    try {
        val contentUri = if (videoUri.scheme == "file" || videoUri.scheme == null) {
            val filePath = videoUri.path ?: videoUri.schemeSpecificPart
            val file = File(filePath)
            if (!file.exists()) {
                Toast.makeText(context, "File video non trovato", Toast.LENGTH_SHORT).show()
                return
            }
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
        } else {
            videoUri
        }

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "video/mp4")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            clipData = ClipData.newRawUri(null, contentUri)
        }

        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            val fallbackIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "video/*")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                clipData = ClipData.newRawUri(null, contentUri)
            }
            val chooser = Intent.createChooser(fallbackIntent, "Apri video con").apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(chooser)
        }
    } catch (e: Exception) {
        Log.e("MainActivity", "Errore durante l'apertura del video", e)
        Toast.makeText(context, "Impossibile aprire il video: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}
