#!/usr/bin/env python3
"""Build a cleaned TXT edition with deterministic mapping metadata."""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import re
import sys
import tempfile
import uuid
from pathlib import Path

RULE_ID_RE = re.compile(r"^[a-z0-9-]+$")


def strict_decode(data: bytes, encoding: str = "utf-8") -> str | None:
    try:
        return data.decode(encoding, errors="strict")
    except (LookupError, UnicodeDecodeError):
        return None


def normalize_v1(text: str) -> str:
    if text.startswith("\ufeff"):
        text = text[1:]
    return re.sub(r"[\r\n\t \u3000]", "", text)


def utf16_len(text: str) -> int:
    return len(text.encode("utf-16-le")) // 2


def canonical_length(text: str) -> int:
    return utf16_len(normalize_v1(text))


def to_canonical(raw: str, raw_index: int) -> int:
    if raw_index < 0 or raw_index > len(raw):
        raise ValueError("raw offset out of range")
    return canonical_length(raw[:raw_index])


def sha256_hex(data: bytes) -> str:
    return hashlib.sha256(data).hexdigest()


def content_hash_v1(raw: str) -> str:
    return sha256_hex(normalize_v1(raw).encode("utf-8"))


def compile_body(raw: str, rules: list[dict]) -> list[dict]:
    patches: list[dict] = []
    seen: set[str] = set()
    if not isinstance(rules, list):
        raise ValueError("rules must be a list")
    try:
        ordered = sorted(rules, key=lambda r: (r["priority"], r["id"]))
    except (KeyError, TypeError) as exc:
        raise ValueError("invalid rule") from exc
    for rule in ordered:
        if not isinstance(rule, dict):
            raise ValueError("unsupported rule")
        rule_id = rule.get("id")
        priority = rule.get("priority")
        target = rule.get("target")
        find = rule.get("find")
        put = rule.get("put")
        if (
            not isinstance(rule_id, str)
            or not RULE_ID_RE.match(rule_id)
            or rule_id in seen
            or target != "body"
            or not isinstance(priority, int)
            or isinstance(priority, bool)
            or not isinstance(find, str)
            or not find
            or not isinstance(put, str)
            or "\r" in find
            or "\n" in find
            or "\r" in put
            or "\n" in put
        ):
            raise ValueError("unsupported rule")
        seen.add(rule_id)
        start = 0
        while True:
            index = raw.find(find, start)
            if index < 0:
                break
            end = index + len(find)
            if not any(p["from"] < end and index < p["to"] for p in patches):
                patches.append(
                    {
                        "from": index,
                        "to": end,
                        "original": find,
                        "replacement": put,
                        "rule": rule_id,
                    }
                )
            start = end
    return sorted(patches, key=lambda p: p["from"])


def apply_approved(raw: str, approved: list[dict]) -> str:
    cursor = 0
    chunks: list[str] = []
    for patch in sorted(approved, key=lambda p: p["from"]):
        start = patch["from"]
        end = patch["to"]
        if (
            start < cursor
            or end <= start
            or raw[start:end] != patch["original"]
        ):
            raise ValueError("Stale or overlapping patch")
        chunks.append(raw[cursor:start])
        chunks.append(patch["replacement"])
        cursor = end
    chunks.append(raw[cursor:])
    return "".join(chunks)


