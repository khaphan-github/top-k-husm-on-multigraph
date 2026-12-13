#!/usr/bin/env python3
"""Send the report of a run (status counts + plot PNGs) to Telegram.

Settings come from benchmark/.env (or the environment, which wins):
    TELEGRAM_BOT_TOKEN=...
    TELEGRAM_CHAT_ID=...

    python3 -m benchmark.libs.orchestrator.notify --chats   # ids that have messaged the bot
"""

from __future__ import annotations

import os
import sys
from collections import Counter
from pathlib import Path

from benchmark.libs.orchestrator.store import Run

ENV_FILE = Path(__file__).resolve().parents[2] / ".env"


def settings() -> tuple[str, str]:
    """(token, chat id); empty strings when not configured."""
    values = {}
    if ENV_FILE.is_file():
        for line in ENV_FILE.read_text(encoding="utf-8").splitlines():
            key, sep, value = line.partition("=")
            if sep and not key.lstrip().startswith("#"):
                values[key.strip()] = value.strip().strip("\"'")
    values.update({k: v for k, v in os.environ.items() if k.startswith("TELEGRAM_")})
    return values.get("TELEGRAM_BOT_TOKEN", ""), values.get("TELEGRAM_CHAT_ID", "")


def send_report(run: Run, plots: Path) -> str:
    """Send if the data changed since the last successful send; never raises."""
    token, chat_id = settings()
    if not token or not chat_id:
        return "telegram not configured"
    try:
        stamp, sent = plots / ".stamp", plots / ".sent"
        digest = stamp.read_text()
        if sent.exists() and sent.read_text() == digest:
            return "already sent"

        import telebot   # optional: a missing package must not break plotting

        bot = telebot.TeleBot(token)
        counts = Counter(r["status"] for r in run.records())
        bot.send_message(chat_id, f"Benchmark {run.id}\n"
                         + ", ".join(f"{s}={n}" for s, n in sorted(counts.items())), timeout=30)
        for png in sorted(plots.rglob("*.png")):
            with png.open("rb") as fh:   # as a document: photos get downscaled
                bot.send_document(chat_id, fh, caption=png.stem, timeout=60)
        sent.write_text(digest)
        return "sent to telegram"
    except Exception as err:   # HTTP errors quote the URL, which contains the token
        return f"telegram failed: {str(err).replace(token, '<token>')}"


def main() -> int:
    token, _ = settings()
    if sys.argv[1:] != ["--chats"] or not token:
        print(__doc__)
        return 2
    import telebot

    try:
        chats = {u.message.chat.id: u.message.chat.type
                 for u in telebot.TeleBot(token).get_updates(timeout=10) if u.message}
    except Exception as err:
        print(f"error: {str(err).replace(token, '<token>')}")
        return 1
    print("\n".join(f"{i} ({t})" for i, t in chats.items())
          or "no message yet: send /start to the bot, then run this again")
    return 0


if __name__ == "__main__":
    sys.exit(main())
