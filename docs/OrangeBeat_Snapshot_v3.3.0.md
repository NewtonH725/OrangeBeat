# ORANGE-BEAT (`v3.3.0`) — Snapshot Tecnico Completo del Codice e delle Logiche

> **Versione Corrente:** `v3.3.0` (`versionCode = 30300`) — definita in [`app/build.gradle.kts`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/app/build.gradle.kts#L14-L23) (Single Source of Truth anche per `:desktop`).  
> **Root Project Name & Namespace:** `CrossReel` / `com.example.crossreel`.  
> **Architettura:** Multi-modulo Gradle (`:shared`, `:app`, `:desktop`) **100% On-Device & Offline** per analisi video/audio, regia e rendering (unica chiamata di rete: controllo OTA opzionale su GitHub Releases `NewtonH725/OrangeBeat`).  
> **Piattaforme Target:** Android nativo (`minSdk = 35`, `targetSdk = 37`, `compileSdk = 37`) + Desktop Compose Multiplatform (`Ubuntu/Linux .deb` e `Windows .exe/.msi`).

---

## 1. Mappa Completa dei Moduli e dei File Sorgente

### 1.1 Configurazione Build & Toolchain
- [`settings.gradle.kts`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/settings.gradle.kts): include `:shared`, `:app`, `:desktop`. Repository: `google()`, `mavenCentral()`, `jitpack.io`.
- [`gradle/libs.versions.toml`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/gradle/libs.versions.toml):
  - AGP `9.4.1`, Kotlin `2.2.10`, Compose BOM `2026.02.01`, Compose Multiplatform `1.12.2`, Coroutines `1.10.1`.
  - *(Nota: nel catalog compaiono `generativeai = "0.9.0"` e `ffmpegKit = "6.0-2"`, e in `app/libs/` sono presenti `ffmpeg-kit.aar`, `ffmpeg-kit-full-6.0.LTS.aar`, `TarsosDSP-2.4.jar`, ma nessuno di questi è dichiarato nelle `dependencies` di `app/build.gradle.kts`, `shared/build.gradle.kts` o `desktop/build.gradle.kts`.)*
- [`app/build.gradle.kts`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/app/build.gradle.kts):
  - JVM Target `17`, `buildFeatures { compose = true; buildConfig = true }`.
  - Dipendenze attive: `:shared`, Compose BOM + Material3/UI/Activity Compose `1.8.0`, `core-ktx 1.10.1`, `lifecycle-runtime-ktx 2.6.1`, Media3 `1.4.1` (`media3-transformer`, `media3-effect`, `media3-common`), ML Kit `com.google.mlkit:pose-detection:17.0.0`.
  - `archivesName`: `OrangeBeat-v$versionMajor.$versionMinor.$versionPatch-android`.
  - Debug keystore override via env `ANDROID_DEBUG_KEYSTORE_PATH` per compatibilità OTA.
- [`shared/build.gradle.kts`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/shared/build.gradle.kts):
  - Kotlin JVM 17, `kotlinx-coroutines-core`, `junit` (zero dipendenze Android/Compose).
- [`desktop/build.gradle.kts`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/desktop/build.gradle.kts):
  - Task `generateDesktopBuildInfo`: legge via regex `versionMajor`, `versionMinor`, `versionPatch` da `app/build.gradle.kts` e genera `com.example.crossreel.desktop.DesktopBuildConfig` (`VERSION_NAME`, `VERSION_CODE`, `NUMERIC_VERSION`).
  - `sourceSets.main.resources`: riusa direttamente `app/src/main/res/raw/*.mp3` senza duplicare le tracce.
  - Dipendenze: `:shared`, `compose.desktop.currentOs`, `compose.material3`, `compose.foundation`, `compose.ui`, `kotlinx-coroutines-core`, `kotlinx-coroutines-swing`, `org.json:json:20240303`.
  - `mainClass`: `com.example.crossreel.desktop.MainKt`; `nativeDistributions`: `Deb`, `Msi`, `Exe`, `packageName = "OrangeBeat"` (Linux: `"orangebeat"`).

### 1.2 Inventario Completo File Kotlin / GLSL / XML

| Modulo | File | Package / Path | Ruolo Principale |
| :--- | :--- | :--- | :--- |
| `:shared` | [`AiDirectorCore.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/shared/src/main/kotlin/com/example/crossreel/AiDirectorCore.kt) | `com.example.crossreel` | Regia AI, Virtual Sub-Clipping (>12s), Wave Pacing, Speed-Ramp, anti-ripetizione |
| `:shared` | [`AudioCatalogCore.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/shared/src/main/kotlin/com/example/crossreel/AudioCatalogCore.kt) | `com.example.crossreel` | Enum `MusicGenre`, catalogo 16 tracce `AudioCatalogCore`, `ShuffleBagSelector` |
| `:shared` | [`OnsetAudioAnalyzerCore.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/shared/src/main/kotlin/com/example/crossreel/OnsetAudioAnalyzerCore.kt) | `com.example.crossreel` | Audio Engine v4 DSP: dual-band flux, Drop Scanner, BPM autocorrelazione, beat grid, energy buckets |
| `:shared` | [`MotionSadCore.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/shared/src/main/kotlin/com/example/crossreel/MotionSadCore.kt) | `com.example.crossreel` | Calcolo SAD Active-Block (top 25% di 64 blocchi 8×8 su frame 64×64) |
| `:shared` | [`ColorPreset.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/shared/src/main/kotlin/com/example/crossreel/ColorPreset.kt) | `com.example.crossreel` | 9 preset colore + matrici 4×4 column-major per Media3 / FFmpeg |
| `:shared` | [`DirectorStyle.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/shared/src/main/kotlin/com/example/crossreel/DirectorStyle.kt) | `com.example.crossreel` | Enum `DirectorStyle` (`BALANCED`, `ADRENALINE`) |
| `:shared` | [`OutputOrientation.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/shared/src/main/kotlin/com/example/crossreel/OutputOrientation.kt) | `com.example.crossreel` | Enum `OutputOrientation` (`PORTRAIT` 9:16, `LANDSCAPE` 16:9) + `OutputVideoSpecs` |
| `:shared` | [`VfxPreset.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/shared/src/main/kotlin/com/example/crossreel/VfxPreset.kt) | `com.example.crossreel` | Enum `VfxPreset` (`NONE`, `FLASH`, `OLD_FILM`, `TV_GLITCH`) |
| `:shared` | [`ReleaseUpdaterCore.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/shared/src/main/kotlin/com/example/crossreel/ReleaseUpdaterCore.kt) | `com.example.crossreel` | Client GitHub Releases OTA cross-platform (`TargetPlatform`, semver, download atomico) |
| `:app` | [`MainActivity.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/app/src/main/java/com/example/crossreel/MainActivity.kt) | `com.example.crossreel` | UI Compose M3 Expressive, `SplashScreen`, `MainScreen`, fader, orchestratore 4 step |
| `:app` | [`MixerKnob.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/app/src/main/java/com/example/crossreel/MixerKnob.kt) | `com.example.crossreel` | `MixerKnobWithVuMeter`: quadrante VU meter analogico Canvas zero-allocation |
| `:app` | [`AiDirector.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/app/src/main/java/com/example/crossreel/AiDirector.kt) | `com.example.crossreel` | Wrapper Android su `AiDirectorCore` con `VideoMetadata(Uri)` + serializzazione JSON |
| `:app` | [`AndroidAudioEngine.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/app/src/main/java/com/example/crossreel/AndroidAudioEngine.kt) | `com.example.crossreel` | Shuffle-Bag su `SharedPreferences` + decodifica `MediaExtractor`/`MediaCodec` -> `OnsetAudioAnalyzerCore` |
| `:app` | [`AudioSource.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/app/src/main/java/com/example/crossreel/AudioSource.kt) | `com.example.crossreel` | Sealed class `AudioSource.RawResource(resId, trackId, startOffsetMs)` |
| `:app` | [`MotionAnalyzer.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/app/src/main/java/com/example/crossreel/MotionAnalyzer.kt) | `com.example.crossreel` | Campionamento `64×64` via `MediaMetadataRetriever` + `MotionSadCore` |
| `:app` | [`PoseActionFinder.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/app/src/main/java/com/example/crossreel/PoseActionFinder.kt) | `com.example.crossreel` | Campionamento `480×270` + ML Kit Pose Detection (ΔY anche/spalle) + picchi locali |
| `:app` | [`VideoEditor.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/app/src/main/java/com/example/crossreel/VideoEditor.kt) | `com.example.crossreel` | Pipeline Media3 `Transformer` (Composition, Effects, Flash, Export in `Movies`) |
| `:app` | [`KenBurnsEffect.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/app/src/main/java/com/example/crossreel/KenBurnsEffect.kt) | `com.example.crossreel` | `KenBurnsMatrix`: `MatrixTransformation` zoom `1.0x -> 1.15x` con `firstPtsUs` relativo |
| `:app` | [`VfxEffect.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/app/src/main/java/com/example/crossreel/VfxEffect.kt) | `com.example.crossreel` | `VfxEffect` / `VfxShaderProgram` (`BaseGlShaderProgram`, `GlProgram`, `uTime` relativo) |
| `:app` | [`VolumeAudioProcessor.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/app/src/main/java/com/example/crossreel/VolumeAudioProcessor.kt) | `com.example.crossreel` | `BaseAudioProcessor` PCM 16-bit: fade-in 25ms + fade-out quadratico finale |
| `:app` | [`AppUpdater.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/app/src/main/java/com/example/crossreel/AppUpdater.kt) | `com.example.crossreel` | OTA Android via `ReleaseUpdaterCore` + `FileProvider` installazione APK |
| `:app` | [`ErrorLogger.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/app/src/main/java/com/example/crossreel/ErrorLogger.kt) | `com.example.crossreel` | Logger persistente in `Documents/orangebeat_errors.txt` (cap 512 KB) |
| `:app` | [`Color.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/app/src/main/java/com/example/crossreel/ui/theme/Color.kt), [`Theme.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/app/src/main/java/com/example/crossreel/ui/theme/Theme.kt), [`Type.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/app/src/main/java/com/example/crossreel/ui/theme/Type.kt) | `com.example.crossreel.ui.theme` | Design System Material 3 Expressive Dark OLED/Charcoal |
| `:app` | [`vertex_shader.glsl`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/app/src/main/assets/vertex_shader.glsl), [`old_film_shader.glsl`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/app/src/main/assets/old_film_shader.glsl), [`tv_glitch_shader.glsl`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/app/src/main/assets/tv_glitch_shader.glsl) | `assets/` | Shader GLSL ES 2.0 (`#version 100`) per `OLD_FILM` e `TV_GLITCH` |
| `:desktop` | [`Main.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/desktop/src/main/kotlin/com/example/crossreel/desktop/Main.kt) | `com.example.crossreel.desktop` | Entry point Desktop Compose (`960×860 dp`), Splash, `DesktopMainScreen`, pipeline 4 step |
| `:desktop` | [`DesktopMixerKnob.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/desktop/src/main/kotlin/com/example/crossreel/desktop/DesktopMixerKnob.kt) | `com.example.crossreel.desktop` | VU Meter Studio + preset rapidi (`15/30/45/60s`) + Fader 3D (click/drag/scroll) |
| `:desktop` | [`DesktopAudioManager.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/desktop/src/main/kotlin/com/example/crossreel/desktop/DesktopAudioManager.kt) | `com.example.crossreel.desktop` | Estrazione MP3 in `bundled_audio/v4/`, Shuffle-Bag `.properties`, decodifica FFmpeg -> `OnsetAudioAnalyzerCore` |
| `:desktop` | [`DesktopMediaAnalyzer.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/desktop/src/main/kotlin/com/example/crossreel/desktop/DesktopMediaAnalyzer.kt) | `com.example.crossreel.desktop` | `ffprobe` metadata + `ffmpeg` 64×64 RGB24 -> `MotionSadCore` + picchi SAD locali |
| `:desktop` | [`DesktopVideoEditor.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/desktop/src/main/kotlin/com/example/crossreel/desktop/DesktopVideoEditor.kt) | `com.example.crossreel.desktop` | Costruzione grafo `ffmpeg -filter_complex` + export `libx264` CRF 19 / `aac` 192k |
| `:desktop` | [`DesktopAppUpdater.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/desktop/src/main/kotlin/com/example/crossreel/desktop/DesktopAppUpdater.kt) | `com.example.crossreel.desktop` | OTA Desktop (`.deb`/`.AppImage` su Linux, `.exe`/`.msi` su Windows) |
| `:desktop` | [`DesktopPaths.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/desktop/src/main/kotlin/com/example/crossreel/desktop/DesktopPaths.kt) | `com.example.crossreel.desktop` | Directory cross-platform (`LOCALAPPDATA` / `XDG_DATA_HOME` / `~/Videos/OrangeBeat`) |
| `:desktop` | [`FfmpegLocator.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/desktop/src/main/kotlin/com/example/crossreel/desktop/FfmpegLocator.kt) | `com.example.crossreel.desktop` | Ricerca binari `ffmpeg` e `ffprobe` (app dir, `PATH`, fallback standard OS) |
| `:desktop` | [`DesktopTheme.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/desktop/src/main/kotlin/com/example/crossreel/desktop/DesktopTheme.kt) | `com.example.crossreel.desktop` | Tema M3 Expressive Dark speculare ad Android |

---

## 2. Modulo `:shared` — Logiche Core, Algoritmi e Modelli Dati

### 2.1 Catalogo Audio Offline & Shuffle-Bag (`AudioCatalogCore.kt`)
Quattro generi (`MusicGenre`), 4 tracce da ~60s per genere (`16` MP3 totali in `app/src/main/res/raw/`):

| Genere (`key`) | ID Tracce & BPM Nominali (`nominalBpm`) |
| :--- | :--- |
| `ROCK` (`"Rock"`) | `rock_01` (150), `rock_02` (144), `rock_03` (150), `rock_04` (150) |
| `METAL` (`"Metal"`) | `metal_01` (172), `metal_02` (150), `metal_03` (141), `metal_04` (160) |
| `TECHNO` (`"Techno"`) | `techno_01` (140), `techno_02` (137), `techno_03` (140), `techno_04` (140) |
| `DUBSTEP` (`"Dubstep"`) | `dubstep_01` (141), `dubstep_02` (141), `dubstep_03` (140), `dubstep_04` (140) |

- `MusicGenre.fromInput(raw)`: fallback su `MusicGenre.TECHNO`.
- `ShuffleBagSelector.selectNextTrack(genre, currentBagIds, lastPickedId, random)`:
  - Filtra `currentBagIds` sugli ID validi del genere.
  - Se il mazzo è vuoto, rimescola tutte le tracce del genere; se la prima estratta coincide con `lastPickedId`, la scambia con un altro indice casuale `1 until size` per impedire ripetizioni consecutive anche al cambio di mazzo.
  - Ritorna `ShufflePickResult(track, remainingBagIds, lastPickedId)`.

### 2.2 Motore DSP Audio Engine v4 (`OnsetAudioAnalyzerCore.kt`)
Costanti: `FRAME_MS = 25` (40 fps di analisi audio), `ENERGY_BUCKET_MS = 500L`, `FRAMES_PER_BUCKET = 20`.

1. **Estrazione Feature per Frame (`FeatureAccumulator`)**:
   - Supporta `feedPcmChunk(bytes)` (16-bit Little-Endian) e `feedShortBuffer(shorts)`.
   - Downmix multi-canale a mono per media aritmetica (`channelAcc / safeChannels`).
   - Tre filtri IIR passa-basso del 1° ordine per campione `x` su `safeRate` (clamped `8000..192000`):
     - `a45 = min(0.5, 2π·45/Fs)`, `a150 = min(0.5, 2π·150/Fs)`, `a1800 = min(0.8, 2π·1800/Fs)`.
     - Banda **Broadband**: `x`
     - Banda **Low-Kick (45–150 Hz)**: `kick = lpf150 - lpf45`
     - Banda **Pick/Snare Transient (>1800 Hz)**: `trans = x - lpf1800`
   - Ogni `samplesPerFrame = max(1, (safeRate * 25) / 1000)` accumula gli RMS di ciascuna delle 3 bande in `broadbandList`, `kickList`, `transList`.

2. **Pipeline `buildOptimalSlicePlan(accumulator, targetDurationMs, nominalBpm = 136, variationSeed = 0)`**:
   - Se `numFrames < 40` (< 1s): usa `fallbackPlan` (beat regolari a `foldToHighOctave(nominalBpm).coerceIn(126, 170)`, `startOffsetMs = 0L`, energy buckets `0.85f`).
   - **Step 1 — Dual-Band Onset Flux**:
     - Differenze positive frame-to-frame `kickFlux[i] = max(0, kick[i] - kick[i-1])`, `transFlux[i] = max(0, trans[i] - trans[i-1])`.
     - Normalizzazione al 95° percentile (`k95 = max(1f, p95(kickFlux))`, `t95 = max(1f, p95(transFlux))`), cap a `2.0f`:
       $$\text{onset}[i] = 0.62 \cdot \min\left(2, \frac{\text{kickFlux}[i]}{k_{95}}\right) + 0.38 \cdot \min\left(2, \frac{\text{transFlux}[i]}{t_{95}}\right)$$
   - **Step 2 — Best-Window Drop Scanner (`selectBestWindowStartFrame`)**:
     - Scansiona finestre lunghe `targetFrames` a passo `step = 10` (`250 ms`).
     - Se `earlyRms` nei primi `min(60, targetFrames)` frame (`1.5 s`) è `< meanRms * 0.82` -> `introPenalty = 0.35`, altrimenti `1.0`.
     - Conta i blocchi interni da `40` frame (`1 s`) con RMS medio `< meanRms * 0.58` (`lowSecs`) -> `dipPenalty = 1.0 / (1.0 + lowSecs * 0.85)`.
     - `score = meanOnset * sqrt(max(1.0, meanRms)) * introPenalty * dipPenalty`.
     - Tiene i candidati `>= maxScore * 0.92` separati da almeno `140` frame (`3.5 s`) e seleziona indice `variationSeed mod filtered.size`.
     - **Snap Pre-Attacco**: nei primi `24` frame (`600 ms`) cerca il primo frame `>= maxEarly * 0.70f` e anticipa di `15 ms`: `startOffsetMs = (alignedStartFrame * 25 - 15).coerceIn(0L, maxValidStartMs)`.
   - **Step 3 — Octave-Aware Autocorrelation BPM (`estimateOctaveAwareBpm`)**:
     - Lag `13..21` frame (~184..114 BPM) sulla finestra `[winStartFrame, winEndFrame)`.
     - Moltiplica la correlazione per un prior gaussiano attorno a `nominalLag`: `1.0 + 0.12 * exp(-(lag - nominalLag)^2 / (2 * 1.5^2))`.
     - Raffinamento parabolico sub-frame sul lag vincente (`delta = (0.5 * (y1 - y3) / denom).coerceIn(-0.5, 0.5)`).
     - `foldToHighOctave(round(60000 / (refinedLag * 25))).coerceIn(118, 176)`.
   - **Step 4 — Phase-Locked Beat Grid (`buildPhaseLockedBeatGrid`)**:
     - `stepFrames = max(1, round(beatPeriodMs / 25))`.
     - Sceglie la fase `0 until stepFrames` che massimizza la somma di `onset[winStartFrame + phase + k * stepFrames]`.
     - `snapThreshold = max(0.15, winMeanOnset * 1.15)`. Per ogni beat teorico, cerca il massimo locale di `onset` in `[centerFrame - 2, centerFrame + 2]` (±50 ms); se `>= snapThreshold`, aggancia il timestamp a quel transiente.
     - Impone distanza minima tra beat consecutivi `>= 180L ms`.
   - **Step 5 — Energy Buckets 500 ms (`computeEnergyBuckets`)**:
     - Per ciascun bucket di `20` frame (`500 ms`): `score = 0.55 * (avgRms / 8000).coerceIn(0, 1.5) + 0.45 * avgOnset.coerceIn(0, 1.5)`.
     - Normalizzati sul min/max della finestra nell'intervallo `[0.35f, 1.0f]` (o `0.85f` piatto se `maxVal - minVal < 0.05f`).

### 2.3 Analisi Cinetica Active-Block SAD (`MotionSadCore.kt`)
Costanti: `FRAME_WIDTH = 64`, `FRAME_HEIGHT = 64`, `FRAME_RGB_BYTES = 12288`, `BLOCK_SIZE = 8`, `BLOCKS_PER_AXIS = 8`, `TOTAL_BLOCKS = 64`, `TOP_ACTIVE_BLOCKS = 16`, `PIXELS_PER_BLOCK = 64`.
- Divide ogni coppia di frame consecutivi in **64 blocchi 8×8**.
- Per ogni blocco accumula la somma delle differenze assolute sui 3 canali R, G, B (`computePairActiveMeanRgb24` per Desktop, `computePairActiveMeanArgb` per Android), poi divide per `64 * 3.0`.
- Ordina i 64 blocchi e calcola la media solo dei **top 16 blocchi (top 25%)**: in questo modo soggetti attivi su sfondo statico (es. riprese da treppiede) mantengono un punteggio alto.
- Normalizzazione: `((activeMean - 5.0) / 43.0).toFloat().coerceIn(0f, 1f)`.
- Produce sia lo score globale (`computeActiveBlockScoreFrom*`) sia la curva temporale `List<MotionTimelineSample(timeMs, score)>` (`computeTimelineFrom*`) con `midTimeMs = (t_i + t_{i+1}) / 2`.

### 2.4 Motore di Regia `AiDirectorCore.kt`
Modelli:
- `EditClipPlan(videoIndex: Int, startTimeMs: Long, endTimeMs: Long, speed: Double, section: String)`
- `SharedVideoMetadata(id: String, durationMs: Long, motionScore: Float, actionPeaks: List<Long>, motionTimeline: List<MotionTimelineSample>)`
- `MusicSection`: `INTRO(0..0.15)`, `BUILDUP(0.15..0.35)`, `DROP(0.35..0.60)`, `BREAKDOWN(0.60..0.75)`, `CLIMAX(0.75..1.00)`.

Costanti di regia:
- `BIN_SIZE_MS = 100L`, `MIN_CUT_TIMELINE_MS = 380L`, `MIN_SOURCE_SPAN_MS = 260L`.
- Virtual Sub-Clipping: `LONG_CLIP_THRESHOLD_MS = 12_000L`, `TARGET_VIRTUAL_SCENE_MS = 9_000L`, `MIN_VIRTUAL_SCENE_MS = 5_500L`, `MAX_VIRTUAL_SCENE_MS = 11_500L`, `REGIME_JUMP_THRESHOLD = 0.14f`.
- Classificazione scene: `DEAD_MOTION_THRESHOLD = 0.025f`, `CALM_ALIVE_MAX_SCORE = 0.40f`.
- Intermezzi calmi `BALANCED`: `MIN_CALM_CUT_TIMELINE_MS = 1550L`, `MAX_CALM_CUT_TIMELINE_MS = 2550L`.

Logica passo-passo di `generateEditPlan(...)`:
1. **Bound Utili (`computeUsableBounds`)**: margine `min(5% * durationMs, 500L)` a inizio e fine se `uEnd - uStart >= 1500L`, altrimenti `0..durationMs`.
2. **Virtual Sub-Clipping (`buildVirtualScenes`)**:
   - Se `video.durationMs > 12_000L` e `usableSpan >= 11_000L`, suddivide la clip in `VirtualScene`:
     - Cerca nella `motionTimeline` ordinata punti di taglio nella finestra `[cur + 5500, min(cur + 11500, bounds.last - 5500)]` dove il salto tra la media dei 2 campioni a sinistra e dei 2 a destra è massimo; se `bestJump >= 0.14f` taglia lì, altrimenti divide uniformemente verso `9000ms`.
   - Per ciascuna `VirtualScene` calcola `localScore` (media campioni interni o campione più vicino o `video.motionScore`), `isDeadStatic = localScore < 0.025f`, `isAliveCalm = localScore in 0.025f..0.40f`. I picchi `actionPeaks` della scena sono mantenuti solo se `localScore >= 0.32f` e interni con margine `150ms`.
3. **Classificazione & Cooldown**:
   - `coverageRatio = totalUsableMs / targetMs`. `isScarceFootage = coverageRatio < 1.10f`, `isVeryScarceFootage = coverageRatio < 0.70f`.
   - `sceneMotionRank`: `0.65f * rankNorm + 0.35f * valueNorm` tra tutte le scene virtuali (1.0f se `sceneCount == 1`).
   - `fullCooldownSize`: `0` (<=1 scena), `1` (2 scene), `2` (3-4 scene), `min(sceneCount - 2, max(3, sceneCount * 2 / 3))` (>=5 scene).
4. **Loop Timeline (`while (targetMs - currentTimelineMs >= 150L)`)**:
   - Avanza `beatIdx` finché `beatTimestamps[beatIdx] < currentTimelineMs + 180L`.
   - **Sezione Dinamica (`resolveDynamicSection`)**:
     - `cutCounter == 0` -> sempre `DROP` (hook iniziale).
     - `progress >= 0.78f` -> sempre `CLIMAX`.
     - Legge `energy` dal bucket da `500ms` corrispondente.
     - Se `ADRENALINE`: `< 0.40f` -> `BREAKDOWN`, `>= 0.68f` -> `DROP`, else `BUILDUP`.
     - Se `BALANCED`:
       - Se `hasCalmScenes` (`sceneCount >= 2 && calmSceneCount > 0`) e `remainingTimelineMs >= 2200L`:
         - Finestra `INTRO` in `1800L..4800L` se `targetDurationSec >= 20` e `!hasEmittedCalmCut`.
         - Cadence `BREAKDOWN`: `9000ms` (>=40s), `8000ms` (>=25s), `6800ms` (<25s); oppure se `msSinceLastCalmCut >= 4500L` e `relativeDip` (`energy <= max(0.52f, medianAudioEnergy - 0.10f)`). Fino a `maxCalmStreak = 2` se `targetDurationSec >= 35 && calmSceneCount >= 2` con `relativeDip && energy < 0.62f`.
       - Altrimenti: `< 0.45f` -> `BREAKDOWN`, `>= 0.72f` -> `DROP`, else `BUILDUP`.
   - **Durata Taglio sul Beat (`getRhythmPattern`)**:
     - `INTRO`: `[2, 2, 2, 1]`
     - `BUILDUP`: `[2, 2, 2, 1, 2, 1]`
     - `DROP`: `[2, 2, 1, 1, 2, 2, 1, 1]` (long >30s) o `[2, 1, 1, 2, 2, 1, 1]`
     - `BREAKDOWN`: `[4, 2, 4]`
     - `CLIMAX`: `[1, 1, 2, 1, 1, 2]` (short o `inFinalBurst` con `remaining in 1801..7300ms`) o `[2, 1, 2, 1, 1, 2]`
     - Se `isVeryScarceFootage && !inFinalBurst`: beat `<= 1` -> `2`, beat `2` in `BREAKDOWN`/`BUILDUP` -> `4`.
     - Se `remainingTimelineMs <= 1800L`: chiude sul resto esatto `remainingTimelineMs`.
     - Clamp minimo `380ms`; se `BALANCED` e `isCalmSection` con `remaining > 2000L`, estende/adatta tra `1550ms` e `2550ms`.
   - **Selezione Scena (`selectNextSceneIndex`)**:
     - Priorità 1 (`freshInPrimary`): scene non in cooldown, non `isDeadStatic` (se esistono scene vive), con `freshUnseenMs >= max(650L, 0.60 * clipDuration)`. Massimizza `energyScore + 0.35 * freshFraction - 0.30 * avgUtil - deadPenalty(0.55) - sameParentPenalty(0.08) + random(0..0.06)`.
       - `energyScore`: in `DROP`/`CLIMAX` `sceneMotionRank * (0.85 se ADRENALINE, 0.70 se BALANCED)`; in `INTRO`/`BREAKDOWN` in `BALANCED` `(1 - rank) * 0.85 + (0.35 se isAliveCalm)`; in `ADRENALINE` `(1 - rank) * 0.45`; in `BUILDUP` `rank * 0.35`.
     - Priorità 2 (`freshOutsideImmediate`): qualsiasi scena != `lastImmediate` con `freshUnseenMs >= max(1400L, minFreshThresholdMs)`.
     - Priorità 3: minor utilizzo medio su `primaryEligible`.
   - **Speed-Ramp (`2.0x -> 0.4x -> 2.0x`)**:
     - Attivato con probabilità `0.35f` solo se `!isScarceFootage`, `isHighEnergy`, `!inFinalBurst`, `scene.motionScore >= 0.35f`, `totalBeats - beatIdx > 4`, esistono `actionPeaks` con utilizzo finestra `[peak-900, peak+900] < 0.25f`, e `rampClipDuration >= 1600L && rampClipDuration * 1.2 <= parentDuration`.
     - Emette 3 `EditClipPlan` contigui sulla stessa clip (`50%` timeline a `0.4x` centrato sul picco, `25%` prima e `25%` dopo a `2.0x`).
   - **Velocità Adattiva (`chooseAdaptiveSpeed`)**:
     - `isVeryScarceFootage`: `0.60f` (`INTRO`/`BREAKDOWN`), `0.75f`/`1.0f` alternato in `inFinalBurst`, `0.55f` (se picchi+alta energia e `>=1100ms`) o `0.60f`, else `0.75f`.
     - `isScarceFootage`: `0.75f` (`INTRO`/`BREAKDOWN`), `1.0f` in `inFinalBurst`, `0.65f` (se `>=1200ms` e pari/picchi), else `1.0f`.
     - Normale: `0.60f` con probabilità `0.22f` se `isHighEnergy && !inFinalBurst && videoHasFreshScenes && hasActionPeaks && clipDurationMs >= 1300L`, altrimenti `1.0f`.
   - **Scelta Finestra Sorgente (`selectBestSegmentStartInScene`)**:
     - Se `isHighEnergy` e `actionPeaks` disponibili con utilizzo `< 0.20f`: centra `sourceSpanMs` sul picco meno usato.
     - Altrimenti scansione a passo `100ms` minimizzando:
       $$\text{cost} = \text{avgUsage}\cdot 1000 + \text{proximityPenalty} + \text{localActivityCost} + \text{centerBias} + \text{jitter}(0..6)$$
       dove `localActivityCost` premia alta SAD in `DROP`/`CLIMAX` e penalizza `< 0.025f` (+180) o `> 0.55f` (+140) nelle sezioni calme.
   - **Aggancio Finale**: se `targetMs - (currentTimelineMs + clipDuration)` è in `1..450ms` e rientra in `maxTimelineAtSpeedMs`, assorbe il residuo nell'ultimo taglio.

### 2.5 Preset Colore, VFX, Orientamento e Updater (`ColorPreset.kt`, `VfxPreset.kt`, `OutputOrientation.kt`, `ReleaseUpdaterCore.kt`)
- **`OutputOrientation`**: `PORTRAIT` (`"Verticale"`, `"9:16"`, `1080×1920`, `"9:16 FHD"`), `LANDSCAPE` (`"Orizzontale"`, `"16:9"`, `1920×1080`, `"16:9 FHD"`).
- **`DirectorStyle`**: `BALANCED` (`"Bilanciato"`, `"BILANCIATO • NARRATIVO"`), `ADRENALINE` (`"Adrenalina"`, `"100% ADRENALINA"`).
- **`VfxPreset`**: `NONE` (`"Nessuno"`), `FLASH` (`"Flash"`), `OLD_FILM` (`"Pellicola Vintage"`), `TV_GLITCH` (`"VHS Glitch"`).
- **`ColorPreset`** (9 preset, matrici 4×4 column-major in `ColorPreset.kt`): `NONE`, `TEAL_ORANGE`, `KODAK_SUPER_8`, `ILFORD_PAN_F`, `BLEACH_BYPASS`, `PORTRA_400`, `CYBERPUNK`, `DESATURATED_COLD`, `ORANGE_CRUSH`.
- **`ReleaseUpdaterCore`**: interroga `https://api.github.com/repos/NewtonH725/OrangeBeat/releases/latest`, confronta semver `vX.Y.Z`, seleziona asset per `TargetPlatform` (`.apk` / `.deb`,`.appimage` / `.exe`,`.msi`), scarica su `<name>.tmp` con rename atomico, ripulisce installer obsoleti.

---

## 3. Modulo `:app` (Android) — UI, Analisi e Pipeline Media3

### 3.1 UI Jetpack Compose M3 Expressive (`MainActivity.kt`, `MixerKnob.kt`, `ui/theme/`)
- **Tema (`Color.kt`, `Theme.kt`, `Type.kt`)**:
  - Dark Expressive OLED/Charcoal: `AppBackground #0F0E0D`, `SurfaceBase #141312`, `SurfaceContainerLowest #181716`, `SurfaceContainerLow #1C1B19`, `SurfaceContainer #22201E`, `SurfaceContainerHigh #2C2926`, `SurfaceContainerHighest #373430`, `FlameOrange #FC6000`, `WarmAmber #FFB74D`, `TertiaryCoral #FF8A65`, `PrimaryContainerColor #3D1600`, `OutlineVariantColor #3A3633`, `TextPrimary #EBE0D9`, `TextSecondary #C7BFB7`, `TextMuted #8A827A`.
  - `TabularNumberStyle`: `fontFeatureSettings = "tnum"`.
  - `MainActivity` usa `enableEdgeToEdge()`, status bar scura (`isAppearanceLightStatusBars = false`), tema XML `Theme.CrossReel` nero `#FF000000`.
- **Flusso Schermate**:
  1. `SplashScreen` (2000ms su `#000000` puro, `R.drawable.splash_logo`, wordmark `ORANGEBEAT`, `BuildConfig.VERSION_NAME`).
  2. `LaunchedEffect(Unit)` avvia `AppUpdater.checkAndDownloadUpdate(appContext)`; se presente nuova release (> 5 MB scaricati in `cacheDir/updates/`), mostra `AlertDialog` con pulsante `Installa` (`AppUpdater.installApk` con verifica `canRequestPackageInstalls()` + `FileProvider`).
  3. `MainScreen` scorrevole:
     - **Header**: `ORANGEBEAT` + `AI REEL STUDIO • ON-DEVICE` + pillola `BuildConfig.VERSION_NAME`.
     - **Sezione 0 — `ORIENTAMENTO OUTPUT`**: 2 `ExpressiveFilterChip` (`Verticale 9:16`, `Orizzontale 16:9`).
     - **Sezione 1 — `CLIP VIDEO SORGENTE`**: `ActivityResultContracts.GetMultipleContents("video/*")`. Filtra su `Dispatchers.IO` le clip `< 3000ms` (Toast di avviso), accumula `totalUsableSourceMs` (`AiDirector.computeUsableDurationMs`), rileva FPS dalla prima clip valida (`METADATA_KEY_CAPTURE_FRAMERATE`, o `VIDEO_FRAME_COUNT * 1000 / duration` arrotondato a `60` se `>= 50` else `30`, fallback `30`). Badge mostra `N CLIP • ~Xs`.
     - **Sezione 2 — Durata (`5..60s`, default `15s`)**:
       - `MixerKnobWithVuMeter`: quadrante Canvas a zero allocazioni (`Paint`, `Stroke`, `Brush` pre-allocati con `remember`), arco `-50°..+50°`, tacche ogni 5s, zona rossa `50..60s`, LED picco attivo `>= 50s`, lancetta con `spring(dampingRatio = 0.55f, stiffness = 90f)`, drag angolare `atan2` + aptica `TextHandleMove`.
       - `ExpressiveDurationSlider`: fader 3D da banco mixer con 23 tacche (`0..22`), scia arancione, cap metallico a 7 stop, drag + aptica.
       - Banner informativo non bloccante (visibile con `selectedVideos.size >= 2 && usableSourceSec > 0 && selectedDuration > usableSourceSec`, messaggio intensificato oltre `usableSourceSec * 1.65f`).
     - **Sezione 2B — `STILE REGIA AI`**: chip `Bilanciato` / `Adrenalina` + descrizione dinamica.
     - **Sezione 3 — `COLONNA SONORA`**: `LazyRow` con `Rock`, `Metal`, `Techno`, `Dubstep` (default `"Rock"`).
     - **Sezione 4 — `COLOR GRADING`**: `LazyRow` con `ColorPreset.entries` (default `NONE`).
     - **Sezione 5 — `EFFETTI VISIVI (VFX)`**: `LazyRow` con `VfxPreset.entries` (default `NONE`).
     - **`OutputSpecsSummaryCard`**: 3 pillole (`Risoluzione`, `Frame Rate`, `Profondità Colore` = `8-bit SDR` / `Rec.709`) + badge animato `9:16 FHD` / `16:9 FHD`.
     - **CTA `CREA REEL`**: abilitato con `selectedVideos.size >= 2`. Durante la generazione attiva `view.keepScreenOn = true` via `DisposableEffect`, mostra `LinearProgressIndicator` + `CircularProgressIndicator` e gli stati:
       1. `ESTRAZIONE METADATI CLIP...` (`Dispatchers.IO`, `MediaMetadataRetriever` durata, fallback `5000L`)
       2. `ANALISI AI DEI VIDEO (MOTION & POSE)...` (`Dispatchers.Default`, `Semaphore(3)` parallelo: `MotionAnalyzer.analyzeMotionDetailed` + `findActionPeaks`)
       3. `ANALISI DROP & BEAT ON-DEVICE...` (`AndroidAudioEngine.prepareSession`)
       4. `CALCOLO TAGLI INTELLIGENTI...` (`AiDirector.generateEditPlanLocal`)
       5. `MONTAGGIO MEDIA3 IN CORSO...` (`VideoEditor.executeEditPlan`)
       6. Card finale cliccabile `REEL PRONTO! TOCCA QUI PER GUARDARLO` (`openVideo` via `FileProvider` `Intent.ACTION_VIEW`) oppure messaggio `ERRORE:` con salvataggio stacktrace + EDL JSON in `ErrorLogger`.

### 3.2 Analisi Video & Audio Android
- **`MotionAnalyzer.kt`**: estrae `numFrames = (durationMs / 2000L).toInt().coerceIn(6, 22)` frame scalati `64×64` (`OPTION_CLOSEST`), copia pixel ARGB in `IntArray(4096)`, ricicla subito ogni `Bitmap` (`scaled.recycle()`), poi calcola su `Dispatchers.Default` `MotionSadCore.computeTimelineFromArgb` e `computeActiveBlockScoreFromArgb`.
- **`PoseActionFinder.kt`**: estrae `numFrames = (durationMs / 2500L).toInt().coerceIn(10, 20)` frame scalati `480×270` (`OPTION_CLOSEST`), usa ML Kit `PoseDetection` (`SINGLE_IMAGE_MODE`), misura `avgY` di `LEFT_HIP`/`RIGHT_HIP` (fallback `LEFT_SHOULDER`/`RIGHT_SHOULDER`), ricicla ogni `Bitmap`, calcola spostamento verticale `abs(y_i - y_{i-1})` e seleziona picchi con finestra mobile ±2 (`disp > localAvg * 1.35f && disp > 8f`).
- **`AndroidAudioEngine.kt`**: legge/aggiorna `SharedPreferences("orangebeat_audio_engine_v4")` (`bag_<GENRE>`, `last_<GENRE>`, `variation_seed_<TRACK_ID>`), decodifica l'MP3 da `res/raw/` in un daemon thread (`AudioEngineV4-Decoder`, timeout `10_000ms`) usando `MediaExtractor` + `MediaCodec` -> `ShortBuffer` `LITTLE_ENDIAN` -> `OnsetAudioAnalyzerCore.FeatureAccumulator` -> `buildOptimalSlicePlan`. In caso di errore o timeout usa `fallbackPlan`.

### 3.3 Pipeline Media3 Transformer & Shaders OpenGL (`VideoEditor.kt`, `KenBurnsEffect.kt`, `VfxEffect.kt`, `VolumeAudioProcessor.kt`)
Per ogni `EditClipPlan` valido costruisce un `EditedMediaItem` con `setRemoveAudio(true)` e la seguente catena ordinata di `Effect`:
1. **`Presentation.createForWidthAndHeight(outputOrientation.width, outputOrientation.height, LAYOUT_SCALE_TO_FIT_WITH_CROP)`** *(sempre per primo)*.
2. **`RgbMatrix`** *(solo se `colorPreset != ColorPreset.NONE || useFlash`, dove `useFlash = (vfxPreset == VfxPreset.FLASH) && (section == "DROP" || section == "CLIMAX")`)*. Se `useFlash`, nei primi `120_000L us` relativi (`presentationTimeUs - firstPtsUs`) moltiplica i coefficienti RGB per `boost = 1.0f + (1.0f - relativeUs / 120_000f) * 1.8f` dentro `boostedMatrix` pre-allocato.
3. **`SpeedChangeEffect(speed)`** *(solo se `speed != 1.0f`)*.
4. **`KenBurnsMatrix(clipDurationUs)`** *(solo se `section == "INTRO" || section == "BREAKDOWN"`)*: `clipDurationUs = ((endMs - startMs) / safeSpeed) * 1000`. Scala progressivamente da `1.0x` a `1.15x` con `Matrix` pre-allocata e `firstPtsUs` relativo.
5. **`VfxEffect(vfxPreset)`** *(se `vfxPreset == OLD_FILM` o `TV_GLITCH`)*: `VfxShaderProgram` (`BaseGlShaderProgram(useHdr, 1)`), `GlProgram(context, "vertex_shader.glsl", fragmentShaderPath)`, passa `uTime = (presentationTimeUs - firstPtsUs) / 1_000_000f`:
   - `old_film_shader.glsl`: grain pseudo-casuale (`±0.075`), vignettatura `smoothstep(0.85, 0.35, dist)`, graffi verticali (`floor(uv.x * 300.0)` a 10 Hz, soglia `> 0.98` `+0.4`).
   - `tv_glitch_shader.glsl`: `barrelDistortion(uv, 0.25)`, jitter orizzontale su 20 bande a 15 Hz (probabilità 30%), RGB chromatic split (`0.004` + spike `0.01`), scanlines (`sin(uv.y * 800.0)` max -1.5%), vignetta `smoothstep(1.0, 0.5, length(vTexCoord - 0.5))`.

Audio in parallelo (`EditedMediaItemSequence` separata):
- `MediaItem` da `android.resource://<pkg>/<resId>` tagliato su `[startOffsetMs, startOffsetMs + targetDurationMs]`.
- `VolumeAudioProcessor`: accetta **solo** `C.ENCODING_PCM_16BIT` in `onConfigure`; applica fade-in lineare `25ms`, gain `1.0f`, fade-out quadratico (`fadeOut * fadeOut`) su `effectiveFadeOutMs = min(750L, targetDurationMs / 6L).coerceAtLeast(150L)`.

Export:
- File in `Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)/OrangeBeat_Final_<ts>.mp4` (`outputFile.parentFile?.mkdirs()`).
- Al completamento `MediaScannerConnection.scanFile(..., "video/mp4")` e ritorno `Uri.fromFile(outputFile)`.

---

## 4. Modulo `:desktop` (Ubuntu / Linux & Windows)

### 4.1 Differenze Strutturali rispetto ad `:app`
- **Dipendenza da sistema**: richiede `ffmpeg` e `ffprobe` trovati da `FfmpegLocator` (cartella risorse/app, `PATH`, o path standard `/usr/bin`, `/usr/local/bin`, `/snap/bin`, `C:\ffmpeg\bin`, `C:\Program Files\ffmpeg\bin`). Se assenti mostra banner di avviso e disabilita `CREA REEL`.
- **UI (`Main.kt`, `DesktopMixerKnob.kt`)**:
  - Finestra `960×860 dp`, splash `1200ms` con `splash_logo.png`.
  - Supporta selezione anche di **1 sola clip** (`selectedVideos.isNotEmpty()`) tramite `JFileChooser` (`mp4, mov, mkv, avi, webm`), scartando clip `< 3000ms`.
  - `DesktopMixerKnobWithVuMeter`: aggiunge chip preset rapidi `15s`, `30s`, `45s`, `60s`, supporto click diretto sul quadrante, drag `atan2` e **scroll rotellina mouse** sia sul VU meter che sul `DesktopAnalogFaderSlider`.
  - Sezione output con pulsante `Apri Video` (`Desktop.getDesktop().open` o `xdg-open`).
- **Analisi Media (`DesktopMediaAnalyzer.kt`)**:
  - `probeVideo`: `ffprobe -print_format json -show_format -show_streams` per `durationMs` e `fps` (`24..120`).
  - `analyzeMotionAndPeaks`: estrae `(durationMs / 2000L).coerceIn(8, 22)` frame `64×64` `rgb24` via `ffmpeg ... -vf scale=64:64:flags=fast_bilinear -f rawvideo -pix_fmt rgb24 pipe:1`. Usa `MotionSadCore` per `motionScore` e `motionTimeline`. **Non usa ML Kit Pose**: calcola `actionPeaksMs` dai picchi SAD frame-to-frame con finestra mobile ±2 (`diff > localAvg * 1.25 && diff > globalAvg * 0.45`).
- **Audio (`DesktopAudioManager.kt`)**:
  - Estrae le tracce da classpath `raw/<id>.mp3` in `DesktopPaths.getBundledAudioDir()/v4/<id>.mp3`.
  - Salva stato Shuffle-Bag e `seed_<id>` in `<AppDataDir>/audio_engine_v4.properties` (`%LOCALAPPDATA%\OrangeBeat` su Windows, `$XDG_DATA_HOME/OrangeBeat` o `~/.local/share/OrangeBeat` su Linux).
  - Decodifica con `ffmpeg -i <file> -vn -ac 1 -ar 44100 -f s16le pipe:1` verso `OnsetAudioAnalyzerCore`.
- **Rendering (`DesktopVideoEditor.kt`)**:
  - Output in `~/Videos/OrangeBeat/OrangeBeat_Final_<ts>.mp4`.
  - Singola invocazione `ffmpeg -filter_complex`:
    - Per ogni segmento del piano: `trim=start=...:end=...`, `setpts=PTS-STARTPTS`, eventuale `setpts=(1/speed)*PTS`, `scale=W:H:force_original_aspect_ratio=increase`, `crop=W:H`, `fps=<safeFps>`, `format=yuv420p`.
    - Color grading: `colorchannelmixer=rr=...:bb=...` (estratto dai coefficienti 3×3 di `ColorPreset.getMatrixArray()`).
    - Ken Burns su `INTRO`/`BREAKDOWN`: zoom statico `scale=iw*1.08:ih*1.08,crop=W:H:(iw-ow)/2:(ih-oh)/2` *(differente dallo zoom animato 1.0→1.15x su Android)*.
    - VFX: `FLASH` (`eq=brightness='if(lt(t,0.12),0.35*(1-t/0.12),0)'` su `DROP`/`CLIMAX`), `OLD_FILM` (`noise=alls=14:allf=t+u,vignette=angle=PI/4`), `TV_GLITCH` (`rgbashift=rh=4:bh=-4,vignette=angle=PI/5`).
    - Concatenazione `concat=n=N:v=1:a=0[vout]`; audio `afade=t=in:st=0:d=0.025,afade=t=out:st=...:d=...[aout]`.
    - Encoding: `-c:v libx264 -preset medium -crf 19 -pix_fmt yuv420p -c:a aac -b:a 192k -movflags +faststart -shortest`.
- **OTA Desktop (`DesktopAppUpdater.kt`)**: `.deb` eseguito con `pkexec dpkg -i`, `.AppImage` reso eseguibile e lanciato, `.msi` via `msiexec /i`, `.exe` lanciato direttamente (con `onRequestExit()` su Windows).

---

## 5. Test Suite & Pipeline CI/CD

### 5.1 Unit Test (`shared/src/test/kotlin/com/example/crossreel/`)
- [`AiDirectorSmartSubClipTest.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/shared/src/test/kotlin/com/example/crossreel/AiDirectorSmartSubClipTest.kt):
  - `balancedMode_splitsLong40sClipAndIncludesBikeZonesIn30s45s60s`
  - `adrenalineMode_allocatesMoreTimelineToHighMotionThanBalanced`
  - `balancedMode_prefersAliveBikeOverDeadStaticClipInCalmSections`
  - `motionSadCore_timelineDistinguishesCalmAndDynamicSegments`
- [`AudioEngineV4Test.kt`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/shared/src/test/kotlin/com/example/crossreel/AudioEngineV4Test.kt):
  - `shuffleBagSelector_cyclesAllTracksWithoutConsecutiveDuplicates`
  - `onsetAnalyzer_detectsHighOctaneBpmOnCompressedBassHeavySignal`
  - `onsetAnalyzer_avoidsSilentBreakdownAndPicksHighEnergyWindow`
  - `motionSadCore_activeBlockDetectsTripodSubjectMovement`
  - `aiDirectorCore_startsWithPunchyCutWhenAudioEnergyIsHigh`

### 5.2 GitHub Actions Release Workflow ([`.github/workflows/release.yml`](file:///home/marco/ANTIGRAVITY%20PROJECT/Montatore/.github/workflows/release.yml))
Trigger su tag `v*.*.*` o `workflow_dispatch`:
1. **`build-android-and-ubuntu`** (`ubuntu-latest`, JDK 21): decodifica `ANDROID_DEBUG_KEYSTORE_B64`, compila `./gradlew :app:assembleDebug`, verifica firma APK con `apksigner` (SHA-256 `4523cf92aabe4cacb2b0ddae4ee5d9cbc5fb58be6ab9a60450a2375240926d0d`), compila `./gradlew :desktop:packageDeb`, produce `OrangeBeat-${TAG}-android.apk` e `OrangeBeat-${TAG}-ubuntu-amd64.deb`.
2. **`build-windows`** (`windows-latest`, JDK 21 + WiX): esegue `.\gradlew.bat :desktop:packageExe`, produce `OrangeBeat-${TAG}-windows-x64.exe`.
3. **`publish-release`**: scarica tutti gli artefatti e crea la GitHub Release tramite `softprops/action-gh-release@v2`.
