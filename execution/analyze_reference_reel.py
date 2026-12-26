#!/usr/bin/env python3
"""
Orange-Beat — DOE Offline Reference Reel Analyzer
=================================================
Downloads reference videos via yt-dlp (capped <= 1080p) into an isolated temporary
buffer, streams frames through OpenCV + PyTorch within strict hardware limits
(<= 16 GB RAM, <= 8 GB VRAM), extracts editing, motion (including exact 64x64
Active-Block SAD matching MotionSadCore.kt), optical flow, and color diagnostics,
outputs a calibrated JSON director profile, and forcibly deletes every temporary
video file on completion or interruption.
"""

from __future__ import annotations

import argparse
import gc
import json
import math
import os
import signal
import stat
import sys
import time
import uuid
from contextlib import nullcontext
from datetime import datetime, timezone
from pathlib import Path
from typing import Any

import cv2
import numpy as np
import psutil
import torch
import yt_dlp

# ---------------------------------------------------------------------------
# Hardware Guardrails (<= 16 GB RAM, <= 8 GB VRAM)
# ---------------------------------------------------------------------------
RAM_GC_THRESHOLD_BYTES = int(12.0 * (1024 ** 3))       # 12.0 GB
RAM_ABORT_THRESHOLD_BYTES = int(15.2 * (1024 ** 3))    # 15.2 GB (< 16 GB hard cap)
VRAM_CAP_GB = 7.5                                      # < 8.0 GB hard cap

# ---------------------------------------------------------------------------
# Constants aligned with :shared (MotionSadCore.kt & AiDirectorCore.kt)
# ---------------------------------------------------------------------------
SAD_FRAME_SIZE = 64
SAD_BLOCK_SIZE = 8
SAD_BLOCKS_PER_AXIS = SAD_FRAME_SIZE // SAD_BLOCK_SIZE  # 8
SAD_TOTAL_BLOCKS = SAD_BLOCKS_PER_AXIS * SAD_BLOCKS_PER_AXIS  # 64
SAD_TOP_ACTIVE_BLOCKS = 16  # Top 25% active blocks
SAD_PIXELS_PER_BLOCK = SAD_BLOCK_SIZE * SAD_BLOCK_SIZE  # 64

DEAD_MOTION_THRESHOLD = 0.025
CALM_ALIVE_MAX_SCORE = 0.40
REGIME_JUMP_THRESHOLD = 0.14

FLOW_WIDTH = 480
FLOW_HEIGHT = 270
MIN_CUT_INTERVAL_MS = 180.0
SCHEMA_VERSION = "1.0"

# Exact 4x4 column-major RGB matrices from shared/.../ColorPreset.kt
COLOR_PRESET_MATRICES_COL_MAJOR: dict[str, list[float]] = {
    "NONE": [
        1.0, 0.0, 0.0, 0.0,
        0.0, 1.0, 0.0, 0.0,
        0.0, 0.0, 1.0, 0.0,
        0.0, 0.0, 0.0, 1.0,
    ],
    "TEAL_ORANGE": [
        1.15, -0.1, -0.05, 0.0,
        0.05, 1.05, 0.05, 0.0,
        -0.15, 0.1, 1.25, 0.0,
        0.0, 0.0, 0.0, 1.0,
    ],
    "KODAK_SUPER_8": [
        1.1, 0.05, 0.0, 0.0,
        0.1, 0.9, 0.05, 0.0,
        -0.1, -0.1, 0.8, 0.0,
        0.05, 0.02, 0.0, 1.0,
    ],
    "ILFORD_PAN_F": [
        0.3, 0.3, 0.3, 0.0,
        0.59, 0.59, 0.59, 0.0,
        0.11, 0.11, 0.11, 0.0,
        0.0, 0.0, 0.0, 1.0,
    ],
    "BLEACH_BYPASS": [
        0.6, 0.3, 0.3, 0.0,
        0.4, 0.7, 0.4, 0.0,
        0.1, 0.1, 0.4, 0.0,
        -0.05, -0.05, -0.05, 1.0,
    ],
    "PORTRA_400": [
        0.9, 0.0, 0.0, 0.0,
        0.05, 0.85, 0.0, 0.0,
        0.0, 0.05, 0.8, 0.0,
        0.1, 0.08, 0.05, 1.0,
    ],
    "CYBERPUNK": [
        0.8, -0.2, 0.2, 0.0,
        0.0, 0.9, 0.2, 0.0,
        0.4, 0.3, 1.2, 0.0,
        -0.1, -0.1, 0.0, 1.0,
    ],
    "DESATURATED_COLD": [
        0.5, 0.2, 0.2, 0.0,
        0.3, 0.6, 0.3, 0.0,
        0.3, 0.3, 0.8, 0.0,
        -0.05, -0.02, 0.05, 1.0,
    ],
    "ORANGE_CRUSH": [
        1.3, 0.1, 0.0, 0.0,
        0.1, 0.9, 0.0, 0.0,
        -0.2, -0.2, 0.6, 0.0,
        0.05, 0.02, -0.05, 1.0,
    ],
}


def install_signal_handlers() -> None:
    """Ensure SIGINT/SIGTERM raise exceptions so finally blocks always run cleanup."""
    def _handle_sigint(signum: int, frame: Any) -> None:
        raise KeyboardInterrupt(f"Interrupted by signal {signum}")

    def _handle_sigterm(signum: int, frame: Any) -> None:
        raise SystemExit(128 + signum)

    signal.signal(signal.SIGINT, _handle_sigint)
    if hasattr(signal, "SIGTERM"):
        signal.signal(signal.SIGTERM, _handle_sigterm)


