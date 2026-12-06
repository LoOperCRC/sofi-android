#!/usr/bin/env python3
"""Drop junk positive clips: bad total length, or rushed/truncated speech (active part < 0.5 s)."""
import glob, os, wave
import numpy as np
for d in ["positive_train", "positive_test"]:
    kept = dropped = 0
    for f in glob.glob(f"my_custom_model/heylumos/{d}/*.wav"):
        w = wave.open(f); n = w.getnframes(); sr = w.getframerate()
        x = np.frombuffer(w.readframes(n), dtype=np.int16).astype(np.float32); w.close()
        dur = n / sr
        nz = np.where(np.abs(x) > 500)[0]
        act = (nz[-1] - nz[0]) / sr if len(nz) else 0
        if dur < 0.5 or dur > 2.0 or act < 0.7 or act > 1.6:
            os.remove(f); dropped += 1
        else:
            kept += 1
    print(f"{d}: kept {kept}, dropped {dropped}", flush=True)
