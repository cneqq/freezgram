import http.client
import json
import sqlite3
import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

from server.freezgram import api


class PublicStatsTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.state = Path(directory.name)
        state = patch.object(api, "STATE", self.state)
        state.start()
        self.addCleanup(state.stop)
        self.server = api.Server(("127.0.0.1", 0), api.Api)
        self.addCleanup(self.server.server_close)

    def request(self, method="GET", path="/stats/"):
        connection = http.client.HTTPConnection(*self.server.server_address, timeout=2)
        try:
            connection.request(method, path)
            # Exercise the actual handler without running the unrelated hourly cleanup.
            self.server.handle_request()
            response = connection.getresponse()
            return response.status, response.headers, response.read()
        finally:
            connection.close()

    def test_public_json_uses_rolling_windows_without_identifiers(self):
        now = 40 * api.DAY
        with api.database() as db:
            db.executemany("INSERT INTO active VALUES (?, ?)", enumerate((
                now, now - api.DAY, now - api.DAY - 1, now - 30 * api.DAY, now - 30 * api.DAY - 1,
            ), start=876543210))
        with patch.object(api.time, "time", return_value=now):
            status, headers, body = self.request()
            head_status, head_headers, head_body = self.request("HEAD")
        self.assertEqual(status, 200)
        self.assertEqual(headers["Content-Type"], "application/json")
        self.assertEqual(json.loads(body), {"1d": 2, "30d": 4})
        self.assertNotIn(b"876543210", body)
        self.assertEqual(head_status, 200)
        self.assertEqual(head_headers["Content-Length"], str(len(body)))
        self.assertEqual(head_body, b"")

    def test_cached_reads_expire_at_sixty_seconds_and_expose_only_allowed_keys(self):
        with patch.object(api, "aggregate_counts", side_effect=[
            {"1d": 2, "30d": 4, "private": "omit me"}, {"1d": 3, "30d": 5},
        ]) as aggregate, patch.object(api.time, "monotonic") as clock:
            clock.return_value = 10
            self.assertEqual(json.loads(self.request()[2]), {"1d": 2, "30d": 4})
            clock.return_value = 69.99
            self.assertEqual(json.loads(self.request()[2]), {"1d": 2, "30d": 4})
            self.assertEqual(aggregate.call_count, 1)
            clock.return_value = 70
            self.assertEqual(json.loads(self.request()[2]), {"1d": 3, "30d": 5})
            self.assertEqual(aggregate.call_count, 2)

    def test_missing_database_does_not_create_file_or_fake_zero_counts(self):
        status, headers, body = self.request()
        self.assertEqual(status, 503)
        self.assertEqual(headers["Content-Type"], "application/json")
        self.assertEqual(json.loads(body), {"error": "stats_unavailable"})
        self.assertFalse((self.state / "activity.sqlite3").exists())

    def test_error_cache_recovers_without_exposing_internal_details(self):
        with patch.object(api, "aggregate_counts", side_effect=[
            sqlite3.OperationalError("SECRET"), {"1d": 0, "30d": 0},
        ]) as aggregate, patch.object(api.time, "monotonic") as clock:
            clock.return_value = 10
            for _ in range(2):
                status, _, body = self.request()
                self.assertEqual(status, 503)
                self.assertNotIn(b"SECRET", body)
            self.assertEqual(aggregate.call_count, 1)
            clock.return_value += api.STATS_ERROR_CACHE_SECONDS
            status, _, body = self.request()
            self.assertEqual(status, 200)
            self.assertEqual(json.loads(body), {"1d": 0, "30d": 0})

    def test_only_exact_path_exposes_stats_and_post_does_not_write(self):
        with patch.object(api, "aggregate_counts") as aggregate:
            for path in ("/stats/users", "/stats", "/stats/?id=123", "/activity"):
                self.assertEqual(self.request("GET", path)[0], 404)
            self.assertEqual(self.request("POST")[0], 404)
            aggregate.assert_not_called()
        self.assertFalse((self.state / "activity.sqlite3").exists())


if __name__ == "__main__":
    unittest.main()