def configure_torch_device() -> tuple[torch.device, dict[str, Any]]:
    """Configure PyTorch device with strict <= 7.5 GB VRAM cap when CUDA is available."""
    if torch.cuda.is_available():
        props = torch.cuda.get_device_properties(0)
        total_vram_gb = props.total_memory / (1024 ** 3)
        fraction = min(0.90, VRAM_CAP_GB / max(total_vram_gb, 0.1))
        torch.cuda.set_per_process_memory_fraction(fraction, 0)
        torch.cuda.reset_peak_memory_stats(0)
        return torch.device("cuda"), {
            "device": "cuda",
            "gpu_name": props.name,
            "total_vram_mb": round(total_vram_gb * 1024.0, 2),
            "vram_fraction_cap": round(fraction, 4),
        }
    return torch.device("cpu"), {
        "device": "cpu",
        "gpu_name": None,
        "total_vram_mb": 0.0,
        "vram_fraction_cap": 0.0,
    }


def compute_motion_sad_64x64_pair(
    rgb1: np.ndarray,
    rgb2: np.ndarray,
    device: torch.device,
) -> float:
    """
    Exact replication of MotionSadCore.kt (64x64 RGB, 64 blocks 8x8, top-16 active
    blocks mean, normalized via clamp((activeMean - 5.0) / 43.0, 0.0, 1.0)).
    """
    with torch.inference_mode():
        t1 = torch.from_numpy(rgb1).to(device=device, dtype=torch.int16)
        t2 = torch.from_numpy(rgb2).to(device=device, dtype=torch.int16)
        # Sum L1 over 3 RGB channels -> shape (64, 64)
        l1_map = torch.abs(t1 - t2).sum(dim=2).to(torch.float32)
        # Partition into 8x8 grid of 8x8 blocks -> (8, 8, 8, 8)
        blocks = l1_map.view(
            SAD_BLOCKS_PER_AXIS,
            SAD_BLOCK_SIZE,
            SAD_BLOCKS_PER_AXIS,
            SAD_BLOCK_SIZE,
        ).permute(0, 2, 1, 3).reshape(SAD_TOTAL_BLOCKS, SAD_PIXELS_PER_BLOCK)
        block_means = blocks.sum(dim=1) / (SAD_PIXELS_PER_BLOCK * 3.0)
        top_vals, _ = torch.topk(block_means, SAD_TOP_ACTIVE_BLOCKS)
        active_mean = float(top_vals.mean().item())
        score = (active_mean - 5.0) / 43.0
        return max(0.0, min(1.0, score))


def _apply_col_major_matrix(rgb_norm: np.ndarray, mat_col_major: list[float]) -> np.ndarray:
    """Apply Media3 4x4 column-major RGB matrix to (N, 3) float array in [0, 1]."""
    m = np.array(mat_col_major, dtype=np.float32).reshape(4, 4).T  # convert col-major to row-major
    ones = np.ones((rgb_norm.shape[0], 1), dtype=np.float32)
    rgba = np.concatenate([rgb_norm, ones], axis=1)
    out = rgba @ m.T
    return np.clip(out[:, :3], 0.0, 1.0)


def _compute_preset_signatures() -> dict[str, np.ndarray]:
    """
    Compute canonical [r_share, g_share, b_share, saturation_mean, luma_mean] signature
    for each ColorPreset in ColorPreset.kt over a balanced neutral+chromatic test palette.
    """
    # Canonical balanced palette (neutral grays, skin/warm, cool/cyan, midtones)
    palette = np.array([
        [0.15, 0.15, 0.15],
        [0.50, 0.50, 0.50],
        [0.85, 0.85, 0.85],
        [0.70, 0.45, 0.35],
        [0.30, 0.55, 0.70],
        [0.45, 0.65, 0.35],
        [0.65, 0.35, 0.55],
    ], dtype=np.float32)

    sigs: dict[str, np.ndarray] = {}
    for name, mat in COLOR_PRESET_MATRICES_COL_MAJOR.items():
        transformed = _apply_col_major_matrix(palette, mat)
        rgb_mean = transformed.mean(axis=0)
        total = float(rgb_mean.sum()) + 1e-6
        shares = rgb_mean / total
        # Approximate saturation in HSV terms: (max - min) / (max + eps)
        c_max = transformed.max(axis=1)
        c_min = transformed.min(axis=1)
        sat = np.where(c_max > 1e-4, (c_max - c_min) / (c_max + 1e-6), 0.0).mean()
        luma = (0.299 * transformed[:, 0] + 0.587 * transformed[:, 1] + 0.114 * transformed[:, 2]).mean()
        sigs[name] = np.array([shares[0], shares[1], shares[2], float(sat), float(luma)], dtype=np.float32)
    return sigs


PRESET_SIGNATURES = _compute_preset_signatures()


def match_closest_color_preset(
    r_mean: float,
    g_mean: float,
    b_mean: float,
    sat_mean: float,
    luma_mean: float,
) -> dict[str, Any]:
    """Diagnostic-only nearest ColorPreset match from ColorPreset.kt."""
    total = max(r_mean + g_mean + b_mean, 1e-6)
    obs = np.array([
        r_mean / total,
        g_mean / total,
        b_mean / total,
        sat_mean / 255.0,
        luma_mean / 255.0,
    ], dtype=np.float32)
    weights = np.array([2.5, 2.5, 2.5, 1.5, 0.8], dtype=np.float32)

    distances: list[tuple[str, float]] = []
    for name, sig in PRESET_SIGNATURES.items():
        dist = float(np.sqrt(np.sum(weights * ((obs - sig) ** 2))))
        distances.append((name, round(dist, 5)))
    distances.sort(key=lambda x: x[1])

    return {
        "diagnostic_only": True,
        "closest_color_preset": distances[0][0],
        "top_3_matches": [{"preset": n, "distance": d} for n, d in distances[:3]],
    }