def unchanged_ranges(
    raw: str, next_raw: str, patches: list[dict]
) -> list[list[int]]:
    ranges: list[list[int]] = []
    delta = 0
    cursor = 0

    def add_segment(seg_start: int, seg_end: int, current_delta: int) -> None:
        if seg_end <= seg_start:
            return
        old_lo = to_canonical(raw, seg_start)
        old_hi = to_canonical(raw, seg_end)
        new_start = seg_start + current_delta
        new_end = seg_end + current_delta
        new_lo = to_canonical(next_raw, new_start)
        new_hi = to_canonical(next_raw, new_end)
        if old_hi - old_lo != new_hi - new_lo:
            raise ValueError("mapping length mismatch")
        if normalize_v1(raw[seg_start:seg_end]) != normalize_v1(
            next_raw[new_start:new_end]
        ):
            raise ValueError("mapping content mismatch")
        if old_hi > old_lo:
            ranges.append([old_lo, old_hi, new_lo])

    for patch in patches:
        start = patch["from"]
        end = patch["to"]
        add_segment(cursor, start, delta)
        delta += len(patch["replacement"]) - (end - start)
        cursor = end
    add_segment(cursor, len(raw), delta)
    return ranges


def validate_unchanged_ranges(ranges, old_total=None, new_total=None):
    result = []
    prev_old_end = 0
    prev_new_end = 0
    for index, raw in enumerate(ranges):
        if not isinstance(raw, (list, tuple)) or len(raw) != 3:
            raise ValueError("invalid unchanged range")
        old_lo, old_hi, new_lo = raw
        if (
            not all(isinstance(v, int) and not isinstance(v, bool) for v in raw)
            or old_lo < 0
            or old_hi <= old_lo
            or new_lo < 0
            or (old_total is not None and old_hi > old_total)
            or (new_total is not None and new_lo + (old_hi - old_lo) > new_total)
        ):
            raise ValueError("invalid unchanged range")
        new_hi = new_lo + (old_hi - old_lo)
        if index > 0 and (old_lo < prev_old_end or new_lo < prev_new_end):
            raise ValueError("overlapping or unsorted ranges")
        prev_old_end = old_hi
        prev_new_end = new_hi
        result.append((old_lo, old_hi, new_lo))
    return result


def migrate_offset(ranges, old_offset, old_total=None, new_total=None):
    if (
        not isinstance(old_offset, int)
        or isinstance(old_offset, bool)
        or old_offset < 0
        or (old_total is not None and old_offset > old_total)
    ):
        raise ValueError("invalid offset")
    valid = validate_unchanged_ranges(ranges, old_total, new_total)
    for old_lo, old_hi, new_lo in valid:
        if old_lo <= old_offset < old_hi:
            return {
                "status": "exact",
                "offset": new_lo + (old_offset - old_lo),
            }
        if old_total is not None and old_offset == old_hi == old_total:
            return {
                "status": "exact",
                "offset": new_lo + (old_hi - old_lo),
            }
    return {"status": "review"}


def migrate_range(ranges, lo, hi, old_total=None, new_total=None):
    if (
        not isinstance(lo, int)
        or not isinstance(hi, int)
        or isinstance(lo, bool)
        or isinstance(hi, bool)
        or lo < 0
        or hi <= lo
        or (old_total is not None and hi > old_total)
    ):
        raise ValueError("invalid selection")
    valid = validate_unchanged_ranges(ranges, old_total, new_total)
    for old_lo, old_hi, new_lo in valid:
        if old_lo <= lo and hi <= old_hi:
            return {
                "status": "exact",
                "lo": new_lo + (lo - old_lo),
                "hi": new_lo + (hi - old_lo),
            }
    return {"status": "review"}


