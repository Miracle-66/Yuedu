#!/usr/bin/env python3
"""Minimal LAN book transfer client for Yuedu (stdlib only)."""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import sys
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

from edition_builder import content_hash_v1, sha256_hex, strict_decode, utf16_len


class LanError(RuntimeError):
    pass


class LanClient:
    def __init__(self, base_url: str, token: str | None = None, timeout: float = 10.0) -> None:
        self.base_url = base_url.rstrip("/")
        self.token = token
        self.timeout = timeout
        self.last_transfer_mode: str | None = None

    def _request(
        self,
        method: str,
        path: str,
        token: str | None = None,
        body: dict | None = None,
        headers: dict | None = None,
    ) -> tuple[int, dict, bytes]:
        url = self.base_url + path
        data = None
        req_headers = dict(headers or {})
        if token or self.token:
            req_headers["Authorization"] = f"Bearer {token or self.token}"
        if body is not None:
            data = json.dumps(body).encode("utf-8")
            req_headers["Content-Type"] = "application/json"
        request = urllib.request.Request(url, data=data, headers=req_headers, method=method)
        try:
            with urllib.request.urlopen(request, timeout=self.timeout) as response:
                status = response.status
                response_headers = {k.lower(): v for k, v in response.headers.items()}
                payload = response.read()
                return status, response_headers, payload
        except urllib.error.HTTPError as error:
            try:
                payload = error.read()
                try:
                    parsed = json.loads(payload.decode("utf-8")) if payload else {}
                except (UnicodeDecodeError, json.JSONDecodeError):
                    parsed = {}
                raise LanError(f"HTTP {error.code}: {parsed.get('code', 'ERROR')}") from error
            finally:
                error.close()
        except urllib.error.URLError as error:
            raise LanError(f"network error: {error.reason}") from error

    def pair(self, code: str) -> str:
        status, _, payload = self._request(
            "POST", "/lan/pair", token="", body={"code": code}
        )
        if status != 200:
            raise LanError("pairing failed")
        result = json.loads(payload.decode("utf-8"))
        token = result.get("token")
        if not isinstance(token, str) or not token:
            raise LanError("missing token")
        self.token = token
        return token

    def catalog(self, since: int | None = None) -> dict:
        path = "/lan/catalog"
        if since is not None:
            path += f"?since={since}"
        status, _, payload = self._request("GET", path)
        if status != 200:
            raise LanError("catalog failed")
        return json.loads(payload.decode("utf-8"))

    def download(
        self,
        transfer_id: str,
        destination: Path,
        manifest: dict | None = None,
    ) -> dict:
        if manifest is None:
            catalog = self.catalog()
            manifest = next(
                (book for book in catalog.get("books", []) if book.get("transferId") == transfer_id),
                None,
            )
        if not isinstance(manifest, dict):
            raise LanError("transfer not found in catalog")
        expected_size = manifest.get("size")
        expected_file_hash = manifest.get("fileHash")
        if not isinstance(expected_size, int) or expected_size < 0:
            raise LanError("invalid manifest size")
        if not isinstance(expected_file_hash, str) or not expected_file_hash:
            raise LanError("invalid manifest hash")
        destination = Path(destination)
        destination.parent.mkdir(parents=True, exist_ok=True)
        part = destination.with_name(destination.name + ".part")
        part_size = part.stat().st_size if part.exists() else 0
        if part_size > expected_size:
            part.unlink()
            part_size = 0
        if part_size == expected_size:
            self.last_transfer_mode = "verified"
            self._verify_part(part, manifest)
            os.replace(part, destination)
            return {"mode": "verified", "path": str(destination), "size": expected_size}

        headers: dict[str, str] = {}
        mode = "full"
        if part_size > 0:
            headers["Range"] = f"bytes={part_size}-"
            headers["If-Range"] = f'"{expected_file_hash}"'
            mode = "resumed"
        url = f"{self.base_url}/lan/books/{urllib.parse.quote(transfer_id)}"
        request_headers = {
            "Authorization": f"Bearer {self.token}",
            **headers,
        }
        request = urllib.request.Request(url, headers=request_headers, method="GET")
        try:
            response = urllib.request.urlopen(request, timeout=self.timeout)
        except urllib.error.HTTPError as error:
            try:
                error.read()
                raise LanError(f"HTTP {error.code}") from error
            finally:
                error.close()
        except urllib.error.URLError as error:
            raise LanError(f"network error: {error.reason}") from error

        with response:
            status = response.status
            etag = response.headers.get("ETag", "")
            if status == 206:
                if mode != "resumed":
                    raise LanError("unexpected partial response")
                content_range = response.headers.get("Content-Range", "")
                if not content_range.startswith(f"bytes {part_size}-"):
                    raise LanError("unexpected range start")
                if etag.strip('"') != expected_file_hash:
                    raise LanError("etag mismatch")
                file_mode = "ab"
            elif status == 200:
                mode = "full"
                if etag and etag.strip('"') != expected_file_hash:
                    raise LanError("etag mismatch")
                file_mode = "wb"
            else:
                raise LanError(f"unexpected status {status}")
            with part.open(file_mode) as handle:
                while True:
                    chunk = response.read(65536)
                    if not chunk:
                        break
                    handle.write(chunk)
                handle.flush()
                os.fsync(handle.fileno())

        try:
            self._verify_part(part, manifest)
        except LanError:
            part.unlink(missing_ok=True)
            raise
        os.replace(part, destination)
        self.last_transfer_mode = mode
        return {"mode": mode, "path": str(destination), "size": expected_size}

    def _verify_part(self, part: Path, manifest: dict) -> None:
        if not part.exists():
            raise LanError("downloaded file missing")
        data = part.read_bytes()
        if len(data) != manifest.get("size"):
            raise LanError("size mismatch")
        if sha256_hex(data) != manifest.get("fileHash"):
            raise LanError("file hash mismatch")
        encoding = manifest.get("encoding") or "utf-8"
        raw = strict_decode(data, encoding)
        if raw is None:
            raise LanError("strict decode failed")
        content_hash = manifest.get("contentHash")
        if content_hash and content_hash_v1(raw) != content_hash:
            raise LanError("content hash mismatch")
        total_units = manifest.get("totalUnits")
        if isinstance(total_units, int) and utf16_len(raw) != total_units:
            raise LanError("total units mismatch")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--server", required=True)
    parser.add_argument("--code", required=True)
    parser.add_argument("--catalog", action="store_true")
    parser.add_argument("--download")
    parser.add_argument("--output")
    args = parser.parse_args()
    client = LanClient(args.server)
    try:
        client.pair(args.code)
        if args.catalog:
            print(json.dumps(client.catalog(), ensure_ascii=False, indent=2))
            return 0
        if args.download:
            if not args.output:
                parser.error("--output is required with --download")
            result = client.download(args.download, Path(args.output))
            print(json.dumps(result, ensure_ascii=False))
            return 0
    except LanError as exc:
        print(f"error: {exc}", file=sys.stderr)
        return 1
    parser.error("--catalog or --download is required")
    return 2


if __name__ == "__main__":
    sys.exit(main())
