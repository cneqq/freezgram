"""Private Freezgram aggregate stats bot; requires no SQLite or HMAC key access."""

import json
import os
import re
import time
from pathlib import Path
from urllib.request import Request, urlopen

STATS_FILE = Path("/var/cache/freezgram-stats/counts.json")
MAX_AGE = 15 * 60


def eligible_chat(update, admin_id):
    message = update.get("message")
    if not isinstance(message, dict):
        return None
    sender = message.get("from")
    chat = message.get("chat")
    if not isinstance(sender, dict) or not isinstance(chat, dict):
        return None
    if (
        chat.get("type") == "private"
        and sender.get("is_bot") is False
        and type(sender.get("id")) is int
        and type(chat.get("id")) is int
        and sender["id"] == chat["id"] == admin_id
        and message.get("text") == "/stats"
    ):
        return chat["id"]
    return None


def read_counts(path, now=None):
    if now is None:
        now = time.time()
    with path.open("rb") as file:
        if not 0 <= now - os.fstat(file.fileno()).st_mtime <= MAX_AGE:
            raise ValueError("Stale snapshot")
        payload = file.read(129)
    if len(payload) > 128:
        raise ValueError("Oversized snapshot")
    counts = json.loads(payload)
    if (
        not isinstance(counts, dict)
        or set(counts) != {"1d", "30d"}
        or any(type(counts[period]) is not int for period in counts)
        or not 0 <= counts["1d"] <= counts["30d"]
    ):
        raise ValueError("Invalid snapshot")
    return counts


def handle_update(update, admin_id, path, call):
    chat_id = eligible_chat(update, admin_id)
    if chat_id is None:
        return
    try:
        counts = read_counts(path)
        text = f"Активные аккаунты Freezgram (примерно):\n24 ч: {counts['1d']}\n30 дней: {counts['30d']}"
    except (OSError, ValueError):
        text = "Свежая статистика сейчас недоступна."
    call("sendMessage", chat_id=chat_id, text=text, protect_content=True)


def telegram_call(token, method, **payload):
    request = Request(
        f"https://api.telegram.org/bot{token}/{method}",
        data=json.dumps(payload).encode(),
        headers={"Content-Type": "application/json"},
    )
    with urlopen(request, timeout=40) as response:
        data = json.load(response)
    if not isinstance(data, dict) or data.get("ok") is not True or "result" not in data:
        raise ValueError("Telegram API rejected the request")
    return data["result"]


def run(token, admin_id, path=STATS_FILE):
    def call(method, **payload):
        return telegram_call(token, method, **payload)

    offset = 0
    while True:
        try:
            for update in call("getUpdates", offset=offset, allowed_updates=["message"], timeout=25):
                handle_update(update, admin_id, path, call)
                offset = update["update_id"] + 1
        except (OSError, ValueError):
            # In particular, never log HTTP errors that can contain the bot token in the URL.
            time.sleep(5)


def main():
    token = os.environ.get("FREEZGRAM_STATS_BOT_TOKEN", "")
    admin_id = os.environ.get("FREEZGRAM_STATS_ADMIN_ID", "")
    if not re.fullmatch(r"[1-9][0-9]*:[A-Za-z0-9_-]+", token):
        raise SystemExit("Set FREEZGRAM_STATS_BOT_TOKEN to this dedicated bot's token.")
    if not re.fullmatch(r"[1-9][0-9]{0,15}", admin_id) or int(admin_id) >= 1 << 52:
        raise SystemExit("FREEZGRAM_STATS_ADMIN_ID must be a positive numeric Telegram ID.")
    run(token, int(admin_id))


if __name__ == "__main__":
    main()
