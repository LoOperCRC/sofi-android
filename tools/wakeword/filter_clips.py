#!/usr/bin/env python3
"""Drop generated positive clips that are junk (too long = TTS babble, or too short)."""
import glob, os, wave
for d, lo, hi in [("positive_train", 0.4, 1.8), ("positive_test", 0.4, 1.8)]:
    kept = dropped = 0
    for f in glob.glob(f"my_custom_model/hey_sofi/{d}/*.wav"):
        w = wave.open(f); dur = w.getnframes() / w.getframerate(); w.close()
        if dur < lo or dur > hi:
            os.remove(f); dropped += 1
        else:
            kept += 1
    print(f"{d}: kept {kept}, dropped {dropped}", flush=True)
