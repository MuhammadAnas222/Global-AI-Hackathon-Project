"""Shared model loading and preprocessing. Must match the training notebook's val_transforms exactly."""
import json
from pathlib import Path

import timm
import torch
from torchvision import transforms

ROOT = Path(__file__).resolve().parent.parent
META_PATH = Path(__file__).resolve().parent / "model_meta.json"


def load_meta(path=META_PATH):
    with open(path) as f:
        return json.load(f)


def save_meta(meta, path=META_PATH):
    with open(path, "w") as f:
        json.dump(meta, f, indent=2)
        f.write("\n")


def build_transform(meta):
    p = meta["preprocess"]
    return transforms.Compose([
        transforms.Resize(tuple(p["input_size"])),
        transforms.ToTensor(),
        transforms.Normalize(p["mean"], p["std"]),
    ])


def load_model(meta, weights=None, device="cpu"):
    model = timm.create_model(meta["arch"], pretrained=False, num_classes=meta["num_classes"])
    weights = Path(weights) if weights else ROOT / meta["weights"]
    state = torch.load(weights, map_location=device, weights_only=True)
    model.load_state_dict(state)
    return model.to(device).eval()
