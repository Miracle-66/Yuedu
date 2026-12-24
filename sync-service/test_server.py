import http.client
import json
import tempfile
import threading
import unittest
from pathlib import Path

from server import create_server


class ProgressServiceTest(unittest.TestCase):
    book_id = "a" * 64

    def setUp(self) -> None:
        self.tmp = tempfile.TemporaryDirectory()
        self.db_path = Path(self.tmp.name) / "progress.db"
        self.server = create_server(
            self.db_path,
            {"win-token": "win", "phone-token": "phone"},
            "127.0.0.1",
            0,
        )
        self.thread = threading.Thread(
            target=self.server.serve_forever, daemon=True
        )
        self.thread.start()
        self.port = self.server.server_port

    def tearDown(self) -> None:
        self.server.shutdown()
        self.server.server_close()
        self.server.store.close()
        self.thread.join(timeout=5)
        self.tmp.cleanup()

    def request(self, method, path, body=None, token="win-token"):
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=5)
        headers = {}
        payload = None
        if token is not None:
            headers["Authorization"] = f"Bearer {token}"
        if body is not None:
            payload = json.dumps(body).encode("utf-8")
            headers["Content-Type"] = "application/json"
        conn.request(method, path, body=payload, headers=headers)
        response = conn.getresponse()
        data = json.loads(response.read().decode("utf-8"))
        status = response.status
        conn.close()
        return status, data

    def put(self, **overrides):
        body = {
            "baseRevision": 0,
            "offset": 100,
            "totalLength": 1000,
            "mutationId": "m-1",
        }
        body.update(overrides)
        return self.request("PUT", f"/v1/txt/1/{self.book_id}", body)

    def test_auth_and_empty_get(self):
        status, _ = self.request("GET", f"/v1/txt/1/{self.book_id}", token=None)
        self.assertEqual(status, 401)
        status, data = self.request("GET", f"/v1/txt/1/{self.book_id}")
        self.assertEqual(status, 404)
        self.assertEqual(data["code"], "NO_PROGRESS")

    def test_create_update_and_conflict(self):
        status, created = self.put()
        self.assertEqual(status, 201)
        self.assertEqual(created["revision"], 1)
        status, data = self.request("GET", f"/v1/txt/1/{self.book_id}")
        self.assertEqual(status, 200)
        self.assertEqual(data, created)

        status, updated = self.put(
            baseRevision=1, offset=200, mutationId="m-2"
        )
        self.assertEqual(status, 200)
        self.assertEqual(updated["revision"], 2)
        self.assertEqual(updated["offset"], 200)

        status, conflict = self.put(
            baseRevision=1, offset=300, mutationId="m-3", token="phone-token"
        )
        self.assertEqual(status, 409)
        self.assertEqual(conflict["code"], "CONFLICT")
        self.assertEqual(conflict["current"]["revision"], 2)
        self.assertEqual(conflict["current"]["offset"], 200)

    def test_idempotent_retry_and_mutation_reuse(self):
        status, created = self.put()
        self.assertEqual(status, 201)
        status, retry = self.put()
        self.assertEqual(status, 200)
        self.assertEqual(retry, created)

        status, reused = self.put(baseRevision=0, offset=101, mutationId="m-1")
        self.assertEqual(status, 409)
        self.assertEqual(reused["code"], "CONFLICT")

        status, updated = self.put(
            baseRevision=1, offset=200, mutationId="m-2"
        )
        self.assertEqual(status, 200)
        status, retry = self.put(
            baseRevision=1, offset=200, mutationId="m-2"
        )
        self.assertEqual(status, 200)
        self.assertEqual(retry["revision"], 2)

    def test_length_mismatch_and_validation(self):
        self.put()
        status, data = self.put(
            baseRevision=1, offset=200, totalLength=999, mutationId="m-2"
        )
        self.assertEqual(status, 422)
        self.assertEqual(data["code"], "LENGTH_MISMATCH")
        self.assertEqual(data["current"]["revision"], 1)

        for body in (
            {"baseRevision": 1},
            {"baseRevision": -1, "offset": 0, "totalLength": 10, "mutationId": "x"},
            {"baseRevision": 0, "offset": 11, "totalLength": 10, "mutationId": "x"},
            {"baseRevision": 0, "offset": 0, "totalLength": 0, "mutationId": "x"},
            {"baseRevision": 0, "offset": 0, "totalLength": 10, "mutationId": ""},
            {"baseRevision": 0.5, "offset": 0, "totalLength": 10, "mutationId": "x"},
        ):
            status, data = self.request(
                "PUT", f"/v1/txt/1/{self.book_id}", body
            )
            self.assertEqual(status, 400, body)
            self.assertEqual(data["code"], "INVALID_REQUEST")

    def test_invalid_routes(self):
        status, _ = self.request("GET", f"/v1/txt/2/{self.book_id}")
        self.assertEqual(status, 400)
        status, _ = self.request("GET", f"/v1/txt/1/{'A' * 64}")
        self.assertEqual(status, 404)
        status, _ = self.request("POST", f"/v1/txt/1/{self.book_id}", {})
        self.assertEqual(status, 405)

    def test_concurrent_creation_only_one_wins(self):
        barrier = threading.Barrier(2)
        results = []

        def worker(token, mutation):
            barrier.wait()
            status, data = self.put(token=token, mutationId=mutation)
            results.append((status, data))

        t1 = threading.Thread(
            target=worker, args=("win-token", "m-win")
        )
        t2 = threading.Thread(
            target=worker, args=("phone-token", "m-phone")
        )
        t1.start()
        t2.start()
        t1.join(timeout=5)
        t2.join(timeout=5)
        self.assertEqual(sorted(status for status, _ in results), [201, 409])


if __name__ == "__main__":
    unittest.main()
