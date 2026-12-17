# SOP DOE: Analisi Offline Video di Reference (`analyze_reference_reel.py`)

## 1. Obiettivo & Confine Architetturale
Questa SOP definisce la procedura deterministica offline (Layer 3 — Execution) per estrarre metriche di montaggio, dinamica cinetica e colorimetria da video di reference esterni tramite `yt-dlp`, `OpenCV` e `PyTorch`, generando un profilo JSON calibrato per il preset `DirectorStyle.REFERENCE` di **Orange-Beat**.

* **Separazione Offline/Runtime (Vincolo Critico):**
  * Lo script Python gira **esclusivamente offline in fase di sviluppo/calibrazione** su workstation (Ubuntu Linux o Windows).
  * Le app runtime `:app` (Android) e `:desktop` (Compose Multiplatform) restano **100% on-device e offline**: non effettuano mai chiamate HTTP verso Python e non includono librerie di rete per la regia.

---

## 2. Setup Ambiente Python (Isolato)
Si raccomanda Python `3.12` in virtualenv locale `execution/.venv` (già escluso da `.gitignore`):

```bash
# Linux / macOS (con uv)
uv venv --python 3.12 execution/.venv
uv pip install --python execution/.venv/bin/python -r execution/requirements_video_analysis.txt

# Windows (PowerShell)
python -m venv execution\.venv
execution\.venv\Scripts\pip.exe install -r execution\requirements_video_analysis.txt
```

---

## 3. Utilizzo CLI

### Analisi Singolo Video
```bash
execution/.venv/bin/python execution/analyze_reference_reel.py \
  "https://www.youtube.com/watch?v=VIDEO_ID" \
  --bpm-reference 136 \
  --output execution/output/reference_director_profile.json
```

### Analisi Batch Multi-Reference (`--aggregate`)
Ogni URL viene scaricato, analizzato in streaming e cancellato **uno alla volta in sequenza**, così `.tmp/buffer/` contiene al massimo 1 file video per volta:
```bash
execution/.venv/bin/python execution/analyze_reference_reel.py \
  "https://url1" "https://url2" "https://url3" \
  --aggregate \
  --profile-id "crossfit-hyrox-ref-v1" \
  --output execution/output/reference_director_profile.json
```
Oppure da file elenco (`--urls-file`, una URL per riga, `#` per commenti):
```bash
execution/.venv/bin/python execution/analyze_reference_reel.py \
  --urls-file execution/reference_urls.txt \
  --aggregate \
  --buffer-dir /tmp/buffer
```

---

## 4. Limiti Hardware & Policy di Pulizia `.tmp/buffer/`
* **Cap Download `yt-dlp`**: formato forzato `bestvideo[height<=1080][vcodec^=avc1]/bestvideo[height<=1080][ext=mp4]/best[height<=1080]` (evita stream 4K/AV1 pesanti).
* **RAM (`<= 16 GB`)**: elaborazione **strictly streaming frame-by-frame** con `cv2.VideoCapture` (vietato accumulare frame raw in RAM).
  * Sopra `12.0 GB` RSS (`psutil`): `gc.collect()` + `torch.cuda.empty_cache()`.
  * Sopra `15.2 GB` RSS: interruzione sicura (`MemoryError`) prima del limite fisico di `16 GB`.
* **VRAM (`<= 8 GB`)**: su GPU CUDA (es. RTX 3070 8 GB) viene impostato `torch.cuda.set_per_process_memory_fraction(min(0.90, 7.5 / total_vram_gb))` con `torch.inference_mode()` e `torch.amp.autocast("cuda", dtype=torch.float16)`. Fallback automatico su CPU se CUDA non è disponibile.
* **Zero Residui su Disco (Contratto Obbligatorio)**:
  * Ogni download usa un prefisso UUID isolato (`<uuid>.%(ext)s`) dentro `--buffer-dir` (default `<repo_root>/.tmp/buffer/`).
  * Il blocco `try ... finally` + handler `SIGINT`/`SIGTERM` garantisce sempre: `cap.release()`, rilascio tensori, rimozione forzata (`unlink`) di `<uuid>*` e di eventuali residui `*.part`/`*.ytdl`, e verifica finale `assert not path.exists()`.

---

## 5. Schema JSON (`schema_version: "1.0"`)
```json
{
  "schema_version": "1.0",
  "generated_at_utc": "ISO-8601",
  "aggregated": false,
  "sources_count": 1,
  "bpm_reference": 136.0,
  "hardware_telemetry": {
    "device": "cpu|cuda",
    "peak_ram_mb": 420.5,
    "ram_limit_mb": 16384,
    "peak_vram_mb": 0.0,
    "vram_limit_mb": 8192,
    "buffer_dir": ".../.tmp/buffer",
    "buffer_cleaned_verified": true
  },
  "calibrated_director_profile": {
    "profileId": "doe-reference-calibrated-v1",
    "schemaVersion": "1.0",
    "introPattern": [2, 2, 1, 2],
    "buildupPattern": [2, 1, 2, 1, 2, 1],
    "dropPatternShort": [2, 1, 1, 2, 1, 1, 1],
    "dropPatternLong": [2, 2, 1, 1, 2, 1, 1, 1],
    "breakdownPattern": [4, 2, 4],
    "climaxPattern": [1, 1, 2, 1, 1, 1],
    "climaxFinalBurstPattern": [1, 1, 2, 1, 1, 1],
    "minCutTimelineMs": 380,
    "minCalmCutTimelineMs": 1350,
    "maxCalmCutTimelineMs": 2250,
    "breakdownEnergyMax": 0.43,
    "dropEnergyMin": 0.68,
    "climaxStartProgress": 0.76,
    "enableIntroWindowOnLongReels": true,
    "calmCadenceShortMs": 6800,
    "calmCadenceMediumMs": 8200,
    "calmCadenceLongMs": 9500,
    "highEnergyMotionWeight": 0.78,
    "buildupMotionWeight": 0.42,
    "calmInverseMotionWeight": 0.68,
    "calmAliveBonus": 0.25,
    "speedRampMinMotionScore": 0.2,
    "speedRampProbability": 0.42,
    "adaptiveSlowMoProbability": 0.48,
    "calmSlowMoProbability": 0.55,
    "slowMoSpeedFactor": 0.55
  },
  "sources": [
    {
      "source_url": "...",
      "video_metrics": { "width": 1080, "height": 1920, "fps": 30.0, "cuts_per_minute": 42.0, "clip_duration_ms": {}, "flash_spikes_count": 0 },
      "motion_sad_64x64": { "sad_mean": 0.0, "dead_static_ratio": 0.0, "calm_alive_ratio": 0.0, "high_motion_ratio": 0.0, "regime_jump_rate": 0.0 },
      "optical_flow_480x270": { "flow_mean_magnitude": 0.0, "flow_p90_magnitude": 0.0, "kinetic_variance": 0.0, "estimated_speed_ramp_probability": 0.0, "estimated_slow_mo_probability": 0.0 },
      "color_diagnostics": { "diagnostic_only": true, "closest_color_preset": "NONE", "top_3_matches": [] }
    }
  ]
}
```

---

## 6. Aggiornamento Deterministico di `:shared`
1. Ispezionare `calibrated_director_profile` nel JSON generato.
2. Copiare i valori in `ReferenceDirectorProfile.DEFAULT` dentro `shared/src/main/kotlin/com/example/crossreel/DirectorStyle.kt` (rispettando il mapping 1:1 dei campi).
3. Verificare la suite unitaria e la compilazione cross-modulo:
   ```bash
   ./gradlew :shared:test :app:assembleDebug :desktop:compileKotlin
   ```
