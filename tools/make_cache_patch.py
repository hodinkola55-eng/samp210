#!/usr/bin/env python3
"""
GREEN CITY RP — Incremental Cache Patch Builder

Updates cache_manifest.json against a local cache directory or files,
copies ONLY changed/new files into an output folder for GitHub Releases,
and prints the exact gh release command to publish the delta patch.

Usage:
    python3 tools/make_cache_patch.py \
        --manifest cache_manifest.json \
        --cache-dir /path/to/updated/files \
        --tag cache-patch-v3 \
        --version 3 \
        --out /path/to/patch_out
"""
import argparse
import json
import os
import shutil
import zlib

REPO = "hodinkola55-eng/samp210"
SKIP_NAMES = {
    "samp_log.txt", "svlog.txt", "native_crash.txt", "java_crash.txt",
    "gtasatelem.set", "gtasamp10.b", ".htaccess", "gta_sa.set",
    "settings.ini", "cache_index.json", "crash_log.log"
}


def crc32_file(path: str) -> str:
    crc = 0
    with open(path, "rb") as f:
        while True:
            chunk = f.read(1 << 20)
            if not chunk:
                break
            crc = zlib.crc32(chunk, crc)
    return f"{crc & 0xFFFFFFFF:08x}"


def asset_name(rel: str) -> str:
    return rel.replace("/", "__").replace("\\", "__")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--manifest", default="cache_manifest.json")
    ap.add_argument("--cache-dir", required=True)
    ap.add_argument("--tag", required=True)
    ap.add_argument("--version", type=int, required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--repo", default=REPO)
    args = ap.parse_args()

    with open(args.manifest, "r", encoding="utf-8") as f:
        manifest = json.load(f)

    by_path = {e["path"]: e for e in manifest["files"]}
    os.makedirs(args.out, exist_ok=True)
    changed = []
    total_patch_bytes = 0

    for root, _, files in os.walk(args.cache_dir):
        for name in files:
            if name.lower() in SKIP_NAMES:
                continue
            full = os.path.join(root, name)
            rel = os.path.relpath(full, args.cache_dir).replace("\\", "/")
            if any(ord(c) > 127 for c in rel):
                continue
            sz = os.path.getsize(full)
            crc = crc32_file(full)
            old = by_path.get(rel)
            if old and old.get("size") == sz and old.get("crc32") == crc:
                continue
            an = asset_name(rel)
            shutil.copy2(full, os.path.join(args.out, an))
            by_path[rel] = {
                "path": rel,
                "size": sz,
                "crc32": crc,
                "url": f"https://github.com/{args.repo}/releases/download/{args.tag}/{an}"
            }
            changed.append((rel, sz, crc))
            total_patch_bytes += sz

    manifest["version"] = args.version
    manifest["patch_tag"] = args.tag
    manifest["patch_size_bytes"] = total_patch_bytes
    manifest["files"] = sorted(by_path.values(), key=lambda x: x["path"].lower())

    with open(args.manifest, "w", encoding="utf-8") as f:
        json.dump(manifest, f, ensure_ascii=False, separators=(",", ":"))

    print(f"Changed files: {len(changed)} ({total_patch_bytes/1024/1024:.2f} MB)")
    for rel, sz, crc in changed:
        print(f"  + {rel} ({sz:,} bytes, crc32={crc})")
    if changed:
        print("\nPublish command:")
        print(f'  gh release create {args.tag} "{args.out}"/* --repo {args.repo} --title "Cache Patch v{args.version}"')


if __name__ == "__main__":
    main()
