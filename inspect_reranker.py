#!/usr/bin/env python3
import json, sys, struct
from pathlib import Path

ASSET_DIR = Path(__file__).resolve().parent / "app/src/main/assets/reranker"

# ── 1. Tokenizer ──────────────────────────────────────────────────────────────
with open(f"{ASSET_DIR}/tokenizer.json") as f:
    tok = json.load(f)

print("=== TOKENIZER ===")
print("top-level keys:", list(tok.keys()))
model = tok.get("model", {})
print("model.type:", model.get("type"))
vocab = model.get("vocab", [])
print(f"vocab entries: {len(vocab)}")
print("first 5:", vocab[:5])

added = tok.get("added_tokens", [])
print("\nadded_tokens (all):")
for t in added:
    print(f"  id={t['id']}  content={t['content']!r}")

pp = tok.get("post_processor")
print("\npost_processor:", json.dumps(pp, ensure_ascii=False, indent=2) if pp else "None")

# ── 2. ONNX model ─────────────────────────────────────────────────────────────
try:
    import onnx
    m = onnx.load(f"{ASSET_DIR}/model.onnx")
    print("\n=== ONNX INPUTS ===")
    for inp in m.graph.input:
        shape = [d.dim_value or d.dim_param for d in inp.type.tensor_type.shape.dim]
        print(f"  name={inp.name!r}  elem_type={inp.type.tensor_type.elem_type}  shape={shape}")
    print("=== ONNX OUTPUTS ===")
    for out in m.graph.output:
        shape = [d.dim_value or d.dim_param for d in out.type.tensor_type.shape.dim]
        print(f"  name={out.name!r}  elem_type={out.type.tensor_type.elem_type}  shape={shape}")
except ImportError:
    print("\nonnx package not available – reading raw protobuf header instead")
    # Try reading model file to get at least the first nodes
    with open(f"{ASSET_DIR}/model.onnx", "rb") as f:
        data = f.read(4096)
    # Print printable strings (likely contain names)
    chars = []
    for b in data:
        c = chr(b)
        if c.isprintable() and c not in '\x00':
            chars.append(c)
        else:
            if len(chars) > 3:
                print("  str:", ''.join(chars))
            chars = []
