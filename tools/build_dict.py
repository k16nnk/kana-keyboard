#!/usr/bin/env python3
"""Mozc OSS辞書から、キーボードが読むバイナリ辞書を作る。

使い方: python3 build_dict.py <mozcのdictionary_ossフォルダ> <出力フォルダ>
出力: dict.bin(単語), conn.bin(品詞の連接コスト)
"""
import glob
import os
import struct
import sys


def utf16_key(s):
    # Java の String.compareTo と同じ並び(UTF-16単位)にする
    return s.encode("utf-16-be")


def build_dict(src, out):
    entries = {}
    for path in sorted(glob.glob(os.path.join(src, "dictionary0*.txt"))):
        with open(path, encoding="utf-8") as f:
            for line in f:
                p = line.rstrip("\n").split("\t")
                if len(p) < 5:
                    continue
                reading, lid, rid, cost, surface = p[0], int(p[1]), int(p[2]), int(p[3]), p[4]
                if not reading or not surface or len(reading) > 40 or len(surface) > 60:
                    continue
                cost = max(-32768, min(32767, cost))
                entries.setdefault(reading, set()).add((lid, rid, cost, surface))

    readings = sorted(entries.keys(), key=utf16_key)
    read_off = [0]
    ent_start = [0]
    read_chars = bytearray()
    ent_bytes = bytearray()
    surf_chars = bytearray()
    surf_index = {}
    n_ent = 0
    for r in readings:
        rb = r.encode("utf-16-le")
        read_chars += rb
        read_off.append(len(read_chars) // 2)
        for lid, rid, cost, surface in sorted(entries[r], key=lambda e: e[2]):
            off = surf_index.get(surface)
            sb = surface.encode("utf-16-le")
            if off is None:
                off = len(surf_chars) // 2
                surf_chars += sb
                surf_index[surface] = off
            ent_bytes += struct.pack("<hhhhi", lid, rid, cost, len(sb) // 2, off)
            n_ent += 1
        ent_start.append(n_ent)

    with open(os.path.join(out, "dict.bin"), "wb") as f:
        f.write(b"KKD1")
        f.write(struct.pack("<iiii", len(readings), n_ent, len(read_chars) // 2, len(surf_chars) // 2))
        f.write(struct.pack("<%di" % len(read_off), *read_off))
        f.write(struct.pack("<%di" % len(ent_start), *ent_start))
        f.write(read_chars)
        f.write(ent_bytes)
        f.write(surf_chars)
    print("readings", len(readings), "entries", n_ent)


def build_conn(src, out):
    with open(os.path.join(src, "connection_single_column.txt")) as f:
        n = int(f.readline())
        vals = [int(x) for x in f.read().split()]
    assert len(vals) == n * n, (len(vals), n)
    with open(os.path.join(out, "conn.bin"), "wb") as f:
        f.write(struct.pack("<i", n))
        f.write(struct.pack("<%dh" % len(vals), *vals))
    print("conn", n)


if __name__ == "__main__":
    os.makedirs(sys.argv[2], exist_ok=True)
    build_dict(sys.argv[1], sys.argv[2])
    build_conn(sys.argv[1], sys.argv[2])
