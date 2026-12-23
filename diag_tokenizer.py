#!/usr/bin/env python3
"""
Verify tokenizer with the known vocab size (151644, embed_dim=128).
Also check Russian text tokenization via byte fallback.
"""
import json
from pathlib import Path

TOK_PATH = Path(__file__).resolve().parent / "app/src/main/assets/reranker/tokenizer.json"
with open(TOK_PATH) as f:
    data = json.load(f)

vocab = {}
for idx, entry in enumerate(data['model']['vocab']):
    vocab[entry[0]] = idx

added = {}
for t in data.get('added_tokens', []):
    added[t['content']] = t['id']

print(f"Vocab: {len(vocab)}, Added: {len(added)}, Max valid ID: {max(max(vocab.values()), max(added.values()))}")

def encode(text):
    tokens = []
    i = 0
    while i < len(text):
        matched = False
        max_len = min(len(text) - i, 32)
        for length in range(max_len, 0, -1):
            sub = text[i:i+length]
            tid = added.get(sub) if added.get(sub) is not None else vocab.get(sub)
            if tid is not None:
                tokens.append((sub, tid))
                i += length
                matched = True
                break
        if not matched:
            # byte fallback
            for b in text[i].encode('utf-8'):
                hex_tok = f"<0x{b:02X}>"
                tid = added.get(hex_tok) if added.get(hex_tok) is not None else vocab.get(hex_tok)
                if tid is not None:
                    tokens.append((hex_tok, tid))
                # If not found, char is dropped
            i += 1
    return tokens

# Test the byte fallback tokens exist in vocab
print("\n=== Byte fallback token existence ===")
for b in range(0x20, 0x80):
    hex_tok = f"<0x{b:02X}>"
    exists = hex_tok in vocab or hex_tok in added
    if not exists and b < 0x40:
        print(f"  MISSING: {hex_tok!r}")

# Check a few Cyrillic byte sequences
print("\n=== Cyrillic char tokenization ===")
for char in "Рез":
    b_list = char.encode('utf-8')
    print(f"Char {char!r} → UTF-8: {[f'<0x{b:02X}>' for b in b_list]}")
    for b in b_list:
        hex_tok = f"<0x{b:02X}>"
        tid = added.get(hex_tok) or vocab.get(hex_tok)
        print(f"  {hex_tok} → id={tid}")

# Main tests
print("\n=== Encode tests (no ▁ normalization) ===")
tests = [
    "machine learning",
    "neural network",
    "deep learning model",
    "Результаты квартала",
    "the document",
    "relevant passage",
]
for text in tests:
    toks = encode(text)
    ids = [t[1] for t in toks]
    oob = [i for i in ids if i >= 151644]
    print(f"{text!r:40s} → {len(toks)} tokens, OOB={oob}")
    if not toks:
        print(f"  ❌ EMPTY!")

# Check what the actual SentencePiece model type is
print("\n=== Model type ===")
print("model.type:", data['model'].get('type'))
print("model.byte_fallback:", data['model'].get('byte_fallback'))
print("First 10 vocab entries:", data['model']['vocab'][:10])
