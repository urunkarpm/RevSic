#!/usr/bin/env python3
"""Run the official DeFormer package and write a reproducible diagnostics report."""
from __future__ import annotations

import argparse
import json
import os
import sys
import time
from pathlib import Path

import numpy as np

from metrics import measure_outputs

SLOT_NAMES = (
    "drums", "bass", "vocals", "piano", "ac_guitar", "e_guitar",
    "wind", "pitched_perc", "keys", "sitar", "sfx", "strings",
)


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Experimental DeFormer-S separation for RevSic.")
    parser.add_argument("--input", required=True, type=Path, help="authorised local audio file")
    parser.add_argument("--checkpoint", required=True, type=Path, help="official DeFormer-S checkpoint")
    parser.add_argument("--output", required=True, type=Path, help="directory for WAV stems and report")
    parser.add_argument("--device", choices=("cpu", "cuda"), default="cpu")
    parser.add_argument("--overlap", type=float, default=0.5)
    parser.add_argument("--stems", default=",".join(SLOT_NAMES),
                        help="comma-separated official slot names (default: all 12)")
    return parser.parse_args()


def main() -> int:
    args = parse_args()
    if not args.input.is_file():
        raise SystemExit(f"Input audio does not exist: {args.input}")
    if not args.checkpoint.is_file():
        raise SystemExit(f"Checkpoint does not exist: {args.checkpoint}")
    if not 0.0 <= args.overlap < 1.0:
        raise SystemExit("--overlap must be in [0, 1)")
    requested = tuple(dict.fromkeys(part.strip() for part in args.stems.split(",") if part.strip()))
    unknown = sorted(set(requested) - set(SLOT_NAMES))
    if not requested or unknown:
        raise SystemExit(f"Invalid --stems. Unknown: {unknown}; valid slots: {', '.join(SLOT_NAMES)}")

    try:
        import torch
        from deformer import Separator, load_model, read_audio, write_audio
    except ImportError as exc:
        raise SystemExit(
            "DeFormer dependencies are missing. Run this from the official DeFormer Pixi environment."
        ) from exc

    if args.device == "cuda" and not torch.cuda.is_available():
        raise SystemExit("CUDA was requested but PyTorch reports no available CUDA device.")

    args.output.mkdir(parents=True, exist_ok=True)
    source, sample_rate = read_audio(args.input)
    if source.ndim != 2 or source.shape[0] not in (1, 2) or source.shape[-1] < 1:
        raise SystemExit("Input must decode to non-empty mono or stereo audio.")
    if int(sample_rate) <= 0:
        raise SystemExit(f"Decoder returned an invalid sample rate: {sample_rate}")
    if not torch.isfinite(source).all():
        raise SystemExit("Input audio contains NaN or infinite samples.")
    # The model is stereo-trained. Match the upstream Separator's mono policy
    # explicitly so output shape checks and residual metrics use the same mix.
    if source.shape[0] == 1:
        source = source.repeat(2, 1)

    def sync_device() -> None:
        # CUDA work is asynchronous; synchronize at timing boundaries so the
        # benchmark measures completed inference rather than kernel submission.
        if args.device == "cuda":
            torch.cuda.synchronize()

    started = time.perf_counter()
    model = load_model(str(args.checkpoint), device=args.device)
    separator = Separator(model, overlap=args.overlap, batch_size=1)
    sync_device()
    model_loaded = time.perf_counter()
    with torch.inference_mode():
        separated = separator.separate(source, sample_rate, stems=requested)
    sync_device()
    finished = time.perf_counter()

    returned = set(separated)
    expected = set(requested)
    missing = sorted(expected - returned)
    unexpected = sorted(returned - expected)
    if missing or unexpected:
        raise RuntimeError(
            f"Unexpected DeFormer stem set; missing={missing}, unexpected={unexpected}"
        )

    outputs: dict[str, np.ndarray] = {}
    validated_tensors = {}
    for name in requested:
        tensor = separated[name]
        array = tensor.detach().float().cpu().numpy()
        if array.shape != tuple(source.shape):
            raise RuntimeError(f"{name} output shape {array.shape} does not match input {tuple(source.shape)}")
        if not np.isfinite(array).all():
            raise RuntimeError(f"{name} contains non-finite output samples")
        outputs[name] = array
        validated_tensors[name] = tensor

    # Write only after every requested stem has passed validation, avoiding a
    # directory containing a misleading partial set when one output is invalid.
    for name, tensor in validated_tensors.items():
        write_audio(args.output / f"{name}.wav", tensor, sample_rate, subtype="PCM_24")

    report = measure_outputs(source.numpy(), outputs, sample_rate)
    elapsed = finished - started
    duration = report["duration_seconds"]
    peak_rss_raw = None
    peak_rss_unit = None
    peak_rss_bytes = None
    try:
        import resource

        peak_rss_raw = int(resource.getrusage(resource.RUSAGE_SELF).ru_maxrss)
        # getrusage reports bytes on macOS and KiB on Linux and the BSDs.
        peak_rss_unit = "bytes" if sys.platform == "darwin" else "KiB"
        peak_rss_bytes = peak_rss_raw if sys.platform == "darwin" else peak_rss_raw * 1024
    except (ImportError, AttributeError, OSError):
        # Keep the benchmark usable on platforms without the resource module.
        pass
    report.update({
        "model": "DeFormer-S",
        "checkpoint": args.checkpoint.name,
        "device": args.device,
        "overlap": args.overlap,
        "batch_size": 1,
        "model_load_seconds": round(model_loaded - started, 3),
        "separation_seconds": round(finished - model_loaded, 3),
        "total_seconds": round(elapsed, 3),
        "real_time_factor": round(elapsed / max(duration, 1e-9), 4),
        "peak_rss_raw": peak_rss_raw,
        "peak_rss_raw_unit": peak_rss_unit,
        "peak_rss_bytes": peak_rss_bytes,
        "peak_rss_platform": sys.platform,
        "torch_version": torch.__version__,
        "cuda_version": torch.version.cuda,
        "input_file": args.input.name,
        "output_format": "WAV PCM_24",
        "note": "Reconstruction residual is diagnostic only, not a separation-quality score.",
    })
    report_path = args.output / "benchmark.json"
    report_path.write_text(json.dumps(report, indent=2) + os.linesep, encoding="utf-8")
    print(json.dumps(report, indent=2))
    print(f"\nWrote stems and report to: {args.output}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
