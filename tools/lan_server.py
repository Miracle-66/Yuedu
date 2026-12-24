#!/usr/bin/env python3
"""Minimal LAN book transfer server for Yuedu (stdlib only)."""

from __future__ import annotations

import argparse
import hmac
import json
import secrets
import sys
import threading
import time
import uuid
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, quote, urlparse

from edition_builder import content_hash_v1, sha256_hex, strict_decode, utf16_len

MAX_PAIR_BODY = 1024


def utc_from_epoch(epoch: float) -> str:
    return datetime.fromtimestamp(epoch, timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


class SharedBook:
    def __init__(
        self,
        transfer_id: str,
        name: str,
        path: Path,
        encoding: str = "utf-8",
    ) -> None:
        self.transfer_id = transfer_id
        self.name = name
        self.path = path
        self.encoding = encoding
        raw_bytes = path.read_bytes()
        raw = strict_decode(raw_bytes, encoding)
        if raw is None:
            raise ValueError(f"strict decode failed: {path.name}")
        self.size = len(raw_bytes)
        self.file_hash = sha256_hex(raw_bytes)
        self.content_hash = content_hash_v1(raw)
        self.total_units = utf16_len(raw)
        self.book_uuid = str(uuid.uuid4())

    def manifest(self) -> dict:
        return {
            "transferId": self.transfer_id,
            "bookUuid": self.book_uuid,
            "name": self.name,
            "size": self.size,
            "fileHash": self.file_hash,
            "contentHash": self.content_hash,
            "encoding": self.encoding,
            "normalizeVersion": 1,
            "totalUnits": self.total_units,
        }


class LanService:
    def __init__(
        self,
        books: list[SharedBook],
        pair_code: str,
        pair_ttl: float = 600.0,
        token_ttl: float = 3600.0,
    ) -> None:
        if not books:
            raise ValueError("at least one shared book is required")
        if not pair_code:
            raise ValueError("pair code is required")
        self.books = {book.transfer_id: book for book in books}
        self.pair_code = pair_code
        self.pair_ttl = pair_ttl
        self.token_ttl = token_ttl
        self.pair_expires = time.monotonic() + pair_ttl
        self.pair_code_used = False
        self.tokens: dict[str, float] = {}
        self.catalog_version = 1
        self._lock = threading.Lock()

    def pair(self, code: object) -> dict | None:
        with self._lock:
            now = time.monotonic()
            if (
                not isinstance(code, str)
                or self.pair_code_used
                or now > self.pair_expires
                or not hmac.compare_digest(code, self.pair_code)
            ):
                return None
            self.pair_code_used = True
            token = secrets.token_urlsafe(32)
            expires = time.time() + self.token_ttl
            self.tokens[token] = expires
            return {"token": token, "expiresAt": utc_from_epoch(expires)}

    def valid_token(self, token: str | None) -> bool:
        if not token:
            return False
        with self._lock:
            expires = self.tokens.get(token)
            if expires is None:
                return False
            if time.time() > expires:
                self.tokens.pop(token, None)
                return False
            return True

    def catalog(self, since: int | None) -> dict:
        with self._lock:
            version = self.catalog_version
        books = (
            []
            if since is not None and since == version
            else [book.manifest() for book in self.books.values()]
        )
        return {
            "version": version,
            "books": books,
            "removed": [],
        }

    def get_book(self, transfer_id: str) -> SharedBook | None:
        with self._lock:
            return self.books.get(transfer_id)


class LanHandler(BaseHTTPRequestHandler):
    server_version = "YueduLAN/1"

    def log_message(self, format: str, *args: object) -> None:
        return

    def _send_json(self, status: int, payload: dict) -> None:
        body = json.dumps(payload, ensure_ascii=False, separators=(",", ":")).encode(
            "utf-8"
        )
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _auth(self) -> bool:
        value = self.headers.get("Authorization", "")
        if not value.startswith("Bearer "):
            return False
        token = value[7:].strip()
        if not token or not self.server.lan.valid_token(token):
            return False
        return True

    def do_POST(self) -> None:  # noqa: N802
        parsed = urlparse(self.path)
        if parsed.path != "/lan/pair":
            self._send_json(404, {"code": "NOT_FOUND"})
            return
        try:
            length = int(self.headers.get("Content-Length", ""))
        except ValueError:
            self._send_json(400, {"code": "INVALID_REQUEST"})
            return
        if length < 0 or length > MAX_PAIR_BODY:
            self._send_json(413, {"code": "REQUEST_TOO_LARGE"})
            return
        raw = self.rfile.read(length)
        try:
            body = json.loads(raw.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError):
            self._send_json(400, {"code": "INVALID_REQUEST"})
            return
        if not isinstance(body, dict):
            self._send_json(400, {"code": "INVALID_REQUEST"})
            return
        result = self.server.lan.pair(body.get("code"))
        if result is None:
            self._send_json(401, {"code": "PAIRING_FAILED"})
            return
        self._send_json(200, result)

    def do_GET(self) -> None:  # noqa: N802
        parsed = urlparse(self.path)
        if not self._auth():
            self._send_json(401, {"code": "UNAUTHORIZED"})
            return
        if parsed.path == "/lan/catalog":
            since_values = parse_qs(parsed.query).get("since")
            since = None
            if since_values:
                try:
                    since = int(since_values[0])
                except ValueError:
                    self._send_json(400, {"code": "INVALID_REQUEST"})
                    return
            self._send_json(200, self.server.lan.catalog(since))
            return
        if parsed.path.startswith("/lan/books/"):
            transfer_id = parsed.path[len("/lan/books/") :]
            if "/" in transfer_id or not transfer_id:
                self._send_json(404, {"code": "NOT_FOUND"})
                return
            book = self.server.lan.get_book(transfer_id)
            if book is None:
                self._send_json(404, {"code": "NOT_FOUND"})
                return
            self._serve_book(book)
            return
        self._send_json(404, {"code": "NOT_FOUND"})

    def _serve_book(self, book: SharedBook) -> None:
        try:
            if book.path.stat().st_size != book.size:
                self._send_json(409, {"code": "FILE_CHANGED"})
                return
        except OSError:
            self._send_json(404, {"code": "NOT_FOUND"})
            return
        etag = f'"{book.file_hash}"'
        range_header = self.headers.get("Range")
        if_range = self.headers.get("If-Range")
        if range_header and if_range and if_range.strip() != etag:
            range_header = None
        start = 0
        end = book.size - 1
        status = 200
        if range_header:
            parsed_range = parse_range(range_header, book.size)
            if parsed_range is None:
                self.send_response(416)
                self.send_header("Content-Range", f"bytes */{book.size}")
                self.send_header("Content-Length", "0")
                self.send_header("ETag", etag)
                self.end_headers()
                return
            start, end = parsed_range
            status = 206
        length = end - start + 1
        self.send_response(status)
        self.send_header("Content-Type", "application/octet-stream")
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("ETag", etag)
        self.send_header("Cache-Control", "no-store")
        self.send_header("X-Content-Type-Options", "nosniff")
        self.send_header(
            "Content-Disposition",
            f"attachment; filename*=UTF-8''{quote(book.name)}",
        )
        if status == 206:
            self.send_header("Content-Range", f"bytes {start}-{end}/{book.size}")
        self.send_header("Content-Length", str(length))
        self.end_headers()
        with book.path.open("rb") as handle:
            handle.seek(start)
            remaining = length
            while remaining > 0:
                chunk = handle.read(min(65536, remaining))
                if not chunk:
                    break
                self.wfile.write(chunk)
                remaining -= len(chunk)


def parse_range(header: str, size: int) -> tuple[int, int] | None:
    if size <= 0 or not header.startswith("bytes="):
        return None
    value = header[6:].strip()
    if "," in value or "-" not in value:
        return None
    start_text, end_text = value.split("-", 1)
    try:
        if start_text == "":
            if not end_text:
                return None
            suffix = int(end_text)
            if suffix <= 0:
                return None
            start = max(0, size - suffix)
            end = size - 1
        else:
            start = int(start_text)
            end = int(end_text) if end_text else size - 1
    except ValueError:
        return None
    if start < 0 or start >= size or end < start:
        return None
    end = min(end, size - 1)
    return start, end


def create_server(
    books: list[SharedBook],
    pair_code: str,
    host: str = "127.0.0.1",
    port: int = 0,
    pair_ttl: float = 600.0,
    token_ttl: float = 3600.0,
) -> ThreadingHTTPServer:
    service = LanService(books, pair_code, pair_ttl, token_ttl)
    server = ThreadingHTTPServer((host, port), LanHandler)
    server.daemon_threads = True
    server.lan = service
    return server


def parse_file_args(values: list[str], encoding: str = "utf-8") -> list[SharedBook]:
    books: list[SharedBook] = []
    for index, item in enumerate(values, start=1):
        if "=" not in item:
            raise ValueError("--file must be NAME=PATH")
        name, path_text = item.split("=", 1)
        path = Path(path_text)
        if not path.is_file():
            raise ValueError(f"file not found: {path}")
        transfer_id = f"t{index}-{secrets.token_hex(4)}"
        books.append(
            SharedBook(
                transfer_id,
                name.strip() or path.name,
                path,
                encoding,
            )
        )
    return books


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--file", action="append", required=True, help="NAME=PATH")
    parser.add_argument("--encoding", default="utf-8")
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8790)
    parser.add_argument("--pair-code")
    parser.add_argument("--pair-ttl", type=float, default=600.0)
    parser.add_argument("--token-ttl", type=float, default=3600.0)
    args = parser.parse_args()
    try:
        books = parse_file_args(args.file, args.encoding)
        pair_code = args.pair_code or f"{secrets.randbelow(900000) + 100000}"
        server = create_server(
            books,
            pair_code,
            args.host,
            args.port,
            args.pair_ttl,
            args.token_ttl,
        )
    except (OSError, ValueError) as exc:
        parser.error(str(exc))
    print(
        f"lan server http://{args.host}:{server.server_port} pair-code={pair_code}",
        flush=True,
    )
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
