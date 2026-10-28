"""MED-12B evaluation harness: docTR candidate (word/line detection+recognition, no native
table structure - line-item reconstruction would need a clustering heuristic on top)."""
import glob
import json
import os
import resource
import time
import traceback

FIXTURES_DIR = "/fixtures"
REAL_DIR = "/real"
RESULTS_DIR = "/results"

os.makedirs(RESULTS_DIR, exist_ok=True)


def peak_rss_mb():
    return resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024.0


def run_set(model, DocumentFile, label, image_paths):
    out = []
    for path in image_paths:
        name = os.path.basename(path)
        entry = {"image": name}
        t0 = time.time()
        try:
            doc = DocumentFile.from_images(path)
            result = model(doc)
            entry["latency_seconds"] = round(time.time() - t0, 3)
            exported = result.export()
            # Flatten words with their geometry + confidence for manual line-reconstruction review.
            words = []
            for page in exported.get("pages", []):
                for block in page.get("blocks", []):
                    for line in block.get("lines", []):
                        for word in line.get("words", []):
                            words.append({
                                "value": word.get("value"),
                                "confidence": round(word.get("confidence", 0), 3),
                                "geometry": word.get("geometry"),
                            })
            entry["word_count"] = len(words)
            entry["words_preview"] = words[:60]
            with open(os.path.join(RESULTS_DIR, f"{label}_{name}.json"), "w") as f:
                json.dump(exported, f, indent=2)
        except Exception as e:
            entry["latency_seconds"] = round(time.time() - t0, 3)
            entry["error"] = f"{type(e).__name__}: {e}"
            entry["traceback"] = traceback.format_exc()[-4000:]
        out.append(entry)
        print(f"[{label}] {name}: {entry.get('latency_seconds')}s"
              + (f" ERROR: {entry.get('error')}" if "error" in entry else f" words={entry.get('word_count')}"))
    return out


def main():
    overall = {"candidate": "doctr"}
    t_load_start = time.time()
    try:
        from doctr.io import DocumentFile
        from doctr.models import ocr_predictor
        model = ocr_predictor(pretrained=True)
        overall["load_seconds"] = round(time.time() - t_load_start, 3)
        try:
            import doctr
            overall["doctr_version"] = getattr(doctr, "__version__", "unknown")
        except Exception:
            pass
    except Exception as e:
        overall["load_error"] = f"{type(e).__name__}: {e}"
        overall["load_traceback"] = traceback.format_exc()
        with open(os.path.join(RESULTS_DIR, "doctr_results.json"), "w") as f:
            json.dump(overall, f, indent=2)
        print("FAILED TO LOAD MODEL:", overall["load_error"])
        return

    synthetic = sorted(glob.glob(os.path.join(FIXTURES_DIR, "*.png")))
    overall["synthetic_results"] = run_set(model, DocumentFile, "synthetic", synthetic)

    if os.path.isdir(REAL_DIR):
        real_images = sorted(
            glob.glob(os.path.join(REAL_DIR, "*.png")) + glob.glob(os.path.join(REAL_DIR, "*.jpg"))
        )
        if real_images:
            overall["real_sample_results"] = run_set(model, DocumentFile, "real", real_images)

    overall["peak_rss_mb"] = round(peak_rss_mb(), 1)
    with open(os.path.join(RESULTS_DIR, "doctr_results.json"), "w") as f:
        json.dump(overall, f, indent=2)
    print("DONE. peak_rss_mb=", overall["peak_rss_mb"])


if __name__ == "__main__":
    main()
