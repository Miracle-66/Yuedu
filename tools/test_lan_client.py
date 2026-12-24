import json
import tempfile
import threading
import unittest
from pathlib import Path

from edition_builder import content_hash_v1, sha256_hex, utf16_len
from lan_client import LanClient, LanError
from lan_server import SharedBook, create_server


class LanClientTest(unittest.TestCase):
    RAW = "甲𠀀广告行乙\n第二行"

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.root = Path(self.tmp.name)
        self.source = self.root / "source.txt"
        self.raw_bytes = self.RAW.encode("utf-8")
        self.source.write_bytes(self.raw_bytes)
        self.book = SharedBook("t-1", "测试书.txt", self.source, "utf-8")
        self.server = create_server([self.book], "123456", "127.0.0.1", 0)
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()
        self.base_url = f"http://127.0.0.1:{self.server.server_port}"

    def tearDown(self) -> None:
        self.server.shutdown()
        self.server.server_close()
        self.thread.join(timeout=5)
        self.tmp.cleanup()

    def test_pair_catalog_and_full_download(self):
        client = LanClient(self.base_url)
        token = client.pair("123456")
        self.assertTrue(token)
        catalog = client.catalog()
        manifest = catalog["books"][0]
        self.assertEqual(manifest["transferId"], "t-1")
        self.assertEqual(manifest["fileHash"], sha256_hex(self.raw_bytes))
        self.assertEqual(manifest["contentHash"], content_hash_v1(self.RAW))
        self.assertEqual(manifest["totalUnits"], utf16_len(self.RAW))
        dest = self.root / "downloads" / "book.txt"
        result = client.download("t-1", dest, manifest)
        self.assertEqual(result["mode"], "full")
        self.assertEqual(dest.read_bytes(), self.raw_bytes)
        self.assertFalse(dest.with_name(dest.name + ".part").exists())

    def test_resume_from_partial_and_verify(self):
        client = LanClient(self.base_url)
        client.pair("123456")
        catalog = client.catalog()
        manifest = catalog["books"][0]
        dest = self.root / "book.txt"
        part = dest.with_name(dest.name + ".part")
        part.write_bytes(self.raw_bytes[:5])
        result = client.download("t-1", dest, manifest)
        self.assertEqual(result["mode"], "resumed")
        self.assertEqual(client.last_transfer_mode, "resumed")
        self.assertEqual(dest.read_bytes(), self.raw_bytes)

        # Already-complete part is verified without downloading again.
        dest.unlink()
        part.write_bytes(self.raw_bytes)
        result = client.download("t-1", dest, manifest)
        self.assertEqual(result["mode"], "verified")
        self.assertEqual(dest.read_bytes(), self.raw_bytes)

    def test_rejects_bad_manifest_and_auth(self):
        client = LanClient(self.base_url)
        with self.assertRaises(LanError):
            client.pair("wrong")
        client.pair("123456")
        with self.assertRaises(LanError):
            client.download("missing", self.root / "x.txt")
        catalog = client.catalog()
        manifest = dict(catalog["books"][0])
        manifest["contentHash"] = "0" * 64
        dest = self.root / "bad.txt"
        with self.assertRaises(LanError):
            client.download("t-1", dest, manifest)
        self.assertFalse(dest.exists())
        self.assertFalse(dest.with_name(dest.name + ".part").exists())

        manifest = dict(catalog["books"][0])
        manifest["fileHash"] = "0" * 64
        with self.assertRaises(LanError):
            client.download("t-1", dest, manifest)
        self.assertFalse(dest.exists())


if __name__ == "__main__":
    unittest.main()
