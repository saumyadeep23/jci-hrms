"""MED-12B evaluation harness: Tesseract candidate, with a simple line/column clustering
heuristic on top of image_to_data (Tesseract has no native table-structure output)."""
import glob
import json
import os
import resource
import time
import traceback

import pytesseract
from PIL import Image

FIXTURES_DIR = "/fixtures"
REAL_DIR = "/real"
RESULTS_DIR = "/results"

os.makedirs(RESULTS_DIR, exist_ok=True)


def peak_rss_mb():
    return resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024.0


def cluster_lines_and_columns(data, line_tol=8, column_gap=40):
    """Group Tesseract word boxes into lines (by top-coordinate proximity) then columns
    (by horizontal gaps) - a minimal heuristic reconstruction of tabular structure."""
    words = []
    n = len(data["text"])
    for i in range(n):
        text = data["text"][i].strip()
        if not text:
            continue
        words.append({
            "text": text,
            "left": data["left"][i],
            "top": data["top"][i],
            "width": data["width"][i],
            "height": data["height"][i],
            "conf": float(data["conf"][i]) if data["conf"][i] not in ("-1", -1) else None,
        })
    words.sort(key=lambda w: (w["top"], w["left"]))

    lines = []
    for w in words:
        placed = False
        for line in lines:
            if abs(line["top"] - w["top"]) <= line_tol:
                line["words"].append(w)
                line["top"] = min(line["top"], w["top"])
                placed = True
                break
        if not placed:
            lines.append({"top": w["top"], "words": [w]})

    reconstructed = []
    for line in lines:
        ws = sorted(line["words"], key=lambda w: w["left"])
        columns = []
        cur = [ws[0]]
        for prev, cur_w in zip(ws, ws[1:]):
            gap = cur_w["left"] - (prev["left"] + prev["width"])
            if gap > column_gap:
                columns.append(" ".join(x["text"] for x in cur))
                cur = [cur_w]
            else:
                cur.append(cur_w)
        columns.append(" ".join(x["text"] for x in cur))
        reconstructed.append({"top": line["top"], "columns": columns})
    reconstructed.sort(key=lambda l: l["top"])
    return reconstructed


def run_set(label, image_paths):
    out = []
    for path in image_paths:
        name = os.path.basename(path)
        entry = {"image": name}
        t0 = time.time()
        try:
            img = Image.open(path)
            data = pytesseract.image_to_data(img, output_type=pytesseract.Output.DICT)
            entry["latency_seconds"] = round(time.time() - t0, 3)
            reconstructed = cluster_lines_and_columns(data)
            entry["reconstructed_lines"] = reconstructed
            confs = [float(c) for c in data["conf"] if c not in ("-1", -1) and float(c) >= 0]
            entry["mean_word_confidence"] = round(sum(confs) / len(confs), 1) if confs else None
            with open(os.path.join(RESULTS_DIR, f"{label}_{name}.json"), "w") as f:
                json.dump(reconstructed, f, indent=2)
        except Exception as e:
            entry["latency_seconds"] = round(time.time() - t0, 3)
            entry["error"] = f"{type(e).__name__}: {e}"
            entry["traceback"] = traceback.format_exc()[-4000:]
        out.append(entry)
        print(f"[{label}] {name}: {entry.get('latency_seconds')}s"
              + (f" ERROR: {entry.get('error')}" if "error" in entry else f" conf={entry.get('mean_word_confidence')}"))
    return out


def main():
    overall = {"candidate": "tesseract"}
    try:
        with open("/tesseract-version.txt") as f:
            overall["tesseract_version"] = f.read().splitlines()[0]
    except Exception:
        pass

    synthetic = sorted(glob.glob(os.path.join(FIXTURES_DIR, "*.png")))
    overall["synthetic_results"] = run_set("synthetic", synthetic)

    if os.path.isdir(REAL_DIR):
        real_images = sorted(
            glob.glob(os.path.join(REAL_DIR, "*.png")) + glob.glob(os.path.join(REAL_DIR, "*.jpg"))
        )
        if real_images:
            overall["real_sample_results"] = run_set("real", real_images)

    overall["peak_rss_mb"] = round(peak_rss_mb(), 1)
    with open(os.path.join(RESULTS_DIR, "tesseract_results.json"), "w") as f:
        json.dump(overall, f, indent=2)
    print("DONE. peak_rss_mb=", overall["peak_rss_mb"])


if __name__ == "__main__":
    main()