def _safe_unlink(path: Path) -> None:
    """Forcibly unlink a file (handling Windows read-only bits) and assert removal."""
    if not path.exists():
        return
    try:
        os.chmod(path, stat.S_IWRITE | stat.S_IREAD)
    except OSError:
        pass
    path.unlink()
    assert not path.exists(), f"Forced cleanup verification failed: {path} still exists!"


def cleanup_buffer_job(buffer_dir: Path, job_uuid: str) -> bool:
    """Remove all job files and any stray .part/.ytdl files in buffer_dir."""
    errors: list[str] = []
    if buffer_dir.exists():
        for entry in list(buffer_dir.iterdir()):
            if not entry.is_file():
                continue
            name = entry.name
            if name.startswith(job_uuid) or name.endswith(".part") or name.endswith(".ytdl"):
                try:
                    _safe_unlink(entry)
                except Exception as exc:
                    errors.append(f"{entry}: {exc}")
    if errors:
        print(f"[CLEANUP ERROR] {'; '.join(errors)}", file=sys.stderr)
        return False
    return True


def download_video_capped_1080p(url: str, buffer_dir: Path, job_uuid: str) -> Path:
    """Download video via yt-dlp with hard <=1080p cap into isolated UUID file."""
    if not url.lower().startswith("https://"):
        raise ValueError(f"Only HTTPS URLs are permitted: {url}")
    buffer_dir.mkdir(parents=True, exist_ok=True)
    outtmpl = str(buffer_dir / f"{job_uuid}.%(ext)s")
    ydl_opts: dict[str, Any] = {
        "format": "bestvideo[height<=1080][vcodec^=avc1]/bestvideo[height<=1080][ext=mp4]/best[height<=1080]/best",
        "outtmpl": outtmpl,
        "noplaylist": True,
        "quiet": True,
        "no_warnings": True,
        "noprogress": True,
    }
    with yt_dlp.YoutubeDL(ydl_opts) as ydl:
        ydl.download([url])

    candidates = [
        p for p in buffer_dir.iterdir()
        if p.is_file()
        and p.name.startswith(job_uuid)
        and not p.name.endswith((".part", ".ytdl"))
    ]
    if not candidates:
        raise FileNotFoundError(f"yt-dlp completed but no output file found for {job_uuid} in {buffer_dir}")
    return candidates[0]


def _percentile(values: list[float], pct: float) -> float:
    if not values:
        return 0.0
    return float(np.percentile(np.asarray(values, dtype=np.float64), pct))


def _quantize_durations_to_pattern(
    durations_ms: list[float],
    beat_ms: float,
    max_len: int = 8,
    fallback: list[int] | None = None,
) -> list[int]:
    if not durations_ms:
        return list(fallback or [2, 2, 1, 1])
    choices = [1, 2, 4]
    quantized: list[int] = []
    for dur in durations_ms:
        beats_raw = dur / max(beat_ms, 100.0)
        nearest = min(choices, key=lambda c: abs(c - beats_raw))
        quantized.append(nearest)
    # Return a representative cycle of up to max_len elements
    if len(quantized) <= max_len:
        return quantized
    step = len(quantized) / float(max_len)
    return [quantized[int(i * step)] for i in range(max_len)]


