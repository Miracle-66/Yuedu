#!/usr/bin/env python3
"""Minimal Yuedu TXT progress service (stdlib only)."""

from __future__ import annotations

import argparse
import json
import os
import re
import sqlite3
import sys
import threading
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlparse

MAX_BODY = 4096
MAX_SAFE_INT = 2**53 - 1
BOOK_ID_RE = re.compile(r"^[0-9a-f]{64}$")
PATH_RE = re.compile(r"^/v1/txt/([0-9]+)/([0-9a-f]{64})$")


def utc_now() -> str:
    return datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def is_safe_int(value: object) -> bool:
    return (
        isinstance(value, int)
        and not isinstance(value, bool)
        and 0 <= value <= MAX_SAFE_INT
    )


def to_record(row: sqlite3.Row | None) -> dict | None:
    if row is None:
        return None
    return {
        "offset": row["offset_units"],
        "totalLength": row["total_units"],
        "revision": row["revision"],
        "deviceId": row["device_id"],
        "mutationId": row["mutation_id"],
        "updatedAt": row["updated_at"],
    }


class ProgressStore:
    def __init__(self, path: str | Path) -> None:
        self.path = str(path)
        self._local = threading.local()
        self._connections: list[sqlite3.Connection] = []
        self._connect_lock = threading.Lock()
        self._initialize()

    def _connect(self) -> sqlite3.Connection:
        conn = getattr(self._local, "conn", None)
        if conn is None:
            conn = sqlite3.connect(
                self.path,
                timeout=15,
                isolation_level=None,
                check_same_thread=False,
            )
            conn.row_factory = sqlite3.Row
            conn.execute("PRAGMA busy_timeout=5000")
            conn.execute("PRAGMA journal_mode=WAL")
            conn.execute("PRAGMA synchronous=NORMAL")
            self._local.conn = conn
            with self._connect_lock:
                self._connections.append(conn)
        return conn

    def close(self) -> None:
        with self._connect_lock:
            for conn in self._connections:
                try:
                    conn.close()
                except sqlite3.Error:
                    pass
            self._connections.clear()
        self._local = threading.local()

    def _initialize(self) -> None:
        conn = sqlite3.connect(self.path)
        conn.execute("PRAGMA journal_mode=WAL")
        conn.execute(
            """
            CREATE TABLE IF NOT EXISTS progress (
                norm_version INTEGER NOT NULL,
                book_id TEXT NOT NULL,
                offset_units INTEGER NOT NULL CHECK (offset_units >= 0),
                total_units INTEGER NOT NULL CHECK (total_units > 0),
                revision INTEGER NOT NULL CHECK (revision >= 1),
                device_id TEXT NOT NULL,
                mutation_id TEXT NOT NULL,
                updated_at TEXT NOT NULL,
                PRIMARY KEY (norm_version, book_id),
                CHECK (offset_units <= total_units)
            )
            """
        )
        conn.commit()
        conn.close()

    def get(self, norm_version: int, book_id: str) -> dict | None:
        row = self._connect().execute(
            "SELECT * FROM progress WHERE norm_version = ? AND book_id = ?",
            (norm_version, book_id),
        ).fetchone()
        return to_record(row)

    def put(
        self,
        norm_version: int,
        book_id: str,
        device_id: str,
        offset: int,
        total_length: int,
        base_revision: int,
        mutation_id: str,
    ) -> tuple[str, dict | None]:
        conn = self._connect()
        conn.execute("BEGIN IMMEDIATE")
        try:
            row = conn.execute(
                "SELECT * FROM progress WHERE norm_version = ? AND book_id = ?",
                (norm_version, book_id),
            ).fetchone()
            if row is None:
                if base_revision != 0:
                    conn.execute("ROLLBACK")
                    return "conflict", None
                now = utc_now()
                try:
                    conn.execute(
                        """
                        INSERT INTO progress
                            (norm_version, book_id, offset_units, total_units,
                             revision, device_id, mutation_id, updated_at)
                        VALUES (?, ?, ?, ?, 1, ?, ?, ?)
                        """,
                        (
                            norm_version,
                            book_id,
                            offset,
                            total_length,
                            device_id,
                            mutation_id,
                            now,
                        ),
                    )
                except sqlite3.IntegrityError:
                    conn.execute("ROLLBACK")
                    return "conflict", self.get(norm_version, book_id)
                conn.execute("COMMIT")
                return "created", {
                    "offset": offset,
                    "totalLength": total_length,
                    "revision": 1,
                    "deviceId": device_id,
                    "mutationId": mutation_id,
                    "updatedAt": now,
                }

            if (
                row["device_id"] == device_id
                and row["mutation_id"] == mutation_id
                and row["offset_units"] == offset
                and row["total_units"] == total_length
                and row["revision"] == base_revision + 1
            ):
                conn.execute("COMMIT")
                return "ok", to_record(row)

            if (
                row["device_id"] == device_id
                and row["mutation_id"] == mutation_id
            ):
                conn.execute("COMMIT")
                return "conflict", to_record(row)

            if row["total_units"] != total_length:
                conn.execute("COMMIT")
                return "length_mismatch", to_record(row)

            if row["revision"] != base_revision:
                conn.execute("COMMIT")
                return "conflict", to_record(row)

            now = utc_now()
            cur = conn.execute(
                """
                UPDATE progress
                SET offset_units = ?, revision = revision + 1,
                    device_id = ?, mutation_id = ?, updated_at = ?
                WHERE norm_version = ? AND book_id = ?
                  AND revision = ? AND total_units = ?
                """,
                (
                    offset,
                    device_id,
                    mutation_id,
                    now,
                    norm_version,
                    book_id,
                    base_revision,
                    total_length,
                ),
            )
            if cur.rowcount != 1:
                current = conn.execute(
                    "SELECT * FROM progress WHERE norm_version = ? AND book_id = ?",
                    (norm_version, book_id),
                ).fetchone()
                conn.execute("COMMIT")
                return "conflict", to_record(current)
            record = {
                "offset": offset,
                "totalLength": total_length,
                "revision": base_revision + 1,
                "deviceId": device_id,
                "mutationId": mutation_id,
                "updatedAt": now,
            }
            conn.execute("COMMIT")
            return "updated", record
        except Exception:
            conn.execute("ROLLBACK")
            raise


