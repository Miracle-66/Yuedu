import http.client
import json
import tempfile
import threading
import unittest
from pathlib import Path

from edition_builder import content_hash_v1, sha256_hex, utf16_len
from lan_server import SharedBook, create_server, parse_range


class LanServerTest(unittest.TestCase):
    RAW = "甲𠀀广告行乙\n第二行"

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        path = Path(self.tmp.name) / "book.txt"
        self.raw_bytes = self.RAW.encode("utf-8")
        path.write_bytes(self.raw_bytes)
        self.book = SharedBook("t-1", "测试书.txt", path, "utf-8")
        self.server = create_server([self.book], "123456", "127.0.0.1", 0)
        self.thread = threading.Thread(
            target=self.server.serve_forever, daemon=True
        )
        self.thread.start()
        self.port = self.server.server_port

    def tearDown(self) -> None:
        self.server.shutdown()
        self.server.server_close()
        self.thread.join(timeout=5)
        self.tmp.cleanup()

    def request(self, method, path, body=None, token=None, headers=None):
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=5)
        req_headers = dict(headers or {})
        if token:
            req_headers["Authorization"] = f"Bearer {token}"
        payload = None
        if body is not None:
            payload = json.dumps(body).encode("utf-8")
            req_headers["Content-Type"] = "application/json"
        conn.request(method, path, body=payload, headers=req_headers)
        response = conn.getresponse()
        data = response.read()
        status = response.status
        response_headers = dict(response.getheaders())
        conn.close()
        return status, response_headers, data

    def pair(self):
        status, _, data = self.request(
            "POST", "/lan/pair", {"code": "123456"}
        )
        self.assertEqual(status, 200)
        return json.loads(data.decode("utf-8"))["token"]

    def test_auth_and_pairing(self):
        status, _, _ = self.request("GET", "/lan/catalog")
        self.assertEqual(status, 401)
        status, _, _ = self.request(
            "POST", "/lan/pair", {"code": "bad"}
        )
        self.assertEqual(status, 401)
        token = self.pair()
        status, _, _ = self.request("GET", "/lan/catalog", token=token)
        self.assertEqual(status, 200)
        status, _, _ = self.request(
            "POST", "/lan/pair", {"code": "123456"}
        )
        self.assertEqual(status, 401)

    def test_catalog_manifest(self):
        token = self.pair()
        status, _, data = self.request("GET", "/lan/catalog", token=token)
        self.assertEqual(status, 200)
        payload = json.loads(data.decode("utf-8"))
        self.assertEqual(payload["version"], 1)
        self.assertEqual(len(payload["books"]), 1)
        manifest = payload["books"][0]
        self.assertEqual(manifest["transferId"], "t-1")
        self.assertEqual(manifest["fileHash"], sha256_hex(self.raw_bytes))
        self.assertEqual(manifest["contentHash"], content_hash_v1(self.RAW))
        self.assertEqual(manifest["totalUnits"], utf16_len(self.RAW))
        self.assertEqual(manifest["size"], len(self.raw_bytes))
        self.assertEqual(manifest["encoding"], "utf-8")

        status, _, data = self.request(
            "GET", "/lan/catalog?since=1", token=token
        )
        self.assertEqual(status, 200)
        self.assertEqual(json.loads(data.decode("utf-8"))["books"], [])

    def test_full_and_range_download(self):
        token = self.pair()
        status, headers, data = self.request(
            "GET", "/lan/books/t-1", token=token
        )
        self.assertEqual(status, 200)
        self.assertEqual(data, self.raw_bytes)
        self.assertEqual(headers["ETag"], f'"{self.book.file_hash}"')
        self.assertEqual(headers["Content-Length"], str(len(self.raw_bytes)))

        status, headers, data = self.request(
            "GET", "/lan/books/t-1", token=token, headers={"Range": "bytes=2-5"}
        )
        self.assertEqual(status, 206)
        self.assertEqual(data, self.raw_bytes[2:6])
        self.assertEqual(
            headers["Content-Range"], f"bytes 2-5/{len(self.raw_bytes)}"
        )

        status, _, data = self.request(
            "GET",
            "/lan/books/t-1",
            token=token,
            headers={"Range": "bytes=3-"},
        )
        self.assertEqual(status, 206)
        self.assertEqual(data, self.raw_bytes[3:])

        status, headers, _ = self.request(
            "GET",
            "/lan/books/t-1",
            token=token,
            headers={"Range": "bytes=999-"},
        )
        self.assertEqual(status, 416)
        self.assertEqual(headers["Content-Range"], f"bytes */{len(self.raw_bytes)}")

    def test_if_range_and_unknown_id(self):
        token = self.pair()
        status, _, data = self.request(
            "GET",
            "/lan/books/t-1",
            token=token,
            headers={"Range": "bytes=0-1", "If-Range": '"other"'},
        )
        self.assertEqual(status, 200)
        self.assertEqual(data, self.raw_bytes)
        status, _, data = self.request(
            "GET",
            "/lan/books/t-1",
            token=token,
            headers={
                "Range": "bytes=0-1",
                "If-Range": f'"{self.book.file_hash}"',
            },
        )
        self.assertEqual(status, 206)
        self.assertEqual(data, self.raw_bytes[:2])
        status, _, _ = self.request("GET", "/lan/books/missing", token=token)
        self.assertEqual(status, 404)

    def test_parse_range(self):
        self.assertEqual(parse_range("bytes=0-4", 10), (0, 4))
        self.assertEqual(parse_range("bytes=5-", 10), (5, 9))
        self.assertEqual(parse_range("bytes=-3", 10), (7, 9))
        self.assertIsNone(parse_range("bytes=0-1,3-4", 10))
        self.assertIsNone(parse_range("bytes=10-", 10))


if __name__ == "__main__":
    unittest.main()
