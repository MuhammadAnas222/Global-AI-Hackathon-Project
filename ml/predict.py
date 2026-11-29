"""Run the cassava classifier on one or more images, with calibrated confidence and abstain.

Usage:
    python ml/predict.py leaf1.jpg leaf2.jpg
    python ml/predict.py photos/ --json
"""
import argparse
import json
from pathlib import Path

import torch
import torch.nn.functional as F
from PIL import Image

from common import build_transform, load_meta, load_model

IMG_EXT = {".jpg", ".jpeg", ".png", ".webp", ".bmp"}


class Predictor:
    def __init__(self, weights=None, device=None):
        self.meta = load_meta()
        self.device = device or ("cuda" if torch.cuda.is_available() else "cpu")
        self.model = load_model(self.meta, weights, self.device)
        self.tf = build_transform(self.meta)
        cal = self.meta["calibration"]
        self.T = cal.get("temperature") or 1.0
        self.threshold = cal.get("abstain_threshold")

    @torch.no_grad()
    def __call__(self, image):
        if not isinstance(image, Image.Image):
            image = Image.open(image)
        x = self.tf(image.convert("RGB")).unsqueeze(0).to(self.device)
        probs = F.softmax(self.model(x).float() / self.T, dim=1)[0].cpu()
        order = probs.argsort(descending=True).tolist()
        classes = self.meta["classes"]
        top = classes[order[0]]
        conf = probs[order[0]].item()
        abstain = self.threshold is not None and conf < self.threshold
        return {
            "label": None if abstain else top["code"],
            "name": None if abstain else top["name"],
            "confidence": round(conf, 4),
            "abstain": abstain,
            "message": "Not sure. Try another photo: one leaf, in focus, good light." if abstain else None,
            "probs": {classes[i]["code"]: round(probs[i].item(), 4) for i in order},
        }


def iter_images(paths):
    for p in map(Path, paths):
        if p.is_dir():
            yield from sorted(f for f in p.rglob("*") if f.suffix.lower() in IMG_EXT)
        else:
            yield p


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("inputs", nargs="+", help="image files or folders")
    ap.add_argument("--weights", default=None)
    ap.add_argument("--json", action="store_true")
    args = ap.parse_args()

    pred = Predictor(args.weights)
    if pred.threshold is None:
        print("note: no abstain threshold yet (run ml/calibrate.py); always predicting.\n")

    results = []
    for path in iter_images(args.inputs):
        r = {"image": str(path), **pred(path)}
        results.append(r)
        if not args.json:
            head = f"ABSTAIN ({r['confidence']:.0%})" if r["abstain"] else f"{r['name']} ({r['confidence']:.0%})"
            rest = "  ".join(f"{k}:{v:.2f}" for k, v in r["probs"].items())
            print(f"{path}: {head}\n    {rest}")
    if args.json:
        print(json.dumps(results, indent=2))


if __name__ == "__main__":
    main()