def analyze_video_streaming(
    video_path: Path,
    source_url: str,
    bpm_reference: float,
    device: torch.device,
    simulate_error_at_frame: int | None = None,
) -> dict[str, Any]:
    """Stream video frame-by-frame with OpenCV + PyTorch within strict RAM/VRAM caps."""
    cap: cv2.VideoCapture | None = None
    process = psutil.Process()
    peak_ram_bytes = process.memory_info().rss
    use_cuda = device.type == "cuda"
    if use_cuda:
        torch.cuda.reset_peak_memory_stats(0)

    try:
        cap = cv2.VideoCapture(str(video_path))
        if not cap.isOpened():
            raise RuntimeError(f"Unable to open video with OpenCV: {video_path}")

        native_width = int(cap.get(cv2.CAP_PROP_FRAME_WIDTH) or 0)
        native_height = int(cap.get(cv2.CAP_PROP_FRAME_HEIGHT) or 0)
        raw_fps = float(cap.get(cv2.CAP_PROP_FPS) or 0.0)
        fps = raw_fps if 1.0 <= raw_fps <= 240.0 else 30.0
        frame_dt_ms = 1000.0 / fps

        if native_height > 1080:
            print(
                f"[WARN] Source height {native_height}px > 1080px; enforcing immediate downscale.",
                file=sys.stderr,
            )

        if native_height > native_width * 1.1:
            aspect_ratio = "9:16"
        elif native_width > native_height * 1.1:
            aspect_ratio = "16:9"
        else:
            aspect_ratio = "1:1"

        # Streaming state (zero raw frame accumulation)
        frame_idx = 0
        prev_rgb64: np.ndarray | None = None
        stride_sad_prev_rgb64: np.ndarray | None = None
        stride_sad_prev_idx = 0
        sad_stride_frames = max(1, int(round(0.40 * fps)))  # ~400ms temporal stride

        prev_gray_480: np.ndarray | None = None
        prev_rgb_480: np.ndarray | None = None
        prev_hsv_hist: np.ndarray | None = None

        luma_series: list[float] = []
        hist_diff_series: list[float] = []
        l1_diff_series: list[float] = []
        composite_cut_scores: list[tuple[int, float]] = []

        sad_consecutive_scores: list[float] = []
        sad_stride_entries: list[tuple[int, int, float]] = []  # (prev_idx, frame_idx, sad)

        flow_frame_means: list[float] = []
        flow_frame_p90s: list[float] = []
        flow_timeline: list[tuple[int, float]] = []  # (frame_idx, mean_mag)

        # Color histograms (16 bins each) & running sums
        hist_r = np.zeros(16, dtype=np.float64)
        hist_g = np.zeros(16, dtype=np.float64)
        hist_b = np.zeros(16, dtype=np.float64)
        hist_h = np.zeros(16, dtype=np.float64)
        hist_s = np.zeros(16, dtype=np.float64)
        hist_v = np.zeros(16, dtype=np.float64)
        color_samples = 0
        r_sum = g_sum = b_sum = sat_sum = luma_sum = luma_sq_sum = 0.0

        flow_stride = 2 if fps >= 45.0 else 1

        while True:
            ret, frame_bgr = cap.read()
            if not ret or frame_bgr is None:
                break

            if simulate_error_at_frame is not None and frame_idx >= simulate_error_at_frame:
                raise RuntimeError(f"Simulated mid-analysis error at frame {frame_idx}")

            # Defensive 1080p cap if an exotic stream exceeded 1080p
            if frame_bgr.shape[0] > 1080:
                scale = 1080.0 / float(frame_bgr.shape[0])
                frame_bgr = cv2.resize(
                    frame_bgr,
                    (int(round(frame_bgr.shape[1] * scale)), 1080),
                    interpolation=cv2.INTER_AREA,
                )

            # Downscale immediately to working resolutions (480x270 & 64x64)
            frame_480_bgr = cv2.resize(frame_bgr, (FLOW_WIDTH, FLOW_HEIGHT), interpolation=cv2.INTER_AREA)
            frame_480_rgb = cv2.cvtColor(frame_480_bgr, cv2.COLOR_BGR2RGB)
            frame_480_gray = cv2.cvtColor(frame_480_bgr, cv2.COLOR_BGR2GRAY)
            frame_480_hsv = cv2.cvtColor(frame_480_bgr, cv2.COLOR_BGR2HSV)

            rgb64 = cv2.resize(frame_480_rgb, (SAD_FRAME_SIZE, SAD_FRAME_SIZE), interpolation=cv2.INTER_AREA)

            # Luminance & HSV histogram for cut/flash detection
            mean_luma = float(frame_480_gray.mean())
            luma_series.append(mean_luma)

            hsv_hist = cv2.calcHist([frame_480_hsv], [0, 1], None, [16, 8], [0, 180, 0, 256])
            cv2.normalize(hsv_hist, hsv_hist, alpha=1.0, beta=0.0, norm_type=cv2.NORM_L1)

            if prev_hsv_hist is not None and prev_rgb_480 is not None:
                hist_dist = float(cv2.compareHist(prev_hsv_hist, hsv_hist, cv2.HISTCMP_BHATTACHARYYA))
                l1_norm = float(np.mean(np.abs(frame_480_rgb.astype(np.int16) - prev_rgb_480.astype(np.int16))) / 255.0)
                hist_diff_series.append(hist_dist)
                l1_diff_series.append(l1_norm)
                composite = 0.65 * hist_dist + 0.35 * min(1.0, l1_norm * 2.2)
                composite_cut_scores.append((frame_idx, composite))

            # Exact 64x64 Active-Block SAD
            if prev_rgb64 is not None:
                sad_c = compute_motion_sad_64x64_pair(prev_rgb64, rgb64, device)
                sad_consecutive_scores.append(sad_c)

            if stride_sad_prev_rgb64 is None:
                stride_sad_prev_rgb64 = rgb64
                stride_sad_prev_idx = frame_idx
            elif frame_idx - stride_sad_prev_idx >= sad_stride_frames:
                sad_s = compute_motion_sad_64x64_pair(stride_sad_prev_rgb64, rgb64, device)
                sad_stride_entries.append((stride_sad_prev_idx, frame_idx, sad_s))
                stride_sad_prev_rgb64 = rgb64
                stride_sad_prev_idx = frame_idx

            # Dense Optical Flow on 480x270
            if prev_gray_480 is not None and (frame_idx % flow_stride == 0):
                flow = cv2.calcOpticalFlowFarneback(
                    prev_gray_480,
                    frame_480_gray,
                    None,
                    0.5,
                    3,
                    15,
                    3,
                    5,
                    1.2,
                    0,
                )
                amp_ctx = torch.amp.autocast("cuda", dtype=torch.float16) if use_cuda else nullcontext()
                with torch.inference_mode(), amp_ctx:
                    flow_t = torch.from_numpy(flow).to(device=device, dtype=torch.float32)
                    mag = torch.sqrt(flow_t[..., 0] ** 2 + flow_t[..., 1] ** 2)
                    f_mean = float(mag.mean().item())
                    f_p90 = float(torch.quantile(mag.reshape(-1), 0.90).item())
                    del flow_t, mag
                flow_frame_means.append(f_mean)
                flow_frame_p90s.append(f_p90)
                flow_timeline.append((frame_idx, f_mean))

            # Color histograms & statistics every 5th frame
            if frame_idx % 5 == 0:
                hist_r += np.histogram(frame_480_rgb[..., 0], bins=16, range=(0, 256))[0]
                hist_g += np.histogram(frame_480_rgb[..., 1], bins=16, range=(0, 256))[0]
                hist_b += np.histogram(frame_480_rgb[..., 2], bins=16, range=(0, 256))[0]
                hist_h += np.histogram(frame_480_hsv[..., 0], bins=16, range=(0, 180))[0]
                hist_s += np.histogram(frame_480_hsv[..., 1], bins=16, range=(0, 256))[0]
                hist_v += np.histogram(frame_480_hsv[..., 2], bins=16, range=(0, 256))[0]

                r_sum += float(frame_480_rgb[..., 0].mean())
                g_sum += float(frame_480_rgb[..., 1].mean())
                b_sum += float(frame_480_rgb[..., 2].mean())
                sat_sum += float(frame_480_hsv[..., 1].mean())
                luma_sum += mean_luma
                luma_sq_sum += float((frame_480_gray.astype(np.float32) ** 2).mean())
                color_samples += 1

            prev_rgb64 = rgb64
            prev_gray_480 = frame_480_gray
            prev_rgb_480 = frame_480_rgb
            prev_hsv_hist = hsv_hist
            frame_idx += 1

            # Periodic RAM safety check
            if frame_idx % 15 == 0:
                rss = process.memory_info().rss
                peak_ram_bytes = max(peak_ram_bytes, rss)
                if rss > RAM_ABORT_THRESHOLD_BYTES:
                    raise MemoryError(
                        f"RAM safety limit exceeded: {rss / (1024 ** 3):.2f} GB > 15.2 GB"
                    )
                if rss > RAM_GC_THRESHOLD_BYTES:
                    gc.collect()
                    if use_cuda:
                        torch.cuda.empty_cache()

        if frame_idx < 2:
            raise RuntimeError("Video contains fewer than 2 decodable frames.")

        duration_ms = frame_idx * frame_dt_ms

        # Flash transient detection (1-2 frame bright spikes)
        flash_frames: set[int] = set()
        flash_spikes_count = 0
        i = 1
        while i < len(luma_series) - 1:
            if luma_series[i] - luma_series[i - 1] >= 32.0:
                # Check recovery within next 3 frames
                peak_val = max(luma_series[i], luma_series[min(i + 1, len(luma_series) - 1)])
                recovered = False
                for lookahead in range(i + 1, min(i + 4, len(luma_series))):
                    if peak_val - luma_series[lookahead] >= 28.0:
                        recovered = True
                        break
                if recovered:
                    flash_spikes_count += 1
                    flash_frames.add(i)
                    flash_frames.add(i + 1)
                    i += 3
                    continue
            i += 1

        # Hard cut detection using adaptive robust threshold (median + 3.2 * MAD)
        cut_frames: list[int] = []
        if composite_cut_scores:
            scores_arr = np.array([s for _, s in composite_cut_scores], dtype=np.float64)
            med = float(np.median(scores_arr))
            mad = float(np.median(np.abs(scores_arr - med)))
            threshold = max(0.32, med + 3.2 * max(mad, 0.02))
            min_cut_frames = max(1, int(round(MIN_CUT_INTERVAL_MS / frame_dt_ms)))
            last_cut_f = -min_cut_frames
            for f_idx, score in composite_cut_scores:
                if f_idx in flash_frames:
                    continue
                if score >= threshold and (f_idx - last_cut_f) >= min_cut_frames:
                    cut_frames.append(f_idx)
                    last_cut_f = f_idx

        cut_frame_set = set(cut_frames)
        # Filter out SAD/Flow pairs that cross a hard cut boundary
        intra_sad_consec = [
            s for idx, s in enumerate(sad_consecutive_scores, start=1) if idx not in cut_frame_set
        ]
        if not intra_sad_consec:
            intra_sad_consec = sad_consecutive_scores

        sad_stride_scores = [
            s
            for prev_i, cur_i, s in sad_stride_entries
            if not any(prev_i < cf <= cur_i for cf in cut_frames)
        ]
        all_sad_samples = sad_stride_scores if sad_stride_scores else intra_sad_consec

        # Shot intervals
        boundaries_ms = [0.0] + [f * frame_dt_ms for f in cut_frames] + [duration_ms]
        shot_durations_ms = [
            max(1.0, boundaries_ms[k + 1] - boundaries_ms[k])
            for k in range(len(boundaries_ms) - 1)
        ]

        # Section-sliced beat patterns
        beat_ms = 60000.0 / max(bpm_reference, 40.0)
        intro_durs: list[float] = []
        buildup_durs: list[float] = []
        drop_durs: list[float] = []
        breakdown_durs: list[float] = []
        climax_durs: list[float] = []
        for k, dur in enumerate(shot_durations_ms):
            mid_progress = ((boundaries_ms[k] + boundaries_ms[k + 1]) * 0.5) / max(duration_ms, 1.0)
            if mid_progress < 0.15:
                intro_durs.append(dur)
            elif mid_progress < 0.35:
                buildup_durs.append(dur)
            elif mid_progress < 0.60:
                drop_durs.append(dur)
            elif mid_progress < 0.75:
                breakdown_durs.append(dur)
            else:
                climax_durs.append(dur)

        # SAD regime distribution aligned with AiDirectorCore.kt thresholds
        sad_arr = np.asarray(all_sad_samples, dtype=np.float64) if all_sad_samples else np.array([0.0])
        dead_static_ratio = float(np.mean(sad_arr < DEAD_MOTION_THRESHOLD))
        calm_alive_ratio = float(np.mean((sad_arr >= DEAD_MOTION_THRESHOLD) & (sad_arr <= CALM_ALIVE_MAX_SCORE)))
        high_motion_ratio = float(np.mean(sad_arr > CALM_ALIVE_MAX_SCORE))

        regime_jumps = 0
        for idx in range(1, len(all_sad_samples)):
            if abs(all_sad_samples[idx] - all_sad_samples[idx - 1]) >= REGIME_JUMP_THRESHOLD:
                regime_jumps += 1
        regime_jump_rate = regime_jumps / max(1, len(all_sad_samples) - 1)

        # Optical flow speed-ramp & slow-mo estimation
        flow_mean = float(np.mean(flow_frame_means)) if flow_frame_means else 0.0
        flow_p90 = _percentile(flow_frame_p90s, 90)
        kinetic_variance = float(np.var(flow_frame_means)) if flow_frame_means else 0.0

        speed_ramp_shots = 0
        slow_mo_shots = 0
        long_shots = 0
        win_frames = max(3, int(round(0.25 * fps / flow_stride)))
        for k in range(len(boundaries_ms) - 1):
            s_ms, e_ms = boundaries_ms[k], boundaries_ms[k + 1]
            if (e_ms - s_ms) < 600.0:
                continue
            long_shots += 1
            s_f = int(round(s_ms / frame_dt_ms)) + 1
            e_f = int(round(e_ms / frame_dt_ms)) - 1
            shot_flows = [mag for f_i, mag in flow_timeline if s_f <= f_i <= e_f]
            if len(shot_flows) >= win_frames * 2:
                sub_means = [
                    float(np.mean(shot_flows[j:j + win_frames]))
                    for j in range(0, len(shot_flows) - win_frames + 1, win_frames)
                ]
                if sub_means and (max(sub_means) / max(min(sub_means), 0.15)) >= 2.2:
                    speed_ramp_shots += 1
            if len(shot_flows) >= 2:
                shot_f_mean = float(np.mean(shot_flows))
                flow_jerk_ratio = float(np.mean(np.abs(np.diff(shot_flows)))) / (shot_f_mean + 0.25)
                if (0.35 <= shot_f_mean <= 2.2 and float(np.std(shot_flows)) < 1.1) or (
                    0.30 <= shot_f_mean <= 8.5 and flow_jerk_ratio < 0.38
                ):
                    slow_mo_shots += 1

        est_speed_ramp_prob = speed_ramp_shots / max(1, long_shots)
        est_slow_mo_prob = slow_mo_shots / max(1, long_shots)

        # Color diagnostics
        c_n = max(1, color_samples)
        r_mean = r_sum / c_n
        g_mean = g_sum / c_n
        b_mean = b_sum / c_n
        sat_mean = sat_sum / c_n
        luma_mean = luma_sum / c_n
        luma_std = math.sqrt(max(0.0, (luma_sq_sum / c_n) - (luma_mean ** 2)))

        def _norm_hist(h: np.ndarray) -> list[float]:
            s = float(h.sum())
            return [round(float(x / s), 5) if s > 0 else 0.0 for x in h]

        color_diag = match_closest_color_preset(r_mean, g_mean, b_mean, sat_mean, luma_mean)

        peak_ram_bytes = max(peak_ram_bytes, process.memory_info().rss)
        peak_vram_mb = (
            round(torch.cuda.max_memory_allocated(0) / (1024 ** 2), 2) if use_cuda else 0.0
        )

        cuts_per_min = len(cut_frames) / max(duration_ms / 60000.0, 1e-4)
        flash_per_min = flash_spikes_count / max(duration_ms / 60000.0, 1e-4)

        return {
            "source_url": source_url,
            "video_metrics": {
                "width": native_width,
                "height": min(native_height, 1080),
                "native_height": native_height,
                "fps": round(fps, 3),
                "frame_count": frame_idx,
                "duration_ms": round(duration_ms, 1),
                "aspect_ratio": aspect_ratio,
                "cuts_count": len(cut_frames),
                "cuts_per_minute": round(cuts_per_min, 2),
                "clip_duration_ms": {
                    "min": round(min(shot_durations_ms), 1),
                    "p25": round(_percentile(shot_durations_ms, 25), 1),
                    "median": round(_percentile(shot_durations_ms, 50), 1),
                    "p75": round(_percentile(shot_durations_ms, 75), 1),
                    "max": round(max(shot_durations_ms), 1),
                    "mean": round(float(np.mean(shot_durations_ms)), 1),
                },
                "flash_spikes_count": flash_spikes_count,
                "flash_spikes_per_minute": round(flash_per_min, 2),
                "estimated_flash_vfx_recommended": flash_per_min >= 4.0,
                "estimated_patterns": {
                    "introPattern": _quantize_durations_to_pattern(intro_durs, beat_ms, 4, [2, 2, 1, 2]),
                    "buildupPattern": _quantize_durations_to_pattern(buildup_durs, beat_ms, 6, [2, 1, 2, 1, 2, 1]),
                    "dropPatternShort": _quantize_durations_to_pattern(drop_durs, beat_ms, 7, [2, 1, 1, 2, 1, 1, 1]),
                    "dropPatternLong": _quantize_durations_to_pattern(drop_durs, beat_ms, 8, [2, 2, 1, 1, 2, 1, 1, 1]),
                    "breakdownPattern": _quantize_durations_to_pattern(breakdown_durs, beat_ms, 4, [4, 2, 4]),
                    "climaxPattern": _quantize_durations_to_pattern(climax_durs, beat_ms, 6, [1, 1, 2, 1, 1, 1]),
                },
            },
            "motion_sad_64x64": {
                "sad_mean": round(float(np.mean(sad_arr)), 4),
                "sad_median": round(float(np.median(sad_arr)), 4),
                "sad_p75": round(_percentile(sad_arr.tolist(), 75), 4),
                "sad_p90": round(_percentile(sad_arr.tolist(), 90), 4),
                "dead_static_ratio": round(dead_static_ratio, 4),
                "calm_alive_ratio": round(calm_alive_ratio, 4),
                "high_motion_ratio": round(high_motion_ratio, 4),
                "regime_jump_rate": round(regime_jump_rate, 4),
            },
            "optical_flow_480x270": {
                "flow_mean_magnitude": round(flow_mean, 4),
                "flow_p90_magnitude": round(flow_p90, 4),
                "kinetic_variance": round(kinetic_variance, 4),
                "estimated_speed_ramp_probability": round(est_speed_ramp_prob, 4),
                "estimated_slow_mo_probability": round(est_slow_mo_prob, 4),
            },
            "color_diagnostics": {
                "mean_luminance": round(luma_mean, 2),
                "contrast_luma_std": round(luma_std, 2),
                "mean_saturation": round(sat_mean, 2),
                "mean_rgb": {
                    "r": round(r_mean, 2),
                    "g": round(g_mean, 2),
                    "b": round(b_mean, 2),
                },
                "histograms_16bin": {
                    "r": _norm_hist(hist_r),
                    "g": _norm_hist(hist_g),
                    "b": _norm_hist(hist_b),
                    "h": _norm_hist(hist_h),
                    "s": _norm_hist(hist_s),
                    "v": _norm_hist(hist_v),
                },
                **color_diag,
            },
            "hardware_telemetry": {
                "peak_ram_mb": round(peak_ram_bytes / (1024 ** 2), 2),
                "ram_limit_mb": 16384,
                "peak_vram_mb": peak_vram_mb,
                "vram_limit_mb": 8192,
                "device": device.type,
            },
        }
    finally:
        if cap is not None:
            cap.release()
        prev_rgb64 = None
        stride_sad_prev_rgb64 = None
        prev_gray_480 = None
        prev_rgb_480 = None
        prev_hsv_hist = None
        gc.collect()
        if use_cuda:
            torch.cuda.empty_cache()


