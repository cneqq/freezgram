# Freezgram API

The Android client calls https://gift.cneqq.com/freezgram/api/. Nginx serves badges.json directly and proxies only activity reports to Python at 127.0.0.1:8091. Activity has per-IP and global rate limits plus a concurrency limit. The public badge list can be cached for 60 seconds and requires no device attestation. The systemd service runs under a dedicated dynamic user.

- To grant or revoke badges, edit /etc/freezgram-api/badges.json on the VPS. Use {"users":[123],"channels":[456]} with positive numeric Telegram IDs (omit the -100 prefix for channels). Validate the JSON before replacing the file atomically. No service restart or APK update is needed. The app keeps the last valid list and checks for updates on foreground entry.
- To view unique active accounts, run /usr/bin/python3 /opt/freezgram-api/api.py stats on the VPS. The rolling windows are 24 hours and 30 days. Usage statistics are enabled by default. Accounts are excluded from future reports when the user turns statistics off in the app. Reports are deduplicated using a server-side HMAC; the raw ID is not persisted by this API. The server prunes inactive records hourly. Counts are approximate because reports are not authenticated by Telegram.
- The service creates its state and HMAC key in the systemd state directory. Preserve that directory when updating the service; replacing the key breaks deduplication across the change.

## Public JSON: `https://freezgram.cneqq.com/stats/`

No login, bot or APK update is required. `GET /stats/` returns exactly two integer
counts: `1d` is the number of distinct reporting accounts in the past 24 hours,
and `30d` in the past 30 days. These are rolling, approximate counts, not a list
of people or a count of installs. The route takes no query parameters. `HEAD`
returns the same headers without a body. An unavailable database must not be
treated as zero active accounts.

**Deploy on the VPS** from this repository's `server/freezgram/` directory.
These snippets assume the HTTPS vhost's nginx and `freezgram-api.service` share
the same loopback interface. If they run on different hosts or in separate
containers, do not expose port 8091 publicly; arrange a private connection first.

1. Back up the deployed `/opt/freezgram-api/api.py` and the affected nginx
   configuration. Install the updated `api.py` over the existing file and
   restart `freezgram-api.service`. Do **not** replace the state directory, SQLite
   DB or HMAC key. Check that `curl -fsS http://127.0.0.1:8091/stats/` returns
   the two counts before changing nginx. If it fails, stop and check the service.
2. Install the snippets under `/etc/nginx/snippets/` (create the directory if needed).
   Include `nginx-public-stats-zone.conf` **once** inside nginx's `http {}` block:
   `include /etc/nginx/snippets/nginx-public-stats-zone.conf;`.
   Include `nginx-public-stats-location.conf` **only** inside the existing HTTPS
   `server {}` for `freezgram.cneqq.com`:
   `include /etc/nginx/snippets/nginx-public-stats-location.conf;`.
   Leave the landing page and the `gift.cneqq.com` activity/badges config as-is.
   Only the exact path is proxied, with independent rate limits; do not proxy a prefix.
3. Run `nginx -t && systemctl reload nginx`. From outside the VPS, perform this
   read-only check (no auth, cookies, or activity reports). It checks the public
   URL, HTTP status, content type and complete JSON shape without printing
   account data:

   ```sh
   python3 - <<'PY'
   import json
   from urllib.request import urlopen
   url = 'https://freezgram.cneqq.com/stats/'
   with urlopen(url, timeout=10) as r:
       assert r.status == 200 and r.geturl() == url
       assert r.headers.get_content_type() == 'application/json'
       data = json.load(r)
   assert type(data) is dict and set(data) == {'1d', '30d'}
   assert all(type(v) is int for v in data.values()) and 0 <= data['1d'] <= data['30d']
   print('Public stats OK')
   PY
   ```

**Rollback:** remove the two new include lines, run `nginx -t && systemctl reload nginx`,
then restore the prior `api.py` and restart the service if necessary. Leave the
existing API configuration and state in place.

## Optional private Telegram `/stats` bot

Run `stats_bot.py` separately from the API, under an unprivileged user in a dedicated `freezgram-stats` group. It accepts exactly `/stats` in a private chat, only when both the chat ID and the sender's ID equal `FREEZGRAM_STATS_ADMIN_ID`. It replies with two approximate counts and does not read the database or HMAC key, expose an HTTP endpoint, or change which data the app reports.

Set `FREEZGRAM_STATS_ADMIN_ID` to the authorized Telegram user ID and `FREEZGRAM_STATS_BOT_TOKEN` in the service's environment, e.g. from a root-owned, mode-0600 systemd environment file. Use a **dedicated** bot token; never reuse an existing polling bot's token, enable a webhook on this token, or commit the token. Run only one instance. The owner must open the bot in Telegram before sending `/stats`.

Create a root-owned aggregate directory once: `install -d -o root -g freezgram-stats -m 0750 /var/cache/freezgram-stats`. Run the following as root (first manually, then from a root-owned timer every five minutes). The unprivileged bot user needs read access to these two numbers only. Do not grant the bot access to `/var/lib/freezgram-api` or run it as root.

```sh
set -eu
dir=/var/cache/freezgram-stats
tmp=$(mktemp "$dir/.counts.XXXXXXXX")
trap 'rm -f -- "$tmp"' EXIT
/usr/bin/python3 /opt/freezgram-api/api.py stats > "$tmp"
chgrp freezgram-stats "$tmp"
chmod 0640 "$tmp"
mv -f -- "$tmp" "$dir/counts.json"
```

Deploy the updated `api.py` before using the snapshot command: its `stats` subcommand opens the existing database read-only. If the file is absent, invalid or more than 15 minutes old, the bot reports that fresh stats are unavailable.
