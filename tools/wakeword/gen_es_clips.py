#!/usr/bin/env python3
"""Generate Spanish-accented wake-word clips with the piper CLI.

Coverage is deterministic: every combination of phrase x voice x speed is used
round-robin, and multi-speaker voices rotate through their speakers. That keeps
the positive set balanced instead of letting one voice or one speaking rate
dominate (the v1 model only had 5 voices and a single speed, and it failed on
slow speech).

Voices are every *.onnx found in --voices-dir, minus --exclude. Output: 16 kHz
mono 16-bit wavs with uuid names in the target directory.
"""
import argparse, os, random, subprocess, sys, uuid
from concurrent.futures import ThreadPoolExecutor

PIPER = os.environ.get("PIPER_BIN", "./piper/piper")
SPEEDS = [0.6, 0.7, 0.8, 0.9, 1.0, 1.15, 1.3]


def voices_in(d):
    out = []
    for f in sorted(os.listdir(d)):
        if f.endswith(".onnx") and os.path.exists(os.path.join(d, f + ".json")):
            out.append(os.path.join(d, f))
    return out


def num_speakers(model):
    import json
    try:
        with open(model + ".json") as f:
            return int(json.load(f).get("num_speakers", 1) or 1)
    except Exception:
        return 1


def espeak_voices():
    out = []
    for v in ("es", "es-la", "es+m1", "es+m2", "es+m3", "es+m4", "es+m5", "es+m6", "es+m7",
              "es+f1", "es+f2", "es+f3", "es-la+m1", "es-la+f2"):
        out.append(v)
    return out


def gen_espeak(args):
    phrase, voice, speed, out_path, tmp_dir = args
    raw = os.path.join(tmp_dir, uuid.uuid4().hex + ".wav")
    try:
        subprocess.run(["espeak-ng", "-v", voice, "-s", str(speed), "-w", raw, phrase],
                       check=True, capture_output=True, timeout=60)
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", raw,
                        "-ar", "16000", "-ac", "1", "-sample_fmt", "s16", out_path],
                       check=True, capture_output=True, timeout=60)
        return True
    except Exception as e:
        print(f"FAIL espeak {phrase} {voice}: {e}", file=sys.stderr)
        return False
    finally:
        if os.path.exists(raw):
            os.remove(raw)


def gen_one(args):
    phrase, model, speaker, length, out_path, tmp_dir = args
    noise = round(random.uniform(0.5, 0.9), 3)
    noise_w = round(random.uniform(0.6, 1.0), 3)
    raw = os.path.join(tmp_dir, uuid.uuid4().hex + ".wav")
    try:
        with open(raw + ".txt", "w") as f:
            f.write(phrase)
        cmd = [PIPER, "--model", model, "--config", model + ".json",
               "--output_file", raw, "--noise-scale", str(noise),
               "--length-scale", str(length), "--noise-w", str(noise_w),
               "--sentence-silence", "0.05"]
        if speaker is not None:
            cmd += ["--speaker", str(speaker)]
        with open(raw + ".txt", "rb") as stdin:
            subprocess.run(cmd, stdin=stdin, check=True, capture_output=True, timeout=120)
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
    ap.add_argument("--voices-dir", default="voices")
    ap.add_argument("--exclude", default="", help="comma separated voice basenames to skip")
    ap.add_argument("--workers", type=int, default=4)
    ap.add_argument("--engine", default="piper", choices=["piper", "espeak"])
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    existing = len([f for f in os.listdir(a.out) if f.endswith(".wav")])
    if existing >= a.count:
        print(f"skip: {existing} clips already in {a.out}")
        return
    tmp_dir = os.path.join(a.out, "_tmp")
    os.makedirs(tmp_dir, exist_ok=True)
    phrases = [l.strip() for l in open(a.phrases, encoding="utf-8") if l.strip()]
    if a.engine == "espeak":
        voices = espeak_voices()
        speeds = [130, 160, 190]
        jobs = []
        for i in range(a.count):
            jobs.append((phrases[i % len(phrases)],
                         voices[(i // len(phrases)) % len(voices)],
                         speeds[(i // (len(phrases) * len(voices))) % len(speeds)],
                         os.path.join(a.out, uuid.uuid4().hex + ".wav"), tmp_dir))
        print(f"espeak: {len(voices)} voices, {len(speeds)} speeds", flush=True)
        with ThreadPoolExecutor(max_workers=a.workers) as ex:
            ok = sum(1 for r in ex.map(gen_espeak, jobs) if r)
        os.rmdir(tmp_dir)
        print(f"generated {ok}/{a.count} espeak clips into {a.out}")
        if ok < 0.9 * a.count:
            sys.exit(1)
        return
    excl = {e.strip() for e in a.exclude.split(",") if e.strip()}
    voices = [v for v in voices_in(a.voices_dir)
              if os.path.basename(v)[:-len(".onnx")] not in excl]
    if not voices:
        sys.exit("no piper voice models found")
    speakers = {v: num_speakers(v) for v in voices}
    jobs = []
    for i in range(a.count):
        phrase = phrases[i % len(phrases)]
        voice = voices[(i // len(phrases)) % len(voices)]
        length = SPEEDS[(i // (len(phrases) * len(voices))) % len(SPEEDS)]
        nspk = speakers[voice]
        speaker = (i // len(phrases)) % nspk if nspk > 1 else None
        jobs.append((phrase, voice, speaker, length,
                     os.path.join(a.out, uuid.uuid4().hex + ".wav"), tmp_dir))
    print(f"{len(voices)} voices, {len(phrases)} phrases, {len(SPEEDS)} speeds", flush=True)
    with ThreadPoolExecutor(max_workers=a.workers) as ex:
        ok = sum(1 for r in ex.map(gen_one, jobs) if r)
    os.rmdir(tmp_dir)
    print(f"generated {ok}/{a.count} clips into {a.out}")
    if ok < 0.9 * a.count:
        sys.exit(1)


if __name__ == "__main__":
    main()
