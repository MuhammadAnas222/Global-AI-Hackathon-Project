"""Fit temperature scaling + pick an abstain threshold on the validation split.

Recreates the exact val split from the training notebook
(train_test_split(test_size=0.2, stratify=label, random_state=42)), runs the model,
fits a single temperature T by minimising NLL, then chooses the lowest confidence
threshold whose accepted predictions reach --target-acc. Writes T and threshold
into ml/model_meta.json.

Caveat: this val split was also used to pick the best epoch, so the numbers are
slightly optimistic. Fine for a hackathon; mention it in limitations.

Usage (Colab, GPU):
    python ml/calibrate.py --data /content/drive/MyDrive/cassava-leaf-disease-classification
"""
import argparse
import json
import os

import numpy as np
import pandas as pd
import torch
import torch.nn.functional as F
from PIL import Image
from sklearn.model_selection import train_test_split
from torch.utils.data import DataLoader, Dataset

from common import ROOT, build_transform, load_meta, load_model, save_meta


class CassavaVal(Dataset):
    def __init__(self, df, img_dir, tf):
        self.df, self.img_dir, self.tf = df.reset_index(drop=True), img_dir, tf

    def __len__(self):
        return len(self.df)

    def __getitem__(self, i):
        row = self.df.iloc[i]
        img = Image.open(os.path.join(self.img_dir, row["image_id"])).convert("RGB")
        return self.tf(img), int(row["label"])


@torch.no_grad()
def collect_logits(model, loader, device):
    all_logits, all_labels = [], []
    for x, y in loader:
        all_logits.append(model(x.to(device)).float().cpu())
        all_labels.append(y)
    return torch.cat(all_logits), torch.cat(all_labels)


def fit_temperature(logits, labels):
    log_t = torch.zeros(1, requires_grad=True)  # optimise log T so T stays positive
    opt = torch.optim.LBFGS([log_t], lr=0.1, max_iter=200)

    def closure():
        opt.zero_grad()
        loss = F.cross_entropy(logits / log_t.exp(), labels)
        loss.backward()
        return loss

    opt.step(closure)
    return log_t.exp().item()


def ece(probs, labels, n_bins=15):
    conf, pred = probs.max(1)
    correct = pred.eq(labels).float()
    edges = torch.linspace(0, 1, n_bins + 1)
    total = torch.zeros(1)
    for lo, hi in zip(edges[:-1], edges[1:]):
        m = (conf > lo) & (conf <= hi)
        if m.any():
            total += m.float().mean() * (conf[m].mean() - correct[m].mean()).abs()
    return total.item()


def coverage_table(probs, labels, thresholds):
    conf, pred = probs.max(1)
    correct = pred.eq(labels)
    rows = []
    for t in thresholds:
        keep = conf >= t
        cov = keep.float().mean().item()
        acc = correct[keep].float().mean().item() if keep.any() else float("nan")
        rows.append((float(t), cov, acc))
    return rows


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--data", required=True, help="folder containing train.csv and train_images/")
    ap.add_argument("--weights", default=None)
    ap.add_argument("--target-acc", type=float, default=0.95,
                    help="min accuracy on accepted (non-abstained) predictions")
    ap.add_argument("--min-coverage", type=float, default=0.5,
                    help="never pick a threshold that abstains on more than 1 - this fraction")
    ap.add_argument("--batch-size", type=int, default=64)
    ap.add_argument("--workers", type=int, default=2)
    ap.add_argument("--save-logits", default=None, help="optional .pt path to cache logits")
    args = ap.parse_args()

    device = "cuda" if torch.cuda.is_available() else "cpu"
    meta = load_meta()
    model = load_model(meta, args.weights, device)

    df = pd.read_csv(os.path.join(args.data, "train.csv"))
    _, val_df = train_test_split(df, test_size=0.2, stratify=df["label"], random_state=42)
    loader = DataLoader(CassavaVal(val_df, os.path.join(args.data, "train_images"), build_transform(meta)),
                        batch_size=args.batch_size, shuffle=False, num_workers=args.workers)

    print(f"Running model on {len(val_df)} val images ({device})...")
    logits, labels = collect_logits(model, loader, device)
    if args.save_logits:
        torch.save({"logits": logits, "labels": labels}, args.save_logits)

    acc = logits.argmax(1).eq(labels).float().mean().item()
    nll_before = F.cross_entropy(logits, labels).item()
    ece_before = ece(F.softmax(logits, 1), labels)

    T = fit_temperature(logits, labels)
    probs = F.softmax(logits / T, 1)
    nll_after = F.cross_entropy(logits / T, labels).item()
    ece_after = ece(probs, labels)

    print(f"\nVal accuracy: {acc:.4f}")
    print(f"Temperature: {T:.4f}")
    print(f"NLL  {nll_before:.4f} -> {nll_after:.4f}")
    print(f"ECE  {ece_before:.4f} -> {ece_after:.4f}")

    # Confusion matrix
    names = [c["code"] for c in meta["classes"]]
    k = len(names)
    cm = torch.zeros(k, k, dtype=torch.long)
    for t, p in zip(labels, probs.argmax(1)):
        cm[t, p] += 1
    print("\nConfusion matrix (rows=true, cols=pred):")
    print("        " + " ".join(f"{n:>7}" for n in names))
    for i, n in enumerate(names):
        print(f"{n:>7} " + " ".join(f"{v:>7}" for v in cm[i].tolist()))

    # Coverage vs accuracy
    thresholds = np.round(np.arange(0.20, 0.99, 0.05), 2)
    table = coverage_table(probs, labels, thresholds)
    print("\nthreshold  coverage  acc_on_accepted")
    for t, cov, a in table:
        print(f"   {t:.2f}     {cov:.3f}     {a:.4f}")

    fine = coverage_table(probs, labels, np.arange(0.0, 0.995, 0.005))
    usable = [r for r in fine if r[1] >= args.min_coverage]  # never abstain on too many photos
    ok = [r for r in usable if r[2] >= args.target_acc]
    if ok:
        thr, cov, a = ok[0]
        print(f"\nChosen threshold {thr:.3f}: accepts {cov:.1%} of photos at {a:.2%} accuracy "
              f"(target {args.target_acc:.0%}).")
    else:
        thr, cov, a = max(usable, key=lambda r: r[2])
        print(f"\nTarget {args.target_acc:.0%} not reachable with coverage >= {args.min_coverage:.0%}; "
              f"using best threshold {thr:.3f} (coverage {cov:.1%}, acc {a:.2%}).")

    meta["calibration"] = {
        "temperature": round(T, 4),
        "abstain_threshold": round(thr, 3),
        "target_acc": args.target_acc,
        "val_coverage": round(cov, 4),
        "val_acc_on_accepted": round(a, 4),
        "val_acc_overall": round(acc, 4),
        "ece_before": round(ece_before, 4),
        "ece_after": round(ece_after, 4),
        "note": "Abstain if max(softmax(logits / temperature)) < abstain_threshold. "
                "Fitted on the val split also used for checkpoint selection.",
    }
    save_meta(meta)
    print(f"\nWrote calibration to ml/model_meta.json")


if __name__ == "__main__":
    main()
