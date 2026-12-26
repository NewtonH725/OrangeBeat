#!/usr/bin/env python3
"""
tools/audio_pipeline/rebuild_high_octane_catalog.py
Audio Engine v4 — Gatekeeper DSP & High-Octane Catalog Builder.
Costruisce 16 tracce strumentali autentiche da 60.0s (4 per genere: ROCK, METAL, TECHNO, DUBSTEP),
validate tramite analisi Dual-Band Onset Flux, autocorrelazione BPM octave-aware (126..176 BPM),
filtro Zero-Intro e filtro Zero-Dip (Anti-Moscio).
"""

import array
import hashlib
import json
import math
import os
import shutil
import subprocess
import sys
import urllib.parse
import urllib.request
from pathlib import Path

BASE_DIR = Path(__file__).resolve().parents[2]
PIPELINE_DIR = BASE_DIR / "tools" / "audio_pipeline"
STAGING_V4_DIR = PIPELINE_DIR / "staging_v4"
OLD_STAGING_DIR = PIPELINE_DIR / "staging"
DIST_DIR = PIPELINE_DIR / "dist"
DIST_TRACKS_DIR = DIST_DIR / "tracks"
RAW_DIR = BASE_DIR / "app" / "src" / "main" / "res" / "raw"

SAMPLE_RATE = 44100
FRAME_MS = 25
SAMPLES_PER_FRAME = (SAMPLE_RATE * FRAME_MS) // 1000  # 1102
FRAMES_PER_SEC = 1000 // FRAME_MS  # 40
TARGET_DURATION_SEC = 60.0
TARGET_FRAMES = int(TARGET_DURATION_SEC * FRAMES_PER_SEC)  # 2400

USER_AGENT = "Mozilla/5.0 (X11; Linux x86_64) OrangeBeat-AudioPipeline/4.0"