def build_edition(
    raw: str,
    rules: list[dict],
    approved_rule_ids: list[str] | None = None,
    book_uuid: str | None = None,
) -> dict:
    selected_rules = rules
    if approved_rule_ids is not None:
        all_ids = {
            rule.get("id") for rule in rules if isinstance(rule, dict)
        }
        unknown = [rid for rid in approved_rule_ids if rid not in all_ids]
        if unknown:
            raise ValueError(f"unknown rule id: {unknown}")
        approved_set = set(approved_rule_ids)
        selected_rules = [r for r in rules if r.get("id") in approved_set]
    patches = compile_body(raw, selected_rules)
    next_text = apply_approved(raw, patches)
    if not normalize_v1(raw):
        raise ValueError("empty source")
    if not normalize_v1(next_text):
        raise ValueError("empty result")
    old_canonical = normalize_v1(raw)
    new_canonical = normalize_v1(next_text)
    old_hash = content_hash_v1(raw)
    new_hash = content_hash_v1(next_text)
    ranges = unchanged_ranges(raw, next_text, patches)
    manifest = {
        "schema": 1,
        "bookUuid": book_uuid or str(uuid.uuid4()),
        "normVersion": 1,
        "contentHash": new_hash,
        "parentContentHash": old_hash,
        "fileHash": sha256_hex(next_text.encode("utf-8")),
        "encoding": "UTF-8",
        "totalUnits": utf16_len(new_canonical),
        "parentTotalUnits": utf16_len(old_canonical),
        "bakedRuleIds": [p["rule"] for p in patches],
        "ruleProfile": "yuedu-literal-1",
    }
    changes = {
        "schema": 1,
        "normVersion": 1,
        "parentContentHash": old_hash,
        "contentHash": new_hash,
        "ranges": ranges,
    }
    return {
        "nextText": next_text,
        "patches": patches,
        "manifest": manifest,
        "changes": changes,
    }


def _atomic_write(path: Path, data: bytes) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    fd, tmp_name = tempfile.mkstemp(prefix=path.name + ".", dir=str(path.parent))
    try:
        with os.fdopen(fd, "wb") as tmp:
            tmp.write(data)
            tmp.flush()
            os.fsync(tmp.fileno())
        os.replace(tmp_name, path)
    except Exception:
        try:
            os.unlink(tmp_name)
        except OSError:
            pass
        raise


def write_edition(
    input_path: Path,
    output_path: Path,
    rules: list[dict],
    encoding: str = "utf-8",
    approved_rule_ids: list[str] | None = None,
    book_uuid: str | None = None,
) -> dict:
    if input_path.resolve() == output_path.resolve():
        raise ValueError("output must not overwrite input")
    raw_bytes = input_path.read_bytes()
    raw = raw_bytes.decode(encoding)
    result = build_edition(raw, rules, approved_rule_ids, book_uuid)
    output_bytes = result["nextText"].encode("utf-8")
    manifest_path = output_path.with_name(output_path.stem + ".manifest.json")
    changes_path = output_path.with_name(output_path.stem + ".changes.json")
    _atomic_write(output_path, output_bytes)
    _atomic_write(
        manifest_path,
        json.dumps(result["manifest"], ensure_ascii=False, indent=2).encode(
            "utf-8"
        ),
    )
    _atomic_write(
        changes_path,
        json.dumps(result["changes"], ensure_ascii=False, indent=2).encode(
            "utf-8"
        ),
    )
    return result


def load_rules(path: Path) -> list[dict]:
    data = json.loads(path.read_text(encoding="utf-8"))
    if isinstance(data, dict) and "rules" in data:
        rules = data["rules"]
    elif isinstance(data, dict) and "cases" in data and "rules" in data:
        rules = data["rules"]
    else:
        rules = data
    if not isinstance(rules, list):
        raise ValueError("rules file must contain a rule list")
    return rules


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--input", required=True)
    parser.add_argument("--output", required=True)
    parser.add_argument("--rules", required=True)
    parser.add_argument("--encoding", default="utf-8")
    parser.add_argument("--rule-id", action="append", default=[])
    parser.add_argument("--book-uuid")
    args = parser.parse_args()
    try:
        rules = load_rules(Path(args.rules))
        result = write_edition(
            Path(args.input),
            Path(args.output),
            rules,
            encoding=args.encoding,
            approved_rule_ids=args.rule_id or None,
            book_uuid=args.book_uuid,
        )
    except (OSError, UnicodeError, ValueError) as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 1
    manifest = result["manifest"]
    print(
        f"wrote {args.output} patches={len(result['patches'])} "
        f"totalUnits={manifest['totalUnits']} contentHash={manifest['contentHash']}"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
