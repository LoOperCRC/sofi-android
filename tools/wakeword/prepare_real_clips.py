#!/usr/bin/env python3
"""Turn real human recordings of the wake word into training clips.

The TTS sets (piper + espeak-ng) teach the phonemes, but a real speaker's voice
is the hardest case and the one that matters: v2 scored 0.61 on held-out voices
while sounding perfect on the voices it was trained on. This script takes
whatever audio a person sends (WhatsApp voice notes are .ogg/opus, phone
recordings are .m4a, screen captures are .mp4) and produces 16 kHz mono 16-bit
wavs with the leading and trailing silence trimmed, which is the format
openWakeWord's augmentation expects.

It does NOT split a long recording into separate utterances: one file in, one
clip out. Send one file per repetition, or one file with the repeats spaced out
and run with --split to cut on silence.

Usage:
  prepare_real_clips.py --in leo/*.ogg --out my_custom_model/hey_sofi/positive_train
  prepare_real_clips.py --in leo/long.m4a --out ... --split
"""
import argparse
import glob
import os
import shutil
import subprocess
import sys
import tempfile
import uuid

TARGET_RATE = 16000
# Keep a little air on both sides; the augmentation stage adds noise and reverb,
# but a clip that starts exactly on the first phoneme trains badly.
PAD_SECONDS = 0.08
MIN_SECONDS = 0.25
MAX_SECONDS = 2.5


def have(prog):
    return shutil.which(prog) is not None


def to_wav(src, dst):
    """Decode anything ffmpeg understands into 16 kHz mono s16 wav."""
    subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "error", "-i", src,
         "-ar", str(TARGET_RATE), "-ac", "1", "-sample_fmt", "s16", dst],
        check=True, capture_output=True, timeout=120,
    )


def trim(src, dst):
    """Cut leading/trailing silence and pad a little. Returns False if too short."""
    # silenceremove on both ends: -50 dB is roughly "room quiet", and a 0.15 s
    # minimum silence keeps it from eating the breath inside the phrase.
    filt = (
        "silenceremove=start_periods=1:start_silence=0.05:start_threshold=-50dB,"
        "areverse,"
        "silenceremove=start_periods=1:start_silence=0.05:start_threshold=-50dB,"
        "areverse,"
        f"apad=pad_dur={PAD_SECONDS},"
        f"atrim=0:{MAX_SECONDS}"
    )
    subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "error", "-i", src, "-af", filt,
         "-ar", str(TARGET_RATE), "-ac", "1", "-sample_fmt", "s16", dst],
        check=True, capture_output=True, timeout=120,
    )
    return duration(dst) >= MIN_SECONDS


def duration(path):
    out = subprocess.run(
        ["ffprobe", "-v", "error", "-show_entries", "format=duration",
         "-of", "default=nw=1:nk=1", path],
        check=True, capture_output=True, text=True, timeout=60,
    )
    return float(out.stdout.strip() or 0)


def split_on_silence(src, out_dir):
    """Cut a long recording into utterances on gaps of 0.4 s or more."""
    pattern = os.path.join(out_dir, "seg_%03d.wav")
    subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "error", "-i", src,
         "-af", ("silenceremove=start_periods=1:start_silence=0.05:start_threshold=-50dB,"
                 "areverse,silenceremove=start_periods=1:start_silence=0.05:"
                 "start_threshold=-50dB,areverse,"
                 "silencedetect=noise=-40dB:d=0.4"),
         "-ar", str(TARGET_RATE), "-ac", "1", "-sample_fmt", "s16",
         os.path.join(out_dir, "trimmed.wav")],
        check=True, capture_output=True, timeout=600,
    )
    # silencedetect prints to stderr; parse the segment boundaries it found.
    res = subprocess.run(
        ["ffmpeg", "-y", "-loglevel", "info", "-i", os.path.join(out_dir, "trimmed.wav"),
         "-af", "silencedetect=noise=-40dB:d=0.4", "-f", "null", "-"],
        check=True, capture_output=True, text=True, timeout=600,
    )
    starts, ends = [0.0], []
    for line in res.stderr.splitlines():
        if "silence_start:" in line:
            ends.append(float(line.split("silence_start:")[1].split()[0]))
        elif "silence_end:" in line:
            starts.append(float(line.split("silence_end:")[1].split()[0]))
    total = duration(os.path.join(out_dir, "trimmed.wav"))
    ends.append(total)
    made = []
    for i, (s, e) in enumerate(zip(starts, ends)):
        if e - s < MIN_SECONDS:
            continue
        dst = pattern % i
        subprocess.run(
            ["ffmpeg", "-y", "-loglevel", "error", "-i", os.path.join(out_dir, "trimmed.wav"),
             "-ss", f"{s:.3f}", "-to", f"{e:.3f}",
             "-ar", str(TARGET_RATE), "-ac", "1", "-sample_fmt", "s16", dst],
            check=True, capture_output=True, timeout=120,
        )
        made.append(dst)
    return made


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--in", dest="inputs", nargs="+", required=True,
                    help="files or globs to read")
    ap.add_argument("--out", required=True, help="destination directory")
    ap.add_argument("--split", action="store_true",
                    help="cut long recordings on silence into several clips")
    ap.add_argument("--prefix", default="real", help="name prefix for the clips")
    args = ap.parse_args()

    for prog in ("ffmpeg", "ffprobe"):
        if not have(prog):
            sys.exit(f"missing {prog}")

    files = []
    for pattern in args.inputs:
        hits = sorted(glob.glob(pattern))
        if not hits:
            print(f"warning: nothing matched {pattern}", file=sys.stderr)
        files.extend(hits)
    if not files:
        sys.exit("no input files")

    os.makedirs(args.out, exist_ok=True)
    kept = 0
    with tempfile.TemporaryDirectory() as tmp:
        for src in files:
            base = os.path.splitext(os.path.basename(src))[0]
            raw = os.path.join(tmp, base + ".wav")
            try:
                to_wav(src, raw)
            except subprocess.CalledProcessError as e:
                print(f"skip {src}: no se pudo decodificar ({e})", file=sys.stderr)
                continue
            if args.split and duration(raw) > MAX_SECONDS:
                seg_dir = os.path.join(tmp, base + "_seg")
                os.makedirs(seg_dir, exist_ok=True)
                for seg in split_on_silence(raw, seg_dir):
                    dst = os.path.join(args.out, f"{args.prefix}_{uuid.uuid4().hex}.wav")
                    if trim(seg, dst):
                        kept += 1
                    elif os.path.exists(dst):
                        os.remove(dst)
                continue
            dst = os.path.join(args.out, f"{args.prefix}_{uuid.uuid4().hex}.wav")
            try:
                ok = trim(raw, dst)
            except subprocess.CalledProcessError as e:
                print(f"skip {src}: fallo al recortar ({e})", file=sys.stderr)
                continue
            if ok:
                kept += 1
            else:
                os.remove(dst)
                print(f"skip {src}: queda por debajo de {MIN_SECONDS}s", file=sys.stderr)
    print(f"{kept} clips en {args.out}")
    if kept == 0:
        sys.exit(1)


if __name__ == "__main__":
    main()
