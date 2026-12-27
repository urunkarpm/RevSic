# RevSic DeFormer-S experiment

This is an isolated desktop feasibility harness for the official [Meta DeFormer](https://github.com/facebookresearch/DeFormer) implementation. It does **not** replace RevSic's Android HTDemucs engine and does not bundle DeFormer source code, checkpoints, PyTorch, or model weights.

## Why this is separate

The official DeFormer-S checkpoint is a 46M-parameter model. The reference implementation runs PyTorch inference on fixed 4-second, 44.1 kHz stereo windows and reconstructs full tracks with overlapping-window averaging. The upstream release environment is pinned around Python 3.12 and PyTorch 2.15; its published evaluation was performed on an NVIDIA H100. This harness lets us establish an honest desktop baseline before attempting mobile export.

## 1. Obtain the official model

1. Read and accept the model access conditions on the [official Hugging Face model page](https://huggingface.co/facebook/DeFormer).
2. Clone the official repository separately. Do not copy its source into RevSic:

   ```bash
   git clone https://github.com/facebookresearch/DeFormer.git ../DeFormer
   cd ../DeFormer
   ```

3. Follow the upstream README to install its pinned Pixi environment and download the DeFormer-S release checkpoint. The checkpoint is not included in RevSic.

The upstream repository and checkpoints are licensed CC BY-NC 4.0. Keep this experiment non-commercial, preserve attribution and licence notices when redistributing any covered material, and review the licence before sharing model weights or derivatives.

## 2. Run the experiment

From the RevSic repository root, while using the Python environment installed for the official DeFormer repository:

```bash
python experiments/deformer/run_deformer.py \
  --input /path/to/your-authorised-track.wav \
  --checkpoint /path/to/deformer_s.pt \
  --output /path/to/deformer-output \
  --device cpu
```

Use `--device cuda` when a supported CUDA GPU is available. CPU inference may be very slow and memory intensive. Start with a short, locally owned or otherwise authorised track.

The output directory contains one WAV per requested instrument family and `benchmark.json`. The report includes elapsed time, real-time factor, process peak RSS where available, output duration/peak checks, and a mixture reconstruction residual. The residual is a diagnostic, **not** a pass/fail quality score: source estimates are not guaranteed to sum perfectly to the mix.

Optional:

```bash
--stems drums,bass,vocals,piano,ac_guitar,e_guitar
--overlap 0.5
```

Valid slots: `drums`, `bass`, `vocals`, `piano`, `ac_guitar`, `e_guitar`, `wind`, `pitched_perc`, `keys`, `sitar`, `sfx`, `strings`.

## 3. What this does not prove

- A successful desktop run does not prove Android compatibility.
- It does not provide an ExecuTorch export. DeFormer uses STFT/iSTFT, band-split operations and attention blocks; operator and dynamic-shape compatibility must be verified rather than assumed.
- It does not download model weights automatically. The user must obtain them through the official model page and comply with its access terms.
- It does not modify or delete the source track.
- It does not integrate DeFormer into Stem Studio yet.

## 4. Probe fixed-shape PyTorch export

After the desktop inference baseline works, run the isolated export smoke test in the same official DeFormer environment:

```bash
python experiments/deformer/probe_torch_export.py \
  --checkpoint /path/to/deformer_s.pt \
  --input /path/to/your-authorised-track.wav \
  --output /path/to/deformer-export-probe
```

This uses the first four-second segment of an authorised 44.1 kHz mono/stereo file (mono is duplicated to stereo), exports the underlying fixed-shape model with `torch.export`, compares exported and eager outputs, and records graph operator targets. The input must already be at the model sample rate; resample it before running if needed. Omit `--input` only for a zero-input smoke test. The `.pt2` artifact and JSON report are local experiment outputs, not committed model assets.

## Next gate: mobile feasibility

A successful `torch.export` is not ExecuTorch/XNNPACK compatibility. The next step is to test lowering against a pinned ExecuTorch version, inspect unsupported operators (especially STFT/iSTFT and attention-related operations), compare numerical output on representative audio, and then benchmark memory, sustained latency and thermal behaviour on physical Android hardware. If key operators cannot be exported or the model exceeds realistic limits, keep this as an optional desktop experiment rather than shipping an unreliable Android mode.

## Attribution

DeFormer is by Or Tal and Yossi Adi / Meta Research. Cite the upstream repository and paper when using or discussing its model. This experiment intentionally imports the official package rather than copying its implementation.
