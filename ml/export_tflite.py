"""Export the cassava classifier to TFLite (LiteRT) via litert-torch for Android, and verify it against PyTorch.

The exported model has preprocessing baked in, so the Android side only has to:
  1. resize the photo to 256x256 (bilinear, squash, no crop)
  2. feed RGB pixels as float32 in [0, 255], shape [1, 256, 256, 3] (NHWC)
Output: raw logits [1, 5]. The app applies softmax(logits / temperature) and the
abstain threshold from ml/model_meta.json, so re-calibrating never needs a re-export.

Usage:
    python ml/export_tflite.py                       # fp32 + int8 (dynamic range)
    python ml/export_tflite.py --images some/folder  # verify on real photos too
"""
import argparse
import time
from pathlib import Path

import numpy as np
import torch
import torch.nn as nn
from PIL import Image

from common import ROOT, build_transform, load_meta, load_model

IMG_EXT = {".jpg", ".jpeg", ".png", ".webp", ".bmp"}


class AndroidWrapper(nn.Module):
    """NHWC float [0,255] -> normalise -> NCHW -> model -> logits."""

    def __init__(self, model, mean, std):
        super().__init__()
        self.model = model
        self.register_buffer("mean", torch.tensor(mean).view(1, 3, 1, 1) * 255.0)
        self.register_buffer("std", torch.tensor(std).view(1, 3, 1, 1) * 255.0)

    def forward(self, x):
        x = x.permute(0, 3, 1, 2)
        return self.model((x - self.mean) / self.std)


def convert_fp32(wrapper, sample, out_path):
    import litert_torch  # formerly ai-edge-torch

    litert_torch.convert(wrapper, (sample,)).export(str(out_path))
    print(f"wrote {out_path}  ({out_path.stat().st_size / 1e6:.1f} MB)")


def quantize_int8(fp32_path, out_path):
    """Dynamic-range int8: int8 weights, float activations. No calibration data needed."""
    from ai_edge_quantizer import quantizer, recipe

    qt = quantizer.Quantizer(str(fp32_path), recipe.dynamic_wi8_afp32())
    qt.quantize(serialize_to_path=str(out_path), enable_progress_report=False)
    print(f"wrote {out_path}  ({out_path.stat().st_size / 1e6:.1f} MB)")


def make_interpreter(path):
    try:
        from ai_edge_litert.interpreter import Interpreter
    except ImportError:  # older installs
        from tensorflow.lite.python.interpreter import Interpreter
    interp = Interpreter(model_path=str(path), num_threads=4)
    interp.allocate_tensors()
    return interp


def run_tflite(interp, x_nhwc):
    inp, out = interp.get_input_details()[0], interp.get_output_details()[0]
    interp.set_tensor(inp["index"], x_nhwc.astype(np.float32))
    interp.invoke()
    return interp.get_tensor(out["index"])


def load_inputs(meta, images_dir, n_random):
    """Return list of NHWC [0,255] float arrays, resized exactly like training."""
    size = tuple(meta["preprocess"]["input_size"])
    arrays = []
    if images_dir:
        files = sorted(f for f in Path(images_dir).rglob("*") if f.suffix.lower() in IMG_EXT)[:200]
        for f in files:
            img = Image.open(f).convert("RGB").resize((size[1], size[0]), Image.BILINEAR)
            arrays.append(np.asarray(img, dtype=np.float32)[None])
    rng = np.random.default_rng(0)
    for _ in range(n_random):
        arrays.append(rng.uniform(0, 255, (1, size[0], size[1], 3)).astype(np.float32))
    return arrays


def verify(name, path, wrapper, model, meta, inputs):
    interp = make_interpreter(path)
    tf_norm = build_transform(meta).transforms[-1]  # Normalize, to check the baked-in preprocessing
    max_diff, agree, times = 0.0, 0, []
    for x in inputs:
        with torch.no_grad():
            ref = wrapper(torch.from_numpy(x)).numpy()
            # independent reference through the original (non-wrapped) path
            chw = torch.from_numpy(x[0]).permute(2, 0, 1) / 255.0
            ref2 = model(tf_norm(chw)[None]).numpy()
        assert np.allclose(ref, ref2, atol=1e-3), "wrapper preprocessing does not match training transform"
        t0 = time.perf_counter()
        got = run_tflite(interp, x)
        times.append(time.perf_counter() - t0)
        max_diff = max(max_diff, float(np.abs(got - ref).max()))
        agree += int(got.argmax() == ref.argmax())
    n = len(inputs)
    print(f"[{name}] {n} inputs | top-1 agreement with PyTorch: {agree}/{n} ({agree / n:.1%}) | "
          f"max |logit diff|: {max_diff:.4f} | desktop CPU latency: {np.median(times) * 1000:.1f} ms")
    return agree / n, max_diff


def eval_on_val(paths, data_dir, meta, n_eval):
    """Accuracy of each .tflite on the same val split as training/calibration."""
    import pandas as pd
    from sklearn.model_selection import train_test_split

    df = pd.read_csv(Path(data_dir) / "train.csv")
    _, val_df = train_test_split(df, test_size=0.2, stratify=df["label"], random_state=42)
    if n_eval and n_eval < len(val_df):
        val_df = val_df.sample(n_eval, random_state=0)
    h, w = meta["preprocess"]["input_size"]
    interps = {name: make_interpreter(p) for name, p in paths.items()}
    correct = {name: 0 for name in paths}
    for img_id, label in zip(val_df["image_id"], val_df["label"]):
        img = Image.open(Path(data_dir) / "train_images" / img_id).convert("RGB")
        x = np.asarray(img.resize((w, h), Image.BILINEAR), dtype=np.float32)[None]
        for name, interp in interps.items():
            correct[name] += int(run_tflite(interp, x).argmax() == label)
    print(f"\nAccuracy on {len(val_df)} val images:")
    for name in paths:
        print(f"  {name}: {correct[name] / len(val_df):.4f}")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--weights", default=None)
    ap.add_argument("--out-dir", default=str(ROOT / "model"))
    ap.add_argument("--images", default=None, help="folder of real leaf photos for verification")
    ap.add_argument("--n-random", type=int, default=20)
    ap.add_argument("--no-int8", action="store_true")
    ap.add_argument("--data", default=None,
                    help="cassava dataset folder (train.csv + train_images/) to measure real val accuracy")
    ap.add_argument("--n-eval", type=int, default=1000, help="val images to evaluate (0 = all 4280)")
    args = ap.parse_args()

    meta = load_meta()
    model = load_model(meta, args.weights, "cpu")
    p = meta["preprocess"]
    wrapper = AndroidWrapper(model, p["mean"], p["std"]).eval()
    h, w = p["input_size"]
    sample = torch.rand(1, h, w, 3) * 255.0

    out_dir = Path(args.out_dir)
    out_dir.mkdir(parents=True, exist_ok=True)
    fp32 = out_dir / "cassava_mobilevit_s_fp32.tflite"
    int8 = out_dir / "cassava_mobilevit_s_int8.tflite"
    inputs = load_inputs(meta, args.images, args.n_random)

    convert_fp32(wrapper, sample, fp32)
    verify("fp32", fp32, wrapper, model, meta, inputs)
    if not args.no_int8:
        quantize_int8(fp32, int8)
        verify("int8", int8, wrapper, model, meta, inputs)
    if args.data:
        paths = {"fp32": fp32} if args.no_int8 else {"fp32": fp32, "int8": int8}
        eval_on_val(paths, args.data, meta, args.n_eval)

    print("\nCopy the .tflite you pick plus ml/model_meta.json into the Android app's assets/.")


if __name__ == "__main__":
    main()
