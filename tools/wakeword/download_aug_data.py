#!/usr/bin/env python3
"""Download augmentation data: MIT room impulse responses + 1h of FMA music + 2000 AudioSet clips."""
import os
import datasets
import numpy as np
import scipy.io.wavfile
from tqdm import tqdm

output_dir = "./mit_rirs"
if not os.path.exists(output_dir):
    os.mkdir(output_dir)
    rir_dataset = datasets.load_dataset(
        "davidscripka/MIT_environmental_impulse_responses", split="train", streaming=True)
    for row in tqdm(rir_dataset):
        name = row["audio"]["path"].split("/")[-1]
        scipy.io.wavfile.write(os.path.join(output_dir, name), 16000,
                               (row["audio"]["array"] * 32767).astype(np.int16))

output_dir = "./fma"
if not os.path.exists(output_dir):
    os.mkdir(output_dir)
    fma_dataset = datasets.load_dataset("rudraml/fma", name="small", split="train", streaming=True)
    fma_dataset = iter(fma_dataset.cast_column("audio", datasets.Audio(sampling_rate=16000)))
    n_hours = 1
    for i in tqdm(range(n_hours * 3600 // 30)):
        row = next(fma_dataset)
        name = row["audio"]["path"].split("/")[-1].replace(".mp3", ".wav")
        scipy.io.wavfile.write(os.path.join(output_dir, name), 16000,
                               (row["audio"]["array"] * 32767).astype(np.int16))

output_dir = "./audioset_16k"
if not os.path.exists(output_dir):
    os.mkdir(output_dir)
    import io
    import pyarrow.parquet as pq
    import soundfile as sf
    import huggingface_hub
    n = 0
    for shard in range(8):
        path = huggingface_hub.hf_hub_download(
            "agkphysics/AudioSet", f"data/bal_train/{shard:02d}.parquet", repo_type="dataset")
        table = pq.read_table(path, columns=["audio"])
        for audio in table.column("audio").to_pylist():
            if n >= 2000:
                break
            data, sr = sf.read(io.BytesIO(audio["bytes"]), dtype="float32")
            if data.ndim > 1:
                data = data.mean(axis=1)
            if sr != 16000:
                import librosa
                data = librosa.resample(data, orig_sr=sr, target_sr=16000)
            scipy.io.wavfile.write(os.path.join(output_dir, f"as_{n:05d}.wav"), 16000,
                                   (data * 32767).astype(np.int16))
            n += 1
        if n >= 2000:
            break
    print(f"saved {n} audioset clips")