def synthesize_calibrated_profile(
    analyses: list[dict[str, Any]],
    profile_id: str,
) -> dict[str, Any]:
    """Derive ReferenceDirectorProfile-compatible JSON from 1 or more video analyses."""
    p25_cuts = [a["video_metrics"]["clip_duration_ms"]["p25"] for a in analyses]
    p75_cuts = [a["video_metrics"]["clip_duration_ms"]["p75"] for a in analyses]
    med_cuts = [a["video_metrics"]["clip_duration_ms"]["median"] for a in analyses]
    sad_means = [a["motion_sad_64x64"]["sad_mean"] for a in analyses]
    calm_ratios = [a["motion_sad_64x64"]["calm_alive_ratio"] for a in analyses]
    high_ratios = [a["motion_sad_64x64"]["high_motion_ratio"] for a in analyses]
    ramp_probs = [a["optical_flow_480x270"]["estimated_speed_ramp_probability"] for a in analyses]
    slow_probs = [a["optical_flow_480x270"]["estimated_slow_mo_probability"] for a in analyses]

    med_p25 = float(np.median(p25_cuts))
    med_p75 = float(np.median(p75_cuts))
    med_cut = float(np.median(med_cuts))
    med_sad = float(np.median(sad_means))
    med_calm = float(np.median(calm_ratios))
    med_high = float(np.median(high_ratios))
    med_ramp = float(np.median(ramp_probs))
    med_slow = float(np.median(slow_probs))

    # Pick pattern from the video closest to median cut duration
    closest_idx = min(range(len(analyses)), key=lambda i: abs(med_cuts[i] - med_cut))
    patterns = analyses[closest_idx]["video_metrics"]["estimated_patterns"]

    min_cut_ms = int(max(380, min(750, round(med_p25 * 0.75))))
    min_calm_ms = int(max(1150, min(2200, round(max(med_cut * 1.15, med_p75 * 0.90)))))
    max_calm_ms = int(max(min_calm_ms + 450, min(3200, round(med_p75 * 1.45))))

    high_weight = round(max(0.55, min(0.92, 0.65 + med_high * 0.30)), 3)
    buildup_weight = round(max(0.25, min(0.65, 0.30 + med_sad * 0.35)), 3)
    calm_inv_weight = round(max(0.35, min(0.90, 0.45 + med_calm * 0.55)), 3)
    calm_bonus = round(max(0.10, min(0.40, 0.15 + med_calm * 0.35)), 3)

    speed_ramp_prob = round(max(0.25, min(0.48, med_ramp * 0.80)), 3)
    slow_mo_prob = round(max(0.35, min(0.58, max(0.42, med_slow * 1.15))), 3)
    calm_slow_mo_prob = round(max(0.45, min(0.68, slow_mo_prob + 0.08)), 3)
    speed_ramp_min_motion = round(max(0.18, min(0.28, 0.14 + med_sad * 0.08)), 3)

    return {
        "profileId": profile_id,
        "schemaVersion": SCHEMA_VERSION,
        "introPattern": patterns["introPattern"],
        "buildupPattern": patterns["buildupPattern"],
        "dropPatternShort": patterns["dropPatternShort"],
        "dropPatternLong": patterns["dropPatternLong"],
        "breakdownPattern": patterns["breakdownPattern"],
        "climaxPattern": patterns["climaxPattern"],
        "climaxFinalBurstPattern": [1, 1, 2, 1, 1, 1],
        "minCutTimelineMs": min_cut_ms,
        "minCalmCutTimelineMs": min_calm_ms,
        "maxCalmCutTimelineMs": max_calm_ms,
        "breakdownEnergyMax": round(0.40 + min(0.12, med_calm * 0.25), 3),
        "dropEnergyMin": round(0.72 - min(0.08, med_high * 0.12), 3),
        "climaxStartProgress": 0.76,
        "enableIntroWindowOnLongReels": med_calm >= 0.18,
        "calmCadenceShortMs": 6800,
        "calmCadenceMediumMs": 8200,
        "calmCadenceLongMs": 9500,
        "highEnergyMotionWeight": high_weight,
        "buildupMotionWeight": buildup_weight,
        "calmInverseMotionWeight": calm_inv_weight,
        "calmAliveBonus": calm_bonus,
        "speedRampMinMotionScore": speed_ramp_min_motion,
        "speedRampProbability": speed_ramp_prob,
        "adaptiveSlowMoProbability": slow_mo_prob,
        "calmSlowMoProbability": calm_slow_mo_prob,
        "slowMoSpeedFactor": 0.5,
    }


