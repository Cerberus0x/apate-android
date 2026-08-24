#!/usr/bin/env python3
"""Strict verifier for a user-produced official Windows Apate v1.4.2 result ZIP.

It validates returned files by reconstructing their Legacy V1 revealed byte stream directly
into SHA-256 state. It never creates an output file and never fabricates Windows disguise data.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path, PurePosixPath
import shutil
import struct
import sys
import tempfile
import zipfile


MAX_MASK_LENGTH_EXCLUSIVE = 306_783_378
BLOCK = 1_048_576


class VerificationError(Exception):
    pass


def sha256_file(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        while chunk := handle.read(BLOCK):
            digest.update(chunk)
    return digest.hexdigest()


def sha256_range(path: Path, offset: int, length: int) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        handle.seek(offset)
        remaining = length
        while remaining:
            chunk = handle.read(min(BLOCK, remaining))
            if not chunk:
                raise VerificationError(f"{path.name}: unexpected EOF in mask bytes")
            digest.update(chunk)
            remaining -= len(chunk)
    return digest.hexdigest()


def legacy_revealed_hash(path: Path) -> tuple[int, str, int]:
    length = path.stat().st_size
    if length < 5:
        raise VerificationError(f"{path.name}: Legacy V1 file is shorter than 5 bytes")
    with path.open("rb") as handle:
        handle.seek(length - 4)
        mask_length = struct.unpack("<i", handle.read(4))[0]
        if not 1 <= mask_length < MAX_MASK_LENGTH_EXCLUSIVE:
            raise VerificationError(f"{path.name}: invalid Legacy V1 mask length {mask_length}")
        original_length = length - mask_length - 4
        if original_length < 0:
            raise VerificationError(f"{path.name}: negative Legacy V1 original length")
        saved_head = min(original_length, mask_length)
        tail_start = max(original_length, mask_length)
        if tail_start + saved_head + 4 != length:
            raise VerificationError(f"{path.name}: Legacy V1 length equation does not hold")
        digest = hashlib.sha256()
        restored = 0
        while restored < saved_head:
            count = min(BLOCK, saved_head - restored)
            handle.seek(tail_start + saved_head - restored - count)
            digest.update(handle.read(count)[::-1])
            restored += count
        handle.seek(saved_head)
        remaining = original_length - saved_head
        while remaining:
            chunk = handle.read(min(BLOCK, remaining))
            if not chunk:
                raise VerificationError(f"{path.name}: unexpected EOF in original payload")
            digest.update(chunk)
            remaining -= len(chunk)
    return original_length, digest.hexdigest(), mask_length


def read_unique_members(archive: zipfile.ZipFile) -> dict[str, zipfile.ZipInfo]:
    members: dict[str, zipfile.ZipInfo] = {}
    for info in archive.infolist():
        if info.is_dir():
            continue
        path = PurePosixPath(info.filename)
        if path.is_absolute() or ".." in path.parts:
            raise VerificationError(f"unsafe ZIP path: {info.filename}")
        if info.filename in members:
            raise VerificationError(f"duplicate ZIP member: {info.filename}")
        members[info.filename] = info
    return members


def validate_request(request: zipfile.ZipFile, members: dict[str, zipfile.ZipInfo], manifest: dict[str, object]) -> None:
    for case in manifest["cases"]:
        source_path = case["source"]
        if source_path not in members:
            raise VerificationError(f"request missing source: {source_path}")
        source = request.read(source_path)
        if len(source) != case["source_size"] or hashlib.sha256(source).hexdigest() != case["source_sha256"]:
            raise VerificationError(f"request source hash mismatch: {source_path}")
    for mask in manifest["custom_masks"]:
        mask_path = mask["path"]
        if mask_path not in members:
            raise VerificationError(f"request missing custom mask: {mask_path}")
        data = request.read(mask_path)
        if len(data) != mask["size"] or hashlib.sha256(data).hexdigest() != mask["sha256"]:
            raise VerificationError(f"request custom mask hash mismatch: {mask_path}")


def expected_result_paths(manifest: dict[str, object]) -> set[str]:
    paths = {"execution-notes.txt"}
    for case in manifest["cases"]:
        paths.add(case["expected_result"])
        if "intermediate_result" in case:
            paths.add(case["intermediate_result"])
    return paths


def extract_expected_results(archive: zipfile.ZipFile, members: dict[str, zipfile.ZipInfo], directory: Path) -> None:
    for name in members:
        destination = directory / PurePosixPath(name)
        destination.parent.mkdir(parents=True, exist_ok=True)
        with archive.open(name) as source, destination.open("wb") as output:
            shutil.copyfileobj(source, output, BLOCK)


def verify_case(case: dict[str, object], root: Path) -> None:
    result = root / PurePosixPath(case["expected_result"])
    size, restored_hash, mask_length = legacy_revealed_hash(result)
    if mask_length != case["mask_length"]:
        raise VerificationError(f"{case['id']}: returned trailer mask length is {mask_length}, expected {case['mask_length']}")
    if "intermediate_result" not in case:
        if sha256_range(result, 0, mask_length) != case["mask_sha256"]:
            raise VerificationError(f"{case['id']}: returned mask bytes do not match the requested Windows mode")
        if size != case["source_size"] or restored_hash != case["source_sha256"]:
            raise VerificationError(f"{case['id']}: Windows output does not restore to the supplied original hash")
        return

    intermediate = root / PurePosixPath(case["intermediate_result"])
    intermediate_size, intermediate_hash, intermediate_mask_length = legacy_revealed_hash(intermediate)
    intermediate_layer, final_layer = case["layers"]
    if intermediate_mask_length != intermediate_layer["mask_length"]:
        raise VerificationError(f"{case['id']}: nested intermediate is not the expected JPG Legacy layer")
    if sha256_range(intermediate, 0, intermediate_mask_length) != intermediate_layer["mask_sha256"]:
        raise VerificationError(f"{case['id']}: nested intermediate mask bytes do not match JPG")
    if sha256_range(result, 0, mask_length) != final_layer["mask_sha256"]:
        raise VerificationError(f"{case['id']}: final mask bytes do not match EXE")
    if intermediate_size != case["source_size"] or intermediate_hash != case["source_sha256"]:
        raise VerificationError(f"{case['id']}: nested JPG intermediate does not restore to the supplied original hash")
    if size != intermediate.stat().st_size or restored_hash != sha256_file(intermediate):
        raise VerificationError(f"{case['id']}: final EXE layer does not restore byte-for-byte to its returned JPG intermediate")


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument("--request", required=True)
    parser.add_argument("--results", required=True)
    args = parser.parse_args()
    try:
        with zipfile.ZipFile(args.request) as request:
            request_members = read_unique_members(request)
            if "manifest.json" not in request_members:
                raise VerificationError("request ZIP has no manifest.json")
            manifest = json.loads(request.read("manifest.json"))
            if manifest.get("format") != "apate-windows-v1.4.2-request":
                raise VerificationError("unexpected request manifest format")
            validate_request(request, request_members, manifest)

        with zipfile.ZipFile(args.results) as results:
            result_members = read_unique_members(results)
            expected = expected_result_paths(manifest)
            actual = set(result_members)
            missing = sorted(expected - actual)
            extra = sorted(actual - expected)
            if missing:
                raise VerificationError(f"results ZIP missing required member(s): {', '.join(missing)}")
            if extra:
                raise VerificationError(f"results ZIP has unexpected or incorrectly named member(s): {', '.join(extra)}")
            if not results.read("execution-notes.txt").strip():
                raise VerificationError("execution-notes.txt is empty")
            with tempfile.TemporaryDirectory(prefix="apate-windows-results-") as temporary:
                root = Path(temporary)
                extract_expected_results(results, result_members, root)
                for case in manifest["cases"]:
                    verify_case(case, root)
        print("PASS: all Windows v1.4.2 result cases are complete and match the request manifest")
    except (OSError, zipfile.BadZipFile, json.JSONDecodeError, VerificationError) as error:
        print(f"FAIL: {error}", file=sys.stderr)
        raise SystemExit(1)


if __name__ == "__main__":
    main()
