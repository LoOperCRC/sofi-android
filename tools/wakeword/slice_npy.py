#!/usr/bin/env python3
"""Download only the first N rows of a large remote .npy (HTTP range) and
save it locally as a valid .npy with the adjusted shape."""
import argparse, ast, struct, subprocess, sys

def fetch_range(url, start, end, out_path):
    subprocess.run(["curl", "-sfL", "--retry", "3", "-r", f"{start}-{end}",
                    "-o", out_path, url], check=True)

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--url", required=True)
    ap.add_argument("--hours", type=float, required=True)
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    head_path = a.out + ".head"
    fetch_range(a.url, 0, 4095, head_path)
    head = open(head_path, "rb").read()
    assert head[:6] == b"\x93NUMPY", "not an npy file"
    major, minor = head[6], head[7]
    if major == 1:
        hlen = struct.unpack("<H", head[8:10])[0]
        hoff = 10
    else:
        hlen = struct.unpack("<I", head[8:12])[0]
        hoff = 12
    meta = ast.literal_eval(head[hoff:hoff + hlen].decode("latin1"))
    descr, fortran, shape = meta["descr"], meta["fortran_order"], meta["shape"]
    assert not fortran and len(shape) >= 2
    inner = 1
    for d in shape[1:]:
        inner *= d
    row_bytes = inner * (2 if descr.endswith("2") else 4)
    # openwakeword features: one row = one 80 ms frame
    rows = int(a.hours * 3600 / (0.08 * (shape[1] if len(shape) == 3 else 1)))
    data_start = hoff + hlen
    total_rows = shape[0]
    rows = min(rows, total_rows)
    nchunks = 25
    per = rows // nchunks
    rows = per * nchunks
    print(f"original shape {shape} dtype {descr}; sampling {rows} rows in {nchunks} spread chunks ({rows*row_bytes/1e9:.2f} GB)")
    new_meta = f"{{'descr': '{descr}', 'fortran_order': False, 'shape': ({rows}, {', '.join(str(d) for d in shape[1:])}{',' if len(shape)==2 else ''}), }}"
    pad = 64 - ((10 + len(new_meta) + 1) % 64)
    new_head = b"\x93NUMPY\x01\x00" + struct.pack("<H", len(new_meta) + pad + 1) + (new_meta + " " * pad + "\n").encode("latin1")
    stride = (total_rows - per) // (nchunks - 1)
    with open(a.out, "wb") as f:
        f.write(new_head)
        for c in range(nchunks):
            r0 = c * stride
            start = data_start + r0 * row_bytes
            end = start + per * row_bytes - 1
            fetch_range(a.url, start, end, a.out + ".part")
            body = open(a.out + ".part", "rb").read()
            assert len(body) == per * row_bytes, (c, len(body))
            f.write(body)
            print(f"chunk {c} rows {r0}-{r0+per}", flush=True)
    import os
    os.remove(a.out + ".part")
    print(f"wrote {a.out}")

if __name__ == "__main__":
    main()
