#!/usr/bin/env python3
"""Generate Spanish-accented wake-word clips with the piper CLI.

One piper invocation per clip, parallelized, with randomized prosody
(noise-scale / length-scale / noise-w) per clip. Output: 16 kHz mono
16-bit wavs with uuid names in the target directory.
"""
import argparse, os, random, subprocess, sys, uuid
from concurrent.futures import ThreadPoolExecutor

PIPER = os.environ.get("PIPER_BIN", "./piper/piper")
VOICES = {
    "es_MX-claude-high":    "voices/es_MX-claude-high.onnx",
    "es_MX-ald-medium":     "voices/es_MX-ald-medium.onnx",
    "es_ES-davefx-medium":  "voices/es_ES-davefx-medium.onnx",
    "es_ES-mls_9972-low":   "voices/es_ES-mls_9972-low.onnx",
    "es_ES-mls_10246-low":  "voices/es_ES-mls_10246-low.onnx",
}

def gen_one(args):
    phrase, model, out_path, tmp_dir = args
    noise = round(random.uniform(0.5, 0.9), 3)
    length = round(random.choice([0.75, 0.9, 1.0, 1.1, 1.25]), 3)
    noise_w = round(random.uniform(0.6, 1.0), 3)
    raw = os.path.join(tmp_dir, uuid.uuid4().hex + ".wav")
    try:
        with open(raw + ".txt", "w") as f:
            f.write(phrase)
        with open(raw + ".txt", "rb") as stdin:
            subprocess.run(
                [PIPER, "--model", model, "--config", model + ".json",
                 "--output_file", raw, "--noise-scale", str(noise),
                 "--length-scale", str(length), "--noise-w", str(noise_w),
                 "--sentence-silence", "0.05"],
                stdin=stdin, check=True, capture_output=True, timeout=120)
        subprocess.run(
            ["ffmpeg", "-y", "-loglevel", "error", "-i", raw,
             "-ar", "16000", "-ac", "1", "-sample_fmt", "s16", out_path],
            check=True, capture_output=True, timeout=60)
        return True
    except Exception as e:
        print(f"FAIL {phrase} {model}: {e}", file=sys.stderr)
        return False
    finally:
        for p in (raw, raw + ".txt"):
            if os.path.exists(p):
                os.remove(p)

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--phrases", required=True, help="file with phrases, one per line")
    ap.add_argument("--out", required=True)
    ap.add_argument("--count", type=int, required=True)
    ap.add_argument("--workers", type=int, default=4)
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    existing = len([f for f in os.listdir(a.out) if f.endswith(".wav")])
    if existing >= a.count:
        print(f"skip: {existing} clips already in {a.out}")
        return
    tmp_dir = os.path.join(a.out, "_tmp")
    os.makedirs(tmp_dir, exist_ok=True)
    phrases = [l.strip() for l in open(a.phrases, encoding="utf-8") if l.strip()]
    voices = [(k, v) for k, v in VOICES.items() if os.path.exists(v)]
    if not voices:
        sys.exit("no piper voice models found")
    jobs = []
    for i in range(a.count):
        phrase = phrases[i % len(phrases)]
        _, model = voices[i % len(voices)]
        jobs.append((phrase, model, os.path.join(a.out, uuid.uuid4().hex + ".wav"), tmp_dir))
    with ThreadPoolExecutor(max_workers=a.workers) as ex:
        ok = sum(1 for r in ex.map(gen_one, jobs) if r)
    os.rmdir(tmp_dir)
    print(f"generated {ok}/{a.count} clips into {a.out}")
    if ok < 0.9 * a.count:
        sys.exit(1)

if __name__ == "__main__":
    main()
