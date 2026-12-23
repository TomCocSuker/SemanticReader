#!/usr/bin/env python3
"""Find input/output names and tokenizer structure for mMiniLMv2."""
import argparse
import json, re
from pathlib import Path

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("model_dir", type=Path, help="directory containing tokenize.json and model_qint8_arm64.onnx")
MODEL_DIR = parser.parse_args().model_dir

# 1. tokenize.json
with open(f"{MODEL_DIR}/tokenize.json") as f:
    tok = json.load(f)

model = tok.get('model', {})
print("model.type:", model.get('type'))
vocab = model.get('vocab', {})
print("vocab type:", type(vocab).__name__, "size:", len(vocab) if vocab else 0)

added = tok.get('added_tokens', [])
added_map = {t['content']: t['id'] for t in added}
print("special tokens:", {t['content']: t['id'] for t in added if t.get('special')})

# Quick vocab test — look for ▁ tokens
if isinstance(vocab, dict):
    spm_tokens = [(k, v) for k, v in vocab.items() if k.startswith('▁')]
    print(f"\n▁-prefixed tokens: {len(spm_tokens)}")
    print("First 10:", spm_tokens[:10])
    # Check Cyrillic
    cyr = [(k, v) for k, v in vocab.items() if any(0x0400 <= ord(c) <= 0x04FF for c in k)]
    print(f"Cyrillic tokens: {len(cyr)}, first 10: {cyr[:10]}")

# 2. Find graph inputs/outputs from ONNX binary
with open(f"{MODEL_DIR}/model_qint8_arm64.onnx", "rb") as f:
    raw = f.read()

print(f"\nModel size: {len(raw)/1024/1024:.1f} MB")

# Find strings near 'input_ids' and 'attention_mask'
for target in [b'input_ids', b'attention_mask', b'token_type_ids', b'logits', b'output']:
    pos = raw.find(target)
    if pos >= 0:
        ctx = raw[max(0,pos-10):pos+len(target)+50]
        print(f"\n{target.decode()!r} at offset {pos}")
        # Show nearby printable text
        nearby = re.findall(rb'[ -~]{3,}', ctx)
        print("  nearby:", [s.decode() for s in nearby])