# Sorgenti candidate verificate per ciascun genere (esclusi tassativamente i brani lenti/Soundtrack)
CANDIDATES = {
    "ROCK": [
        ("audionautix_RockEnergy", "https://audionautix.com/Music/RockEnergy.mp3"),
        ("audionautix_RockEnergy2", "https://audionautix.com/Music/RockEnergy2.mp3"),
        ("audionautix_WhatsItToYaPunk", "https://audionautix.com/Music/WhatsItToYaPunk.mp3"),
        ("audionautix_GreenDaze", "https://audionautix.com/Music/GreenDaze.mp3"),
        ("audionautix_Periscope", "https://audionautix.com/Music/Periscope.mp3"),
        ("audionautix_ModernRockBoy", "https://audionautix.com/Music/ModernRockBoy.mp3"),
        ("audionautix_ZombieRock", "https://audionautix.com/Music/ZombieRock.mp3"),
        ("audionautix_FightScene", "https://audionautix.com/Music/FightScene.mp3"),
        ("audionautix_BustinLooseWLead", "https://audionautix.com/Music/BustinLooseWLead.mp3"),
        ("audionautix_ChecksForFree", "https://audionautix.com/Music/ChecksForFree.mp3"),
        ("local_rock_02_BigRock", str(OLD_STAGING_DIR / "ROCK" / "rock_02_src.mp3")),
        ("local_rock_04_WelcomeToTheShow", str(OLD_STAGING_DIR / "ROCK" / "rock_04_src.mp3")),
    ],
    "METAL": [
        ("audionautix_Pentagram", "https://audionautix.com/Music/Pentagram.mp3"),
        ("audionautix_HiFiBrutality", "https://audionautix.com/Music/HiFiBrutality.mp3"),
        ("audionautix_LongLiveDeath", "https://audionautix.com/Music/LongLiveDeath.mp3"),
        ("audionautix_HeavyAction", "https://audionautix.com/Music/HeavyAction.mp3"),
        ("audionautix_SmellsLikeGrunge", "https://audionautix.com/Music/SmellsLikeGrunge.mp3"),
        ("archive_nakarada_metal", "archive_item:soundcloud-886273009"),
        ("archive_nakarada_fantasy_metal", "archive_item:soundcloud-900046357"),
        ("local_metal_02_Metalmania", str(OLD_STAGING_DIR / "METAL" / "metal_02_src.mp3")),
    ],
    "TECHNO": [
        ("audionautix_NightRave", "https://audionautix.com/Music/NightRave.mp3"),
        ("audionautix_OccupyTheDanceFloor", "https://audionautix.com/Music/OccupyTheDanceFloor.mp3"),
        ("audionautix_EcstasyX", "https://audionautix.com/Music/EcstasyX.mp3"),
        ("audionautix_Thump", "https://audionautix.com/Music/Thump.mp3"),
        ("audionautix_Marauder", "https://audionautix.com/Music/Marauder.mp3"),
        ("audionautix_Threshold", "https://audionautix.com/Music/Threshold.mp3"),
        ("audionautix_BootsBootsBoots", "https://audionautix.com/Music/BootsBootsBoots.mp3"),
        ("audionautix_TechTalk", "https://audionautix.com/Music/TechTalk.mp3"),
        ("audionautix_RubixCube", "https://audionautix.com/Music/RubixCube.mp3"),
        ("archive_punchdeck_destabilized", "archive_item:punchdeckdestabilized"),
        ("archive_punchdeck_icantstop", "archive_item:punch-deck-icant-stop"),
        ("archive_rar009", "archive_item:RAR009_Strial_Workaholic_EP"),
        ("archive_rar027", "archive_item:RAR027_Jemset_Dirty_EP"),
        ("teknoaxe_MoxxisRevenge", "https://archive.org/download/gs_teknoaxe-the-edm-master-list/" + urllib.parse.quote("50 Moxxi's Revenge (Electro).mp3")),
        ("teknoaxe_JustKeepOnInst", "https://archive.org/download/gs_teknoaxe-the-edm-master-list/" + urllib.parse.quote("83 Just Keep on (Electro) [Instrumental].mp3")),
        ("teknoaxe_SidechainBobExt", "https://archive.org/download/gs_teknoaxe-the-edm-master-list/" + urllib.parse.quote("88 Sidechain Bob (Electro) [extended].mp3")),
        ("teknoaxe_BeatTimedGrime", "https://archive.org/download/gs_teknoaxe-the-edm-master-list/" + urllib.parse.quote("13 Beat Timed Grime (Electro).mp3")),
        ("local_techno_01_HarmfulOrFatal", str(OLD_STAGING_DIR / "TECHNO" / "techno_01_src.mp3")),
    ],
    "DUBSTEP": [
        ("teknoaxe_IAmAMonsterInst", "https://archive.org/download/gs_teknoaxe-the-edm-master-list/" + urllib.parse.quote("38 I Am a Monster (Dubstep) [Instrumental].mp3")),
        ("teknoaxe_AllSystemsActivated", "https://archive.org/download/gs_teknoaxe-the-edm-master-list/" + urllib.parse.quote("01 All Systems Activated (Dubstep).mp3")),
        ("teknoaxe_AndroidAware", "https://archive.org/download/gs_teknoaxe-the-edm-master-list/" + urllib.parse.quote("03 Android Aware (Dubstep).mp3")),
        ("teknoaxe_ComeRescueMeInst", "https://archive.org/download/gs_teknoaxe-the-edm-master-list/" + urllib.parse.quote("18 Come Rescue Me (Dubstep) [Instrumental].mp3")),
        ("teknoaxe_DeathSqwid", "https://archive.org/download/gs_teknoaxe-the-edm-master-list/" + urllib.parse.quote("20 DeathSqwid (Dubstep).mp3")),
        ("teknoaxe_FairiesVsBulldozers", "https://archive.org/download/gs_teknoaxe-the-edm-master-list/" + urllib.parse.quote("32 Fairies Against Bulldozers (Dubstep).mp3")),
        ("teknoaxe_Jetlag", "https://archive.org/download/gs_teknoaxe-the-edm-master-list/" + urllib.parse.quote("44 Jetlag (Dubstep).mp3")),
        ("teknoaxe_RunWhileYouCanBoy", "https://archive.org/download/gs_teknoaxe-the-edm-master-list/" + urllib.parse.quote("74 Run While You Can Boy (Dubstep).mp3")),
        ("teknoaxe_FunkyMoonBass", "https://archive.org/download/gs_teknoaxe-the-edm-master-list/" + urllib.parse.quote("78 Funky Moon Walkabout (Dubstep) [Bass Mode].mp3")),
        ("teknoaxe_ProgressTheStory", "https://archive.org/download/gs_teknoaxe-the-edm-master-list/" + urllib.parse.quote("86 Progress the Story (Dubstep).mp3")),
        ("teknoaxe_RickDeckard", "https://archive.org/download/gs_teknoaxe-the-edm-master-list/" + urllib.parse.quote("95 Rick Deckard's Replicant (Dubstep).mp3")),
        ("local_dubstep_01_Seductress", str(OLD_STAGING_DIR / "DUBSTEP" / "dubstep_01_src.mp3")),
    ],
}


