#!/usr/bin/env python3
"""Restore the matching local model assets from your original project ZIP."""
import argparse
import hashlib
import io
from pathlib import Path
import zipfile

ROOT = Path(__file__).resolve().parents[1]
PREFIX = "SemanticReader/app/src/main/assets/"
COMPILED = "SemanticReader/app/build/intermediates/compressed_assets/debug/out/assets/"
ASSETS = {
    "tokenizer_config.json": "a1d6bc8734a6f635dc158508bef000f8e2e5a759c7d92f984b2c86e5ff53425b",
    "reranker/tokenizer_config.json": "a020703a7398b72b265e8d4435ffb205e65031e452d0c7531c919289247e4631",
    "reranker/vocab.txt": "66f4d8a59a8a9c8778ffc2f6b422eaa2f387f3d5a516160ee523c0754fd96a00",
    "reranker/tokenizer.json": "62c24cdc13d4c9952d63718d6c9fa4c287974249e16b7ade6d5a85e7bbb75626",
    "special_tokens_map.json": "d05497f1da52c5e09554c0cd874037a083e1dc1b9cfd48034d1c717f1afc07a7",
    "tokenizer.json": "0b44a9d7b51c3c62626640cda0e2c2f70fdacdc25bbbd68038369d14ebdf4c39",
    "model.onnx": "4d24e2bc01a447951524466ef533e52944bf48509e6552810bcee1a2711cb02c",
    "reranker/model.onnx": "1825907d6c1a9001ff78124780bbde20a614a8c3df3b63409cf3c72c6fe5c8b4",
}

def sha(data):
    return hashlib.sha256(data).hexdigest()

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("archive", type=Path, help="original SemanticReader.zip")
    args = parser.parse_args()
    destination = ROOT / "app/src/main/assets"
    with zipfile.ZipFile(args.archive) as source:
        for path, digest in ASSETS.items():
            target = destination / path
            if target.exists():
                if sha(target.read_bytes()) != digest:
                    raise SystemExit(f"Refusing to overwrite a different file: {target}")
                print(f"Already present: {path}")
                continue
            try:
                data = source.read(PREFIX + path)
            except KeyError:
                if not path.endswith(".onnx"):
                    raise
                with zipfile.ZipFile(io.BytesIO(source.read(COMPILED + path + ".jar"))) as jar:
                    data = jar.read("assets/" + path)
            if sha(data) != digest:
                raise SystemExit(f"Checksum mismatch: {path}")
            target.parent.mkdir(parents=True, exist_ok=True)
            with target.open("xb") as output:
                output.write(data)
            print(f"Restored: {path}")

if __name__ == "__main__":
    main()
