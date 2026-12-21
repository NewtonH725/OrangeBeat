package com.example.crossreel.desktop

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.example.crossreel.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.io.File
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

fun main() = application {
    val appIcon = remember {
        runCatching {
            DesktopPaths::class.java.classLoader.getResourceAsStream("icon.png")?.use { stream ->
                val skiaImage = org.jetbrains.skia.Image.makeFromEncoded(stream.readBytes())
                BitmapPainter(skiaImage.toComposeImageBitmap())
            }
        }.getOrNull()
    }

    Window(
        onCloseRequest = ::exitApplication,
        title = "Orange-Beat ${DesktopBuildConfig.VERSION_NAME} — Studio Desktop",
        icon = appIcon,
        state = rememberWindowState(width = 960.dp, height = 860.dp)
    ) {
        OrangeBeatDesktopTheme {
            Surface(
                modifier = Modifier.fillMaxSize(),
                color = AppBackground
            ) {
                var showSplash by remember { mutableStateOf(true) }
                LaunchedEffect(Unit) {
                    delay(1200)
                    showSplash = false
                }

                AnimatedContent(targetState = showSplash, label = "SplashTransition") { isSplash ->
                    if (isSplash) {
                        DesktopSplashScreen()
                    } else {
                        DesktopMainScreen(onRequestExit = ::exitApplication)
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopSplashScreen() {
    val splashBitmap = remember {
        runCatching {
            DesktopPaths::class.java.classLoader.getResourceAsStream("splash_logo.png")?.use { stream ->
                org.jetbrains.skia.Image.makeFromEncoded(stream.readBytes()).toComposeImageBitmap()
            }
        }.getOrNull()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (splashBitmap != null) {
                Image(
                    bitmap = splashBitmap,
                    contentDescription = "OrangeBeat Logo",
                    modifier = Modifier.size(220.dp)
                )
                Spacer(modifier = Modifier.height(20.dp))
            }
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = Color.White)) { append("ORANGE") }
                    withStyle(SpanStyle(color = FlameOrange)) { append("BEAT") }
                },
                fontWeight = FontWeight.Black,
                fontSize = 26.sp,
                letterSpacing = 4.sp
            )
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "STUDIO DESKTOP • ${DesktopBuildConfig.VERSION_NAME}",
                color = TextMuted,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp
            )
        }
    }
}

