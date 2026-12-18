import os
import sqlite3
import tempfile
import time
import unittest
from pathlib import Path
from unittest.mock import Mock, patch

from server.freezgram import api, stats_bot

ADMIN = 1122334455


def update(sender=ADMIN, chat=ADMIN, kind="private", text="/stats", is_bot=False):
    return {"message": {
        "from": {"id": sender, "is_bot": is_bot},
        "chat": {"id": chat, "type": kind},
        "text": text,
    }}


class FreezgramStatsTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.directory = Path(directory.name)
        self.snapshot = self.directory / "counts.json"
        self.snapshot.write_text('{"1d":2,"30d":7}')
        self.call = Mock()

    def test_only_admin_private_stats_gets_two_counts(self):
        stats_bot.handle_update(update(), ADMIN, self.snapshot, self.call)
        self.call.assert_called_once_with(
            "sendMessage", chat_id=ADMIN, protect_content=True,
            text="Активные аккаунты Freezgram (примерно):\n24 ч: 2\n30 дней: 7",
        )

    def test_unauthorized_requests_do_not_read_snapshot_or_send(self):
        cases = [
            update(sender=123), update(chat=123), update(sender=str(ADMIN)),
            update(chat=str(ADMIN)), update(is_bot=True), update(kind="group"),
            update(kind="supergroup"), update(kind="channel"), update(text="/users"),
            update(text="/stats 123"), {},
            {"edited_message": update()["message"]}, {"message": {"chat": {"id": ADMIN}}},
        ]
        with patch.object(stats_bot, "read_counts") as read:
            for request in cases:
                with self.subTest(request=request):
                    stats_bot.handle_update(request, ADMIN, self.snapshot, self.call)
            read.assert_not_called()
            self.call.assert_not_called()

    def test_custom_admin_does_not_allow_default_admin(self):
        stats_bot.handle_update(update(), 104, self.snapshot, self.call)
        self.call.assert_not_called()
        stats_bot.handle_update(update(sender=104, chat=104), 104, self.snapshot, self.call)
        self.call.assert_called_once()
        self.assertEqual(self.call.call_args.kwargs["chat_id"], 104)

    def test_malformed_snapshot_fails_closed(self):
        for payload in [
            '{"1d":2,"30d":7,"users":[110]}', '{"1d":true,"30d":7}', '{"1d":8,"30d":7}',
            '{"1d":-1,"30d":12}', '[]', 'not json', ' ' * 129,
        ]:
            with self.subTest(payload=payload):
                self.snapshot.write_text(payload)
                stats_bot.handle_update(update(), ADMIN, self.snapshot, self.call)
                self.assertEqual(self.call.call_args.kwargs["text"], "Свежая статистика сейчас недоступна.")

    def test_stale_snapshot_fails_closed(self):
        old = time.time() - stats_bot.MAX_AGE - 1
        os.utime(self.snapshot, (old, old))
        stats_bot.handle_update(update(), ADMIN, self.snapshot, self.call)
        self.assertEqual(self.call.call_args.kwargs["text"], "Свежая статистика сейчас недоступна.")

    def test_counts_only_and_read_only_database(self):
        now = 40 * api.DAY
        database = self.directory / "activity.sqlite3"
        with patch.object(api, "STATE", self.directory), patch.object(api.time, "time", return_value=now):
            with self.assertRaises(sqlite3.OperationalError):
                api.aggregate_counts()
            self.assertFalse(database.exists())
            with api.database() as db:
                db.executemany("INSERT INTO active VALUES (?, ?)", enumerate(
                    [now, now - api.DAY, now - api.DAY - 1, now - 30 * api.DAY, now - 30 * api.DAY - 1]
                ))
            self.assertEqual(api.aggregate_counts(), {"1d": 2, "30d": 4})


if __name__ == "__main__":
    unittest.main()
