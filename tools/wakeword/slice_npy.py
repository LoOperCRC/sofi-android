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
    total = data_start + rows * row_bytes
    print(f"original shape {shape} dtype {descr}; slicing {rows} rows ({total/1e9:.2f} GB)")
    fetch_range(a.url, 0, total - 1, a.out + ".raw")
    raw = open(a.out + ".raw", "rb").read()
    body = raw[data_start:data_start + rows * row_bytes]
    new_meta = f"{{'descr': '{descr}', 'fortran_order': False, 'shape': ({rows}, {', '.join(str(d) for d in shape[1:])}{',' if len(shape)==2 else ''}), }}"
    pad = 64 - ((10 + len(new_meta) + 1) % 64)
    new_head = b"\x93NUMPY\x01\x00" + struct.pack("<H", len(new_meta) + pad + 1) + (new_meta + " " * pad + "\n").encode("latin1")
    with open(a.out, "wb") as f:
        f.write(new_head)
        f.write(body)
    print(f"wrote {a.out}")

if __name__ == "__main__":
    main()