@Composable
private fun DesktopMainScreen(onRequestExit: () -> Unit) {
    val soundtracks = listOf("Rock", "Metal", "Techno", "Dubstep")
    val ffmpegAvailable = remember { FfmpegLocator.isAvailable() }

    var selectedOrientation by remember { mutableStateOf(OutputOrientation.PORTRAIT) }
    var selectedVideos by remember { mutableStateOf<List<File>>(emptyList()) }
    var totalUsableSourceMs by remember { mutableLongStateOf(0L) }
    var detectedOutputFps by remember { mutableIntStateOf(30) }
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

    var isProcessing by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("Pronto per il montaggio Desktop.") }
    var savedOutputFile by remember { mutableStateOf<File?>(null) }

    var pendingUpdate by remember { mutableStateOf<DesktopUpdateInfo?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var showShootingGuide by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var downloadedMb by remember { mutableFloatStateOf(0f) }
    var totalMb by remember { mutableFloatStateOf(0f) }
    var downloadFailed by remember { mutableStateOf(false) }
    var downloadAttempt by remember { mutableIntStateOf(0) }

    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    LaunchedEffect(Unit) {
        val candidate = DesktopAppUpdater.checkForUpdate()
        if (candidate != null) {
            pendingUpdate = candidate
            downloadFailed = false
            showUpdateDialog = true
        }
    }

    LaunchedEffect(pendingUpdate?.versionName, showUpdateDialog, downloadAttempt) {
        val update = pendingUpdate
        if (showUpdateDialog && update != null && !update.isReady && !downloadFailed) {
            downloadProgress = 0f
            downloadedMb = 0f
            totalMb = (update.expectedBytes / (1024f * 1024f)).coerceAtLeast(0f)
            val ok = DesktopAppUpdater.downloadUpdate(update) { downloaded, total ->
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
        }
    }

    if (showUpdateDialog && pendingUpdate != null) {
        val update = pendingUpdate!!
        AlertDialog(
            onDismissRequest = { showUpdateDialog = false },
            containerColor = SurfaceContainerHigh,
            titleContentColor = Color.White,
            textContentColor = Color(0xFFDADADA),
            title = {
                Text(
                    text = "Nuova versione disponibile (${update.versionName})",
                    fontWeight = FontWeight.Bold
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = when {
                            update.isReady -> "Aggiornamento scaricato e pronto per l'installazione."
                            downloadFailed -> "Download dell'aggiornamento non riuscito. Verifica la connessione e riprova."
                            else -> "Download dell'aggiornamento da GitHub Releases in corso..."
                        }
                    )
                    if (!update.isReady && !downloadFailed) {
                        if (totalMb > 0f) {
                            LinearProgressIndicator(
                                progress = { downloadProgress },
                                modifier = Modifier.fillMaxWidth(),
                                color = FlameOrange,
                                trackColor = Color(0xFF2E2E2E)
                            )
                            Text(
                                text = String.format(
                                    java.util.Locale.US,
                                    "%.1f / %.1f MB (%d%%)",
                                    downloadedMb,
                                    totalMb,
                                    (downloadProgress * 100f).toInt().coerceIn(0, 100)
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFDADADA)
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth(),
                                color = FlameOrange,
                                trackColor = Color(0xFF2E2E2E)
                            )
                        }
                    }
                    Text(
                        text = "Versione attuale: ${DesktopBuildConfig.VERSION_NAME}\nNuova versione: ${update.versionName}\nFile: ${update.installerFileName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = FlameOrange
                    )
                }
            },
            confirmButton = {
                when {
                    update.isReady -> {
                        Button(
                            onClick = {
                                val launched = DesktopAppUpdater.launchInstaller(update)
                                if (launched) {
                                    showUpdateDialog = false
                                    if (update.platform == TargetPlatform.WINDOWS) {
                                        onRequestExit()
                                    }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = FlameOrange)
                        ) {
                            Text("Installa", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                    downloadFailed -> {
                        Button(
                            onClick = {
                                downloadFailed = false
                                downloadAttempt++
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = FlameOrange)
                        ) {
                            Text("Riprova", color = Color.White, fontWeight = FontWeight.Bold)
                        }
                    }
                    else -> {
                        Button(
                            onClick = {},
                            enabled = false,
                            colors = ButtonDefaults.buttonColors(containerColor = FlameOrange)
                        ) {
                            Text("Download...", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showUpdateDialog = false }) {
                    Text("Continua con la versione attuale", color = Color(0xFFB0B0B0))
                }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 24.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = Color.White)) { append("ORANGE ") }
                        withStyle(SpanStyle(color = FlameOrange)) { append("BEAT") }
                    },
                    fontWeight = FontWeight.Black,
                    fontSize = 24.sp,
                    letterSpacing = 3.sp
                )
                Text(
                    text = "Studio di Montaggio Video AI • ${if (DesktopPaths.isWindows) "Windows" else "Ubuntu / Linux"}",
                    color = TextSecondary,
                    fontSize = 12.sp
                )
            }
            Surface(
                color = SurfaceContainerHigh,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, OutlineVariantColor)
            ) {
                Text(
                    text = DesktopBuildConfig.VERSION_NAME,
                    color = FlameOrange,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        if (!ffmpegAvailable) {
            Spacer(modifier = Modifier.height(12.dp))
            Surface(
                color = Color(0xFF4A1B0C),
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, FlameOrange),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = "Attenzione: FFmpeg/FFprobe non rilevato nel PATH. Installalo per abilitare analisi e rendering (es. sudo apt install ffmpeg su Ubuntu, oppure winget install Gyan.FFmpeg su Windows).",
                    color = Color(0xFFFFDBCC),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))

        // Formato & Clip
        Surface(
            color = SurfaceContainerLow,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, OutlineVariantColor),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text("FORMATO & CLIP", color = FlameOrange, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 1.sp)
                Spacer(modifier = Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutputOrientation.entries.forEach { orientation ->
                        val isSelected = orientation == selectedOrientation
                        Surface(
                            color = if (isSelected) PrimaryContainerColor else SurfaceContainer,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, if (isSelected) FlameOrange else OutlineVariantColor),
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = !isProcessing) { selectedOrientation = orientation }
                        ) {
                            Column(
                                modifier = Modifier.padding(vertical = 10.dp, horizontal = 12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(orientation.displayName, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text(orientation.resolutionLabel, color = if (isSelected) WarmAmber else TextMuted, fontSize = 11.sp)
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            scope.launch {
                                val picked = pickVideoFiles()
                                if (picked.isNotEmpty()) {
                                    statusText = "Analisi metadati clip in corso..."
                                    var extractedFps: Int? = null
                                    var usableAcc = 0L
                                    val valid = withContext(Dispatchers.IO) {
                                        picked.filter { file ->
                                            val probe = DesktopMediaAnalyzer.probeVideo(file)
                                            if (probe.durationMs >= AiDirectorCore.MIN_IMPORT_CLIP_DURATION_MS) {
                                                usableAcc += AiDirectorCore.computeUsableDurationMs(probe.durationMs)
                                                if (extractedFps == null && probe.fps != null) {
                                                    extractedFps = probe.fps
                                                }
                                                true
                                            } else false
                                        }
                                    }
                                    selectedVideos = valid
                                    totalUsableSourceMs = usableAcc
                                    detectedOutputFps = extractedFps ?: 30
                                    statusText = "${valid.size} clip pronte (${picked.size - valid.size} scartate < 1,5s)."
                                }
                            }
                        },
                        enabled = !isProcessing,
                        colors = ButtonDefaults.buttonColors(containerColor = FlameOrange),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Seleziona Clip Video", color = Color.White, fontWeight = FontWeight.Bold)
                    }

                    Text(
                        text = if (selectedVideos.isEmpty()) "Nessuna clip selezionata" else "${selectedVideos.size} clip (${totalUsableSourceMs / 1000}s utili)",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f)
                    )

                    OutlinedButton(
                        onClick = { showShootingGuide = true },
                        border = BorderStroke(1.dp, FlameOrange.copy(alpha = 0.6f)),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(ShootingGuideCore.BUTTON_LABEL_SHORT, color = FlameOrange, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    }
                }
            }
        }

        if (showShootingGuide) {
            val guideScroll = rememberScrollState()
            AlertDialog(
                onDismissRequest = { showShootingGuide = false },
                containerColor = SurfaceContainerHigh,
                titleContentColor = Color.White,
                textContentColor = Color(0xFFDADADA),
                modifier = Modifier.widthIn(max = 640.dp),
                title = {
                    Text(
                        text = ShootingGuideCore.SHEET_TITLE,
                        fontWeight = FontWeight.Black
                    )
                },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 480.dp)
                            .verticalScroll(guideScroll),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = ShootingGuideCore.SHEET_SUBTITLE,
                            color = TextSecondary,
                            fontSize = 13.sp
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(ShootingGuideCore.QUICK_SPECS) { spec ->
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = PrimaryContainerColor,
                                    border = BorderStroke(1.dp, FlameOrange.copy(alpha = 0.45f))
                                ) {
                                    Text(
                                        text = spec,
                                        color = FlameOrange,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = SurfaceContainer,
                            border = BorderStroke(1.dp, FlameOrange.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = ShootingGuideCore.AI_SHIELD_NOTE,
                                color = Color(0xFFFFD8C2),
                                fontSize = 12.sp,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                        Text(ShootingGuideCore.CLIP_PLAN_TITLE, color = FlameOrange, fontWeight = FontWeight.Black, fontSize = 12.sp)
                        Text(ShootingGuideCore.CLIP_PLAN_SUBTITLE, color = TextSecondary, fontSize = 12.sp)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = SurfaceContainer,
                            border = BorderStroke(1.dp, OutlineVariantColor),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                ShootingGuideCore.CLIP_PLAN_PRESETS.forEachIndexed { idx, preset ->
                                    if (idx > 0) {
                                        HorizontalDivider(color = OutlineVariantColor.copy(alpha = 0.55f))
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Surface(
                                            shape = RoundedCornerShape(8.dp),
                                            color = PrimaryContainerColor,
                                            border = BorderStroke(1.dp, FlameOrange.copy(alpha = 0.55f)),
                                            modifier = Modifier.width(50.dp)
                                        ) {
                                            Text(
                                                text = preset.reelDurationLabel,
                                                style = TabularNumberStyle.copy(fontSize = 13.sp, fontWeight = FontWeight.Black, color = FlameOrange),
                                                textAlign = TextAlign.Center,
                                                modifier = Modifier.padding(vertical = 6.dp)
                                            )
                                        }
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                                Text(preset.idealClipCount, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Black)
                                                Text("• ${preset.clipDurationRange}", color = WarmAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                            }
                                            Text(
                                                text = "${preset.totalRawFootage} • ${preset.directorSummary} (${preset.formatHint})",
                                                color = TextSecondary,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = SecondaryContainerColor.copy(alpha = 0.55f),
                            border = BorderStroke(1.dp, WarmAmber.copy(alpha = 0.45f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("📐 PERCHÉ FUNZIONA QUESTO SCHEMA", color = WarmAmber, fontSize = 10.sp, fontWeight = FontWeight.Black)
                                Text(ShootingGuideCore.CLIP_PLAN_RULE_NOTE, color = OnSecondaryContainerColor, fontSize = 11.sp)
                            }
                        }
                        Text("✅ COSA FARE", color = Color(0xFF4CAF50), fontWeight = FontWeight.Black, fontSize = 12.sp)
                        ShootingGuideCore.DO_TIPS.forEach { tip ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = SurfaceContainer,
                                border = BorderStroke(1.dp, OutlineVariantColor),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(tip.badge, color = Color(0xFF4CAF50), fontSize = 10.sp, fontWeight = FontWeight.Black)
                                    Text(tip.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    Text(tip.description, color = TextSecondary, fontSize = 12.sp)
                                }
                            }
                        }
                        Text("❌ COSA EVITARE", color = Color(0xFFFF7043), fontWeight = FontWeight.Black, fontSize = 12.sp)
                        ShootingGuideCore.DONT_TIPS.forEach { tip ->
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = SurfaceContainer,
                                border = BorderStroke(1.dp, OutlineVariantColor),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(tip.badge, color = Color(0xFFFF7043), fontSize = 10.sp, fontWeight = FontWeight.Black)
                                    Text(tip.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    Text(tip.description, color = TextSecondary, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = { showShootingGuide = false },
                        colors = ButtonDefaults.buttonColors(containerColor = FlameOrange)
                    ) {
                        Text("Ho capito", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Durata VU Meter
        Surface(
            color = SurfaceContainerLow,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, OutlineVariantColor),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                DesktopMixerKnobWithVuMeter(
                    selectedDuration = selectedDuration,
                    onDurationChange = { if (!isProcessing) selectedDuration = it },
                    range = 5..60,
                    enabled = !isProcessing
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Colonna Sonora, Color & VFX
        Surface(
            color = SurfaceContainerLow,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, OutlineVariantColor),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text("STILE REGIA AI", color = FlameOrange, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 1.sp)
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(DirectorStyle.entries) { style ->
                        FilterChip(
                            selected = style == selectedDirectorStyle,
                            onClick = { if (!isProcessing) selectedDirectorStyle = style },
                            label = { Text(style.chipLabel, fontWeight = FontWeight.Bold) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = selectedDirectorStyle.description,
                    color = TextMuted,
                    fontSize = 11.sp
                )

                Spacer(modifier = Modifier.height(14.dp))
                Text("COLONNA SONORA", color = FlameOrange, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 1.sp)
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(soundtracks) { genre ->
                        val active = genre == selectedSoundtrack
                        FilterChip(
                            selected = active,
                            onClick = { if (!isProcessing) selectedSoundtrack = genre },
                            label = { Text(genre, fontWeight = FontWeight.Bold) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text("COLOR GRADING", color = FlameOrange, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 1.sp)
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(ColorPreset.entries) { preset ->
                        FilterChip(
                            selected = preset == selectedColorPreset,
                            onClick = { if (!isProcessing) selectedColorPreset = preset },
                            label = { Text(preset.title) }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
                Text("EFFETTI VFX", color = FlameOrange, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 1.sp)
                Spacer(modifier = Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(VfxPreset.entries) { vfx ->
                        FilterChip(
                            selected = vfx == selectedVfxPreset,
                            onClick = { if (!isProcessing) selectedVfxPreset = vfx },
                            label = { Text(vfx.title) }
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Specifiche Output & Export
        Surface(
            color = SurfaceContainerLow,
            shape = RoundedCornerShape(20.dp),
            border = BorderStroke(1.dp, OutlineVariantColor),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text("SPECIFICHE OUTPUT", color = FlameOrange, fontWeight = FontWeight.Bold, fontSize = 12.sp, letterSpacing = 1.sp)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "${outputSpecs.formatBadge} • ${outputSpecs.resolutionLabel} • ${outputSpecs.frameRateLabel} • ${outputSpecs.colorDepthLabel} (${outputSpecs.colorSpaceBadge})",
                    color = TextSecondary,
                    fontSize = 13.sp
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(text = statusText, color = WarmAmber, fontSize = 13.sp, textAlign = TextAlign.Start)

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Button(
                        onClick = {
                            if (selectedVideos.isEmpty() || !ffmpegAvailable || isProcessing) return@Button
                            isProcessing = true
                            savedOutputFile = null

                            scope.launch {
                                try {
                                    statusText = "1/4 Analisi cinetica clip (SAD 64×64)..."
                                    val analysisSemaphore = Semaphore(3)
                                    val analyzed = withContext(Dispatchers.Default) {
                                        selectedVideos.map { file ->
                                            async {
                                                analysisSemaphore.withPermit {
                                                    val probe = DesktopMediaAnalyzer.probeVideo(file)
                                                    val analysis = DesktopMediaAnalyzer.analyzeMotionAndPeaks(file, probe.durationMs)
                                                    SharedVideoMetadata(
                                                        id = file.absolutePath,
                                                        durationMs = probe.durationMs,
                                                        motionScore = analysis.motionScore,
                                                        actionPeaks = analysis.actionPeaksMs,
                                                        motionTimeline = analysis.motionTimeline
                                                    )
                                                }
                                            }
                                        }.awaitAll()
                                    }

                                    val targetMs = selectedDuration * 1000L

                                    statusText = "2/4 Audio Engine v4 ($selectedSoundtrack)..."
                                    val audioSession = DesktopAudioManager.prepareSession(
                                        genreInput = selectedSoundtrack,
                                        targetDurationMs = targetMs
                                    )

                                    statusText = "3/4 Regia AI su ${audioSession.spec.id} (${audioSession.slicePlan.effectiveBpm} BPM)..."
                                    val plan = withContext(Dispatchers.Default) {
                                        AiDirectorCore().generateEditPlan(
                                            videos = analyzed,
                                            beatTimestamps = audioSession.slicePlan.beatTimestampsMs,
                                            targetDurationSec = selectedDuration,
                                            audioEnergyBuckets = audioSession.slicePlan.energyBuckets,
                                            directorStyle = selectedDirectorStyle
                                        )
                                    }

                                    statusText = "4/4 Rendering FFmpeg (${plan.size} tagli)..."
                                    val outFile = DesktopVideoEditor.executeEditPlan(
                                        videoFiles = selectedVideos,
                                        plan = plan,
                                        audioFile = audioSession.file,
                                        audioStartOffsetMs = audioSession.slicePlan.startOffsetMs,
                                        targetDurationMs = targetMs,
                                        outputFps = detectedOutputFps,
                                        colorPreset = selectedColorPreset,
                                        vfxPreset = selectedVfxPreset,
                                        outputOrientation = selectedOrientation
                                    )

                                    savedOutputFile = outFile
                                    statusText = "Completato! Salvato in: ${outFile.absolutePath}"
                                } catch (e: Exception) {
                                    statusText = "Errore montaggio: ${e.message}"
                                } finally {
                                    isProcessing = false
                                }
                            }
                        },
                        enabled = selectedVideos.isNotEmpty() && ffmpegAvailable && !isProcessing,
                        colors = ButtonDefaults.buttonColors(containerColor = FlameOrange),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f).height(48.dp)
                    ) {
                        if (isProcessing) {
                            CircularProgressIndicator(color = Color.White, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(if (isProcessing) "Elaborazione..." else "CREA REEL", color = Color.White, fontWeight = FontWeight.Black)
                    }

                    if (savedOutputFile != null) {
                        OutlinedButton(
                            onClick = { openInSystem(savedOutputFile!!) },
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("Apri Video", color = FlameOrange, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}

private suspend fun pickVideoFiles(): List<File> = withContext(Dispatchers.IO) {
    val chooser = JFileChooser().apply {
        dialogTitle = "Seleziona clip video (minimo 1,5s)"
        isMultiSelectionEnabled = true
        fileFilter = FileNameExtensionFilter("Video MP4 / MOV / MKV / AVI", "mp4", "mov", "mkv", "avi", "webm")
    }
    val result = chooser.showOpenDialog(null)
    if (result == JFileChooser.APPROVE_OPTION) {
        chooser.selectedFiles?.toList().orEmpty()
    } else {
        emptyList()
    }
}

private fun openInSystem(file: File) {
    runCatching {
        if (Desktop.isDesktopSupported()) {
            Desktop.getDesktop().open(file)
        } else if (!DesktopPaths.isWindows) {
            ProcessBuilder("xdg-open", file.absolutePath).start()
        }
    }
}