def resolve_archive_item_mp3s(identifier: str, max_files: int = 3) -> list[str]:
    url = f"https://archive.org/metadata/{identifier}"
    try:
        req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
        with urllib.request.urlopen(req, timeout=10) as r:
            meta = json.loads(r.read().decode("utf-8", errors="ignore"))
        urls = []
        for f in meta.get("files", []):
            name = f.get("name", "")
            if name.lower().endswith(".mp3") and not name.lower().endswith("_vbr.mp3"):
                urls.append(f"https://archive.org/download/{identifier}/{urllib.parse.quote(name)}")
                if len(urls) >= max_files:
                    break
        return urls
    except Exception as e:
        print(f"  [WARN] Metadata Archive.org fallita per {identifier}: {e}")
        return []


def download_or_copy(source: str, dest: Path) -> bool:
    if dest.exists() and dest.stat().st_size > 200 * 1024:
        return True
    dest.parent.mkdir(parents=True, exist_ok=True)
    if not source.startswith("http"):
        src_path = Path(source)
        if src_path.exists() and src_path.stat().st_size > 200 * 1024:
            shutil.copyfile(src_path, dest)
            return True
        return False

    tmp = dest.with_suffix(".tmp")
    max_download_bytes = 50 * 1024 * 1024  # 50 MB cap
    try:
        if not source.lower().startswith("https://"):
            return False
        req = urllib.request.Request(source, headers={"User-Agent": USER_AGENT})
        with urllib.request.urlopen(req, timeout=18) as resp:
            if resp.status != 200:
                return False
            downloaded = 0
            with open(tmp, "wb") as f:
                while chunk := resp.read(65536):
                    downloaded += len(chunk)
                    if downloaded > max_download_bytes:
                        raise ValueError("File exceeds 50 MB safety limit")
                    f.write(chunk)
        if tmp.stat().st_size > 200 * 1024:
            tmp.replace(dest)
            return True
        tmp.unlink(missing_ok=True)
        return False
    except Exception as e:
        tmp.unlink(missing_ok=True)
        print(f"  [SKIP] Download fallito ({dest.name}): {e}")
        return False


def percentile(values: list[float], p: float) -> float:
    if not values:
        return 1.0
    s = sorted(values)
    idx = min(len(s) - 1, max(0, int(len(s) * p)))
    return s[idx]