class ProgressHandler(BaseHTTPRequestHandler):
    server_version = "YueduProgress/1"

    def log_message(self, format: str, *args: object) -> None:
        return

    def _send(self, status: int, payload: dict) -> None:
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

    def _auth(self) -> str | None:
        value = self.headers.get("Authorization", "")
        if not value.startswith("Bearer "):
            return None
        token = value[7:].strip()
        return self.server.devices.get(token)

    def _path_target(self) -> tuple[int, str] | None | str:
        parsed = urlparse(self.path)
        matched = PATH_RE.match(parsed.path)
        if not matched:
            return None
        version = int(matched.group(1))
        if version != 1:
            return "unsupported_version"
        return version, matched.group(2)

    def do_GET(self) -> None:  # noqa: N802
        target = self._path_target()
        if target is None:
            self._send(404, {"code": "NOT_FOUND"})
            return
        if target == "unsupported_version":
            self._send(400, {"code": "INVALID_REQUEST"})
            return
        device = self._auth()
        if device is None:
            self._send(401, {"code": "UNAUTHORIZED"})
            return
        version, book_id = target
        record = self.server.store.get(version, book_id)
        if record is None:
            self._send(404, {"code": "NO_PROGRESS"})
            return
        self._send(200, record)

    def do_PUT(self) -> None:  # noqa: N802
        target = self._path_target()
        if target is None:
            self._send(404, {"code": "NOT_FOUND"})
            return
        if target == "unsupported_version":
            self._send(400, {"code": "INVALID_REQUEST"})
            return
        device = self._auth()
        if device is None:
            self._send(401, {"code": "UNAUTHORIZED"})
            return
        try:
            length = int(self.headers.get("Content-Length", ""))
        except ValueError:
            self._send(400, {"code": "INVALID_REQUEST"})
            return
        if length < 0 or length > MAX_BODY:
            self._send(413, {"code": "REQUEST_TOO_LARGE"})
            return
        raw = self.rfile.read(length)
        try:
            body = json.loads(raw.decode("utf-8"))
        except (UnicodeDecodeError, json.JSONDecodeError):
            self._send(400, {"code": "INVALID_REQUEST"})
            return
        if not isinstance(body, dict):
            self._send(400, {"code": "INVALID_REQUEST"})
            return
        required = ("baseRevision", "offset", "totalLength", "mutationId")
        if any(key not in body for key in required):
            self._send(400, {"code": "INVALID_REQUEST"})
            return
        base_revision = body["baseRevision"]
        offset = body["offset"]
        total_length = body["totalLength"]
        mutation_id = body["mutationId"]
        if (
            not is_safe_int(base_revision)
            or not is_safe_int(offset)
            or not is_safe_int(total_length)
            or total_length == 0
            or offset > total_length
            or not isinstance(mutation_id, str)
            or not 0 < len(mutation_id) <= 128
        ):
            self._send(400, {"code": "INVALID_REQUEST"})
            return
        version, book_id = target
        result, record = self.server.store.put(
            version,
            book_id,
            device,
            offset,
            total_length,
            base_revision,
            mutation_id,
        )
        if result in ("created", "updated", "ok"):
            self._send(201 if result == "created" else 200, record or {})
        elif result == "length_mismatch":
            self._send(
                422,
                {"code": "LENGTH_MISMATCH", "current": record},
            )
        else:
            self._send(409, {"code": "CONFLICT", "current": record})

    def _method_not_allowed(self) -> None:
        self._send(405, {"code": "METHOD_NOT_ALLOWED"})

    do_POST = _method_not_allowed
    do_DELETE = _method_not_allowed
    do_PATCH = _method_not_allowed


def create_server(
    db_path: str | Path,
    devices: dict[str, str],
    host: str = "127.0.0.1",
    port: int = 8787,
) -> ThreadingHTTPServer:
    store = ProgressStore(db_path)
    server = ThreadingHTTPServer((host, port), ProgressHandler)
    server.daemon_threads = True
    server.store = store
    server.devices = dict(devices)
    return server


def parse_tokens(values: list[str]) -> dict[str, str]:
    result: dict[str, str] = {}
    for item in values:
        if "=" not in item:
            raise ValueError("token must be device=token")
        device, token = item.split("=", 1)
        if not device.strip() or not token.strip():
            raise ValueError("token must be device=token")
        result[token.strip()] = device.strip()
    return result


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--db", default="sync-progress.db")
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8787)
    parser.add_argument(
        "--token",
        action="append",
        default=[],
        help="deviceId=token; may be repeated",
    )
    args = parser.parse_args()
    token_items = list(args.token)
    env_tokens = os.environ.get("YUEDU_DEVICE_TOKENS", "")
    if env_tokens and not token_items:
        token_items = [item for item in env_tokens.split(",") if item.strip()]
    try:
        devices = parse_tokens(token_items)
    except ValueError as exc:
        parser.error(str(exc))
    if not devices:
        parser.error("at least one --token or YUEDU_DEVICE_TOKENS is required")
    server = create_server(args.db, devices, args.host, args.port)
    print(f"listening on http://{args.host}:{server.server_port}", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()
    return 0


if __name__ == "__main__":
    sys.exit(main())