def _collect_urls(args: argparse.Namespace) -> list[str]:
    urls = list(args.urls or [])
    if args.urls_file:
        p = Path(args.urls_file)
        if not p.exists():
            raise FileNotFoundError(f"--urls-file not found: {p}")
        for line in p.read_text(encoding="utf-8").splitlines():
            stripped = line.strip()
            if stripped and not stripped.startswith("#"):
                urls.append(stripped)
    if not urls:
        raise ValueError("Provide at least one URL argument or --urls-file.")
    return urls


def main() -> int:
    install_signal_handlers()
    repo_root = Path(__file__).resolve().parent.parent

    parser = argparse.ArgumentParser(
        description="Orange-Beat DOE Offline Reference Reel Analyzer (yt-dlp + OpenCV + PyTorch)"
    )
    parser.add_argument("urls", nargs="*", help="One or more video URLs supported by yt-dlp")
    parser.add_argument("--urls-file", type=str, default=None, help="Path to file with one URL per line")
    parser.add_argument(
        "--buffer-dir",
        type=str,
        default=str(repo_root / ".tmp" / "buffer"),
        help="Temporary download buffer directory (default: <repo_root>/.tmp/buffer)",
    )
    parser.add_argument(
        "--output",
        type=str,
        default=str(repo_root / "execution" / "output" / "reference_director_profile.json"),
        help="Output JSON report path",
    )
    parser.add_argument(
        "--aggregate",
        action="store_true",
        help="Fuse multiple reference URLs statistically into a single calibrated profile",
    )
    parser.add_argument(
        "--bpm-reference",
        type=float,
        default=136.0,
        help="Reference BPM for beat-pattern quantization (default: 136.0)",
    )
    parser.add_argument(
        "--profile-id",
        type=str,
        default="doe-reference-calibrated-v1",
        help="Identifier stored in calibrated_director_profile.profileId",
    )
    parser.add_argument(
        "--simulate-error-at-frame",
        type=int,
        default=None,
        help="Internal dry-run flag: raise an error at frame N to verify forced buffer cleanup",
    )
    args = parser.parse_args()

    urls = _collect_urls(args)
    if len(urls) > 1 and not args.aggregate:
        print(
            "[INFO] Multiple URLs provided without --aggregate; enabling statistical aggregation automatically.",
            file=sys.stderr,
        )

    buffer_dir = Path(args.buffer_dir).resolve()
    buffer_dir.mkdir(parents=True, exist_ok=True)
    output_path = Path(args.output).resolve()
    output_path.parent.mkdir(parents=True, exist_ok=True)

    device, device_info = configure_torch_device()
    analyses: list[dict[str, Any]] = []
    all_cleaned = True

    for idx, url in enumerate(urls, start=1):
        job_uuid = uuid.uuid4().hex
        t0 = time.monotonic()
        try:
            print(f"[{idx}/{len(urls)}] Downloading (<=1080p) -> buffer UUID {job_uuid}...", file=sys.stderr)
            video_path = download_video_capped_1080p(url, buffer_dir, job_uuid)
            print(f"[{idx}/{len(urls)}] Streaming analysis on {device.type.upper()}...", file=sys.stderr)
            result = analyze_video_streaming(
                video_path=video_path,
                source_url=url,
                bpm_reference=args.bpm_reference,
                device=device,
                simulate_error_at_frame=args.simulate_error_at_frame,
            )
            result["elapsed_sec"] = round(time.monotonic() - t0, 2)
            analyses.append(result)
        finally:
            cleaned = cleanup_buffer_job(buffer_dir, job_uuid)
            all_cleaned = all_cleaned and cleaned

    calibrated_profile = synthesize_calibrated_profile(analyses, args.profile_id)
    peak_ram_mb = max(a["hardware_telemetry"]["peak_ram_mb"] for a in analyses)
    peak_vram_mb = max(a["hardware_telemetry"]["peak_vram_mb"] for a in analyses)

    payload: dict[str, Any] = {
        "schema_version": SCHEMA_VERSION,
        "generated_at_utc": datetime.now(timezone.utc).isoformat(),
        "aggregated": len(analyses) > 1 or bool(args.aggregate),
        "sources_count": len(analyses),
        "bpm_reference": args.bpm_reference,
        "hardware_telemetry": {
            **device_info,
            "peak_ram_mb": peak_ram_mb,
            "ram_limit_mb": 16384,
            "peak_vram_mb": peak_vram_mb,
            "vram_limit_mb": 8192,
            "buffer_dir": str(buffer_dir),
            "buffer_cleaned_verified": all_cleaned,
        },
        "calibrated_director_profile": calibrated_profile,
        "sources": analyses,
    }

    output_path.write_text(json.dumps(payload, indent=2), encoding="utf-8")
    print(f"[OK] Calibrated profile written to: {output_path}", file=sys.stderr)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
