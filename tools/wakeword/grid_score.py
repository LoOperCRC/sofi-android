#!/usr/bin/env python3
"""Rejilla completa de puntajes para un modelo de wake word, sin decidir nada.

validate_model.py responde "pasa o no pasa" con un umbral elegido solo. Esto
imprime la tabla cruda: cada frase x cada voz x cada velocidad, para ver dónde
está el margen y qué frase es la que falla.

  grid_score.py --tflite X.tflite --voices es_ES-carlfm-x_low,es_AR-daniela-high
"""
import argparse, json, os, sys, tempfile
import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import validate_model as vm

REQUIRED = ["hey sofi"]
OPTIONAL = ["hey sofía", "ey sofi", "hey sofy"]
SOFT = ["oye sofi"]
NEG = ["sofi", "sofía", "hola sofía", "sofi lópez", "en sofía hace frío",
       "qué hora es", "buenos días", "hola cómo estás"]
SPEEDS = [0.7, 0.8, 0.9, 1.0, 1.1, 1.2, 1.3]


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--tflite", required=True)
    ap.add_argument("--piper", default="./piper/piper")
    ap.add_argument("--voices-dir", default="voices")
    ap.add_argument("--voices", required=True)
    ap.add_argument("--out", default="grid.json")
    a = ap.parse_args()

    tmp = tempfile.mkdtemp()
    rows = []
    for v in a.voices.split(","):
        model = os.path.join(a.voices_dir, v + ".onnx")
        if not os.path.exists(model):
            print(f"falta {model}", file=sys.stderr)
            continue
        for kind, phrases, speeds in (("req", REQUIRED, SPEEDS),
                                      ("opt", OPTIONAL, [0.85, 1.0, 1.2]),
                                      ("soft", SOFT, [0.85, 1.0, 1.2]),
                                      ("neg", NEG, [1.0])):
            for p in phrases:
                for s in speeds:
                    out = os.path.join(tmp, f"{v}_{len(rows)}.wav")
                    vm.piper_tts(a.piper, model, p, s, out)
                    x = vm.to16k(out)
                    score = vm.score(a.tflite, "tflite", x)
                    rows.append({"voice": v, "kind": kind, "phrase": p,
                                 "speed": s, "score": round(score, 4)})
                    print(f"{kind:4s} {v:22s} {p:18s} x{s:<4} {score:.3f}", flush=True)
    with open(a.out, "w") as f:
        json.dump(rows, f, indent=1)

    print("\n== resumen por tipo ==")
    for kind in ("req", "opt", "soft", "neg"):
        vals = [r["score"] for r in rows if r["kind"] == kind]
        if vals:
            print(f"{kind}: n={len(vals)} min={min(vals):.3f} max={max(vals):.3f}")
    print("\n== requeridas: recall por umbral ==")
    req = [r["score"] for r in rows if r["kind"] == "req"]
    for t in (0.1, 0.15, 0.2, 0.3, 0.4, 0.5):
        print(f"  umbral {t:.2f}: {sum(1 for x in req if x >= t)}/{len(req)}")
    print("\n== requeridas por velocidad ==")
    for s in SPEEDS:
        vals = [r["score"] for r in rows if r["kind"] == "req" and r["speed"] == s]
        if vals:
            print(f"  x{s}: min={min(vals):.3f} max={max(vals):.3f}")
    print("\n== requeridas por voz ==")
    for v in sorted({r["voice"] for r in rows}):
        vals = [r["score"] for r in rows if r["kind"] == "req" and r["voice"] == v]
        if vals:
            print(f"  {v}: min={min(vals):.3f} max={max(vals):.3f}")


if __name__ == "__main__":
    main()
