#!/usr/bin/env python3
"""Probe fixed-shape torch.export compatibility for the official DeFormer model.

Run inside the official DeFormer environment after obtaining an authorised checkpoint.
This intentionally stops before ExecuTorch lowering: a successful torch.export is not
proof that XNNPACK or Android supports every operator in the graph.
"""
from __future__ import annotations

import argparse
import json
import time
from pathlib import Path

import torch
from deformer import load_model


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--checkpoint", required=True, type=Path)
    parser.add_argument("--output", type=Path, default=Path("deformer-export-probe"))
    parser.add_argument("--atol", type=float, default=1e-5)
    parser.add_argument("--rtol", type=float, default=1e-4)
    args = parser.parse_args()

    if not args.checkpoint.is_file():
        parser.error(f"checkpoint does not exist: {args.checkpoint}")
    if args.atol < 0 or args.rtol < 0:
        parser.error("tolerances must be non-negative")

    started = time.perf_counter()
    model = load_model(str(args.checkpoint), device="cpu").eval()
    cfg = model.cfg
    channels = int(cfg.audio_channels)
    samples = int(cfg.segment_samples)
    if channels != 2:
        raise RuntimeError(f"Expected stereo model input, got {channels} channels")
    example = torch.zeros((1, channels, samples), dtype=torch.float32)

    with torch.inference_mode():
        eager = model(example)

    export_started = time.perf_counter()
    exported_program = torch.export.export(model, (example,))
    export_seconds = time.perf_counter() - export_started
    exported_module = exported_program.module()

    with torch.inference_mode():
        exported = exported_module(example)

    if eager.shape != exported.shape:
        raise RuntimeError(f"Output shape mismatch: eager={tuple(eager.shape)}, exported={tuple(exported.shape)}")
    if not torch.isfinite(eager).all() or not torch.isfinite(exported).all():
        raise RuntimeError("Non-finite values found in eager or exported output")

    difference = (eager - exported).abs()
    max_abs = float(difference.max().item())
    mean_abs = float(difference.mean().item())
    close = bool(torch.allclose(eager, exported, atol=args.atol, rtol=args.rtol))

    args.output.mkdir(parents=True, exist_ok=True)
    exported_program.save(str(args.output / "deformer_s_exported.pt2"))

    graph = exported_program.graph_module.graph
    operators = sorted({
        str(node.target)
        for node in graph.nodes
        if node.op == "call_function"
    })
    report = {
        "model": "DeFormer-S",
        "checkpoint_name": args.checkpoint.name,
        "torch_version": torch.__version__,
        "input_shape": list(example.shape),
        "output_shape": list(eager.shape),
        "export_succeeded": True,
        "exported_vs_eager_allclose": close,
        "atol": args.atol,
        "rtol": args.rtol,
        "max_absolute_error": max_abs,
        "mean_absolute_error": mean_abs,
        "export_seconds": round(export_seconds, 3),
        "total_seconds": round(time.perf_counter() - started, 3),
        "graph_node_count": sum(1 for _ in graph.nodes),
        "call_function_targets": operators,
        "artifact": "deformer_s_exported.pt2",
        "limitations": [
            "This is fixed-shape CPU torch.export only.",
            "It does not test ExecuTorch lowering, XNNPACK operator coverage, Android runtime, memory, or thermal behaviour.",
            "A passing numerical comparison on a zero input is only a smoke test; validate representative audio tensors before any integration.",
        ],
    }
    (args.output / "export_probe.json").write_text(json.dumps(report, indent=2) + "\\n", encoding="utf-8")
    print(json.dumps(report, indent=2))
    if not close:
        raise SystemExit("Exported output differs from eager PyTorch beyond the configured tolerances.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