def analyze_candidate(file_path: Path, genre: str):
    cmd = [
        "ffmpeg", "-v", "quiet", "-protocol_whitelist", "file,pipe", "-i", str(file_path),
        "-vn", "-acodec", "pcm_s16le", "-ac", "1", "-ar", str(SAMPLE_RATE),
        "-f", "s16le", "-"
    ]
    try:
        proc = subprocess.run(cmd, capture_output=True, timeout=30)
        raw = proc.stdout
    except Exception:
        return None

    total_samples = len(raw) // 2
    dur_sec = total_samples / float(SAMPLE_RATE)
    if dur_sec < 62.0:
        return None

    pcm = array.array("h")
    pcm.frombytes(raw)

    dt = 1.0 / SAMPLE_RATE
    a45 = min(0.5, 2.0 * math.pi * 45.0 * dt)
    a150 = min(0.5, 2.0 * math.pi * 150.0 * dt)
    a1800 = min(0.8, 2.0 * math.pi * 1800.0 * dt)

    lpf45 = 0.0
    lpf150 = 0.0
    lpf1800 = 0.0

    num_frames = total_samples // SAMPLES_PER_FRAME
    broadband_rms = [0.0] * num_frames
    kick_rms = [0.0] * num_frames
    trans_rms = [0.0] * num_frames

    inv_n = 1.0 / SAMPLES_PER_FRAME
    for f in range(num_frames):
        base = f * SAMPLES_PER_FRAME
        sum_b = 0.0
        sum_k = 0.0
        sum_t = 0.0
        for i in range(base, base + SAMPLES_PER_FRAME):
            x = float(pcm[i])
            sum_b += x * x
            lpf45 += a45 * (x - lpf45)
            lpf150 += a150 * (x - lpf150)
            k = lpf150 - lpf45
            sum_k += k * k
            lpf1800 += a1800 * (x - lpf1800)
            t = x - lpf1800
            sum_t += t * t
        broadband_rms[f] = math.sqrt(sum_b * inv_n)
        kick_rms[f] = math.sqrt(sum_k * inv_n)
        trans_rms[f] = math.sqrt(sum_t * inv_n)

    # Dual-Band Onset Flux
    kick_flux = [0.0] * num_frames
    trans_flux = [0.0] * num_frames
    for f in range(1, num_frames):
        dk = kick_rms[f] - kick_rms[f - 1]
        dt_val = trans_rms[f] - trans_rms[f - 1]
        kick_flux[f] = dk if dk > 0.0 else 0.0
        trans_flux[f] = dt_val if dt_val > 0.0 else 0.0

    k95 = max(1.0, percentile(kick_flux, 0.95))
    t95 = max(1.0, percentile(trans_flux, 0.95))
    onset = [0.62 * min(2.0, kick_flux[f] / k95) + 0.38 * min(2.0, trans_flux[f] / t95) for f in range(num_frames)]

    # Aggregazione per 1 secondo (40 frame) per controllo rapido Zero-Intro / Zero-Dip
    num_secs = num_frames // FRAMES_PER_SEC
    sec_rms = [
        sum(broadband_rms[s * FRAMES_PER_SEC : (s + 1) * FRAMES_PER_SEC]) / FRAMES_PER_SEC
        for s in range(num_secs)
    ]

    earliest_frame = (8 * FRAMES_PER_SEC) if dur_sec > 78.0 else 0
    latest_frame = num_frames - TARGET_FRAMES - ((5 * FRAMES_PER_SEC) if dur_sec > 78.0 else 0)
    if latest_frame < earliest_frame:
        earliest_frame = 0
        latest_frame = max(0, num_frames - TARGET_FRAMES)

    best_win = None
    step = 20  # 0.5s
    for sf in range(earliest_frame, latest_frame + 1, step):
        ef = sf + TARGET_FRAMES
        w_rms = broadband_rms[sf:ef]
        mean_rms = sum(w_rms) / TARGET_FRAMES
        if mean_rms < 1200.0:
            continue

        # Filtro Zero-Intro (primi 2.0s = 80 frame)
        first_2s = sum(w_rms[:80]) / 80.0
        if first_2s < 0.85 * mean_rms:
            continue

        # Filtro Zero-Dip per secondi interni (60s)
        s_start = sf // FRAMES_PER_SEC
        w_secs = sec_rms[s_start : s_start + 60]
        if len(w_secs) < 60:
            continue
        min_1s = min(w_secs)
        if min_1s < 0.45 * mean_rms:
            continue

        # Nessun 2s consecutivi sotto 0.58 * mean_rms
        consec_low = False
        for idx in range(len(w_secs) - 1):
            if w_secs[idx] < 0.58 * mean_rms and w_secs[idx + 1] < 0.58 * mean_rms:
                consec_low = True
                break
        if consec_low:
            continue

        w_onset = onset[sf:ef]
        mean_onset = sum(w_onset) / TARGET_FRAMES

        # Autocorrelazione su lag 126..176 BPM (lag in frame da 25ms: 60000 / (bpm * 25) => 13.6..19.0)
        best_corr = 0.0
        best_lag = 18
        for lag in range(13, 20):
            c = 0.0
            limit = TARGET_FRAMES - lag
            for i in range(limit):
                c += w_onset[i] * w_onset[i + lag]
            c /= limit
            if c > best_corr:
                best_corr = c
                best_lag = lag

        # Raffinamento parabolico del lag
        refined_lag = float(best_lag)
        if 13 < best_lag < 19:
            def ac(l_idx: int) -> float:
                lim = TARGET_FRAMES - l_idx
                return sum(w_onset[i] * w_onset[i + l_idx] for i in range(lim)) / lim
            y1, y2, y3 = ac(best_lag - 1), best_corr, ac(best_lag + 1)
            denom = (y1 - 2.0 * y2 + y3)
            if abs(denom) > 1e-9:
                delta = 0.5 * (y1 - y3) / denom
                refined_lag = best_lag + max(-0.5, min(0.5, delta))

        eff_bpm = int(round(60000.0 / (refined_lag * FRAME_MS)))
        if eff_bpm < 126 or eff_bpm > 176:
            continue

        # Densità picchi onset
        onset_peaks = 0
        last_p = -10
        local_avg = mean_onset
        for i in range(1, TARGET_FRAMES - 1):
            if w_onset[i] >= w_onset[i - 1] and w_onset[i] >= w_onset[i + 1]:
                if w_onset[i] > max(0.18, local_avg * 1.20) and (i - last_p) >= 10:  # >= 250ms
                    onset_peaks += 1
                    last_p = i
        if onset_peaks < 95:
            continue

        # Profilo spettrale di genere
        mean_k = sum(kick_rms[sf:ef]) / TARGET_FRAMES
        mean_t = sum(trans_rms[sf:ef]) / TARGET_FRAMES
        kick_ratio = mean_k / max(1.0, mean_rms)
        trans_ratio = mean_t / max(1.0, mean_rms)

        if genre in ("ROCK", "METAL") and trans_ratio < 0.14:
            continue
        if genre == "TECHNO" and kick_ratio < 0.42:
            continue
        if genre == "DUBSTEP" and (kick_ratio < 0.35 or trans_ratio < 0.12):
            continue

        periodicity_conf = best_corr / max(1e-6, sum(x * x for x in w_onset) / TARGET_FRAMES)
        stability = min_1s / max(1.0, mean_rms)
        score = mean_onset * math.sqrt(mean_rms) * (0.5 + periodicity_conf) * stability

        if best_win is None or score > best_win["score"]:
            # Allinea al primo picco onset forte nei primi 600ms (24 frame)
            first_peak_f = 0
            max_early = max(w_onset[:24])
            for k in range(24):
                if w_onset[k] >= max_early * 0.72:
                    first_peak_f = k
                    break
            trim_start_sec = max(0.0, (sf + first_peak_f) * (FRAME_MS / 1000.0) - 0.015)
            if trim_start_sec + TARGET_DURATION_SEC > dur_sec:
                trim_start_sec = max(0.0, sf * (FRAME_MS / 1000.0))

            best_win = {
                "score": score,
                "trim_start_sec": trim_start_sec,
                "bpm": eff_bpm,
                "onset_peaks": onset_peaks,
                "mean_rms": mean_rms,
                "min_1s": min_1s,
                "kick_ratio": kick_ratio,
                "trans_ratio": trans_ratio,
            }

    return best_win


