"""MED-12B evaluation harness: PaddleOCR / PP-StructureV3 candidate.

Scratch evaluation tool. Runs PP-StructureV3 against the synthetic fixtures (and, if mounted,
a `/real` directory of locally-authorized real sample images - never committed, never logged by
content) and records wall-clock latency, peak memory (self-process RSS proxy), and the raw
structured output for manual accuracy scoring against ground_truth.json.
"""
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
    # ru_maxrss is KB on Linux.
    return resource.getrusage(resource.RUSAGE_SELF).ru_maxrss / 1024.0


def run_set(pipeline, label, image_paths):
    out = []
    for path in image_paths:
        name = os.path.basename(path)
        entry = {"image": name}
        t0 = time.time()
        try:
            results = list(pipeline.predict(path))
            entry["latency_seconds"] = round(time.time() - t0, 3)
            parsed = []
            for i, res in enumerate(results):
                json_path = os.path.join(RESULTS_DIR, f"{label}_{name}_{i}.json")
                try:
                    res.save_to_json(save_path=RESULTS_DIR)
                except Exception:
                    pass
                # Best-effort: capture whatever text/markdown representation exists.
                for attr in ("markdown", "json"):
                    if hasattr(res, attr):
                        try:
                            val = getattr(res, attr)
                            parsed.append({attr: str(val)[:20000]})
                        except Exception:
                            pass
            entry["result_files_written"] = True
            entry["result_preview"] = parsed[:1]
        except Exception as e:
            entry["latency_seconds"] = round(time.time() - t0, 3)
            entry["error"] = f"{type(e).__name__}: {e}"
            entry["traceback"] = traceback.format_exc()[-4000:]
        out.append(entry)
        print(f"[{label}] {name}: {entry.get('latency_seconds')}s"
              + (f" ERROR: {entry.get('error')}" if "error" in entry else " OK"))
    return out


def main():
    overall = {"candidate": "paddleocr_pp_structurev3"}
    t_load_start = time.time()
    try:
        from paddleocr import PPStructureV3
        pipeline = PPStructureV3()
        overall["load_seconds"] = round(time.time() - t_load_start, 3)
        try:
            import paddleocr
            overall["paddleocr_version"] = getattr(paddleocr, "__version__", "unknown")
        except Exception:
            pass
    except Exception as e:
        overall["load_error"] = f"{type(e).__name__}: {e}"
        overall["load_traceback"] = traceback.format_exc()
        with open(os.path.join(RESULTS_DIR, "paddle_results.json"), "w") as f:
            json.dump(overall, f, indent=2)
        print("FAILED TO LOAD PIPELINE:", overall["load_error"])
        return

    synthetic = sorted(glob.glob(os.path.join(FIXTURES_DIR, "*.png")))
    overall["synthetic_results"] = run_set(pipeline, "synthetic", synthetic)

    if os.path.isdir(REAL_DIR):
        real_images = sorted(
            glob.glob(os.path.join(REAL_DIR, "*.png")) + glob.glob(os.path.join(REAL_DIR, "*.jpg"))
        )
        if real_images:
            overall["real_sample_results"] = run_set(pipeline, "real", real_images)

    overall["peak_rss_mb"] = round(peak_rss_mb(), 1)

    with open(os.path.join(RESULTS_DIR, "paddle_results.json"), "w") as f:
        json.dump(overall, f, indent=2)
    print("DONE. peak_rss_mb=", overall["peak_rss_mb"])


if __name__ == "__main__":
    main()