def export_clean_mp3(src_path: Path, out_path: Path, start_sec: float, genre: str, track_id: str, bpm: int):
    out_path.parent.mkdir(parents=True, exist_ok=True)
    cmd = [
        "ffmpeg", "-y", "-protocol_whitelist", "file,pipe",
        "-ss", f"{start_sec:.3f}",
        "-i", str(src_path),
        "-t", f"{TARGET_DURATION_SEC:.3f}",
        "-af", "afade=t=in:ss=0:d=0.015,loudnorm=I=-14:TP=-1.0:LRA=7",
        "-acodec", "libmp3lame", "-b:a", "192k", "-ar", "44100", "-ac", "2",
        "-map_metadata", "-1",
        "-metadata", f"title={track_id.upper()}",
        "-metadata", f"genre={genre}",
        "-metadata", "artist=OrangeBeat Studio v4",
        "-metadata", f"TBPM={bpm}",
        str(out_path),
    ]
    subprocess.run(cmd, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, check=True)


def sha256_file(path: Path) -> str:
    h = hashlib.sha256()
    with open(path, "rb") as f:
        while chunk := f.read(65536):
            h.update(chunk)
    return h.hexdigest()


def main():
    STAGING_V4_DIR.mkdir(parents=True, exist_ok=True)
    DIST_TRACKS_DIR.mkdir(parents=True, exist_ok=True)
    RAW_DIR.mkdir(parents=True, exist_ok=True)

    catalog = {"version": 5, "ROCK": [], "METAL": [], "TECHNO": [], "DUBSTEP": []}
    used_source_hashes = set()

    for genre, entries in CANDIDATES.items():
        print(f"\n=== [{genre}] Valutazione candidati Gatekeeper DSP ===")
        genre_dir = STAGING_V4_DIR / genre
        genre_dir.mkdir(parents=True, exist_ok=True)

        expanded = []
        for label, src in entries:
            if src.startswith("archive_item:"):
                item_id = src.split(":", 1)[1]
                for idx, u in enumerate(resolve_archive_item_mp3s(item_id, max_files=3), 1):
                    expanded.append((f"{label}_{idx}", u))
            else:
                expanded.append((label, src))

        passed = []
        for label, src in expanded:
            dest = genre_dir / f"{label}.mp3"
            if not download_or_copy(src, dest):
                continue
            src_hash = sha256_file(dest)
            if src_hash in used_source_hashes:
                continue

            res = analyze_candidate(dest, genre)
            if res is None:
                print(f"  [REJECT] {label:32s} -> scartato dal Gatekeeper DSP (lento/buchi/spettro)")
                continue

            res["label"] = label
            res["path"] = dest
            res["src_hash"] = src_hash
            passed.append(res)
            print(
                f"  [PASS]   {label:32s} | score={res['score']:7.1f} | BPM={res['bpm']:3d} | "
                f"peaks={res['onset_peaks']:3d} | kickR={res['kick_ratio']:.2f} | transR={res['trans_ratio']:.2f} | "
                f"start={res['trim_start_sec']:.2f}s"
            )

        passed.sort(key=lambda x: x["score"], reverse=True)
        selected = passed[:4]
        if len(selected) < 4:
            print(f"[FATAL] Solo {len(selected)}/4 tracce valide trovate per {genre}!")
            sys.exit(2)

        for idx, item in enumerate(selected, 1):
            used_source_hashes.add(item["src_hash"])
            track_id = f"{genre.lower()}_{idx:02d}"
            raw_out = RAW_DIR / f"{track_id}.mp3"
            dist_out = DIST_TRACKS_DIR / f"{track_id}.mp3"

            export_clean_mp3(item["path"], raw_out, item["trim_start_sec"], genre, track_id, item["bpm"])
            shutil.copyfile(raw_out, dist_out)

            catalog[genre].append({
                "id": track_id,
                "genre": genre,
                "source": item["label"],
                "bpm": item["bpm"],
                "durationMs": int(TARGET_DURATION_SEC * 1000),
                "dropOffsetsMs": [0],
            })
            print(f"  ==> EXPORT {track_id}.mp3 <- {item['label']} ({item['bpm']} BPM)")

    with open(DIST_DIR / "catalog.json", "w", encoding="utf-8") as f:
        json.dump(catalog, f, indent=2)

    print("\n=== BUILD CATALOGO v4 COMPLETATO CON SUCCESSO ===")


if __name__ == "__main__":
    main()
