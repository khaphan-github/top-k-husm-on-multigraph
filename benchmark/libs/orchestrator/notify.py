#!/usr/bin/env python3
"""Report a run (status counts + plot PNGs) to Telegram, updating its messages in place.

Settings come from benchmark/.env (or the environment, which wins):
    TELEGRAM_BOT_TOKEN=...
    TELEGRAM_CHAT_ID=...

    python3 -m benchmark.libs.orchestrator.notify --chats   # ids that have messaged the bot
"""

from __future__ import annotations

import hashlib
import json
import os
import sys
from collections import Counter
from pathlib import Path

from benchmark.libs.orchestrator import config
from benchmark.libs.orchestrator.store import Run, now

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


def status_text(run: Run) -> str:
    counts = Counter(r["status"] for r in run.records())
    total = None
    try:
        total = sum(len(lane.cells) for lane in config.load(run.dir / "config.yaml").lanes)
    except (Exception, SystemExit):   # no snapshot or it no longer loads: omit the total
        pass
    done = sum(counts.values())
    return (f"Benchmark {run.id}: {'running' if run.pid() else 'finished or stopped'}\n"
            f"cells {done}{f'/{total}' if total else ''}: "
            + ", ".join(f"{s}={n}" for s, n in sorted(counts.items()))
            + f"\nupdated {now()}")


def _edit(action) -> bool:
    """Run an edit call. False when the message is gone and has to be sent again."""
    try:
        action()
    except Exception as err:
        if "message to edit not found" in str(err):
            return False
        if "message is not modified" not in str(err):
            raise
    return True


def send_report(run: Run, plots: Path) -> str:
    """Keep one status message and one message per plot for each run, editing them in
    place; message ids are kept in <plots>/.telegram.json. Never raises."""
    token, chat_id = settings()
    if not token or not chat_id:
        return "telegram not configured"
    state_file = plots / ".telegram.json"
    try:
        try:
            state = json.loads(state_file.read_text())
        except (OSError, ValueError):
            state = {}
        if state.get("chat_id") != chat_id:
            state = {"chat_id": chat_id}
        docs = state.setdefault("docs", {})
        pngs = {str(p.relative_to(plots)): p for p in sorted(plots.rglob("*.png"))}
        hashes = {name: hashlib.sha1(p.read_bytes()).hexdigest() for name, p in pngs.items()}
        # the timestamp alone must not cause an edit
        key = status_text(run).rsplit("\n", 1)[0]
        changed = [n for n in pngs if docs.get(n, {}).get("sha") != hashes[n]]
        if key == state.get("key") and not changed:
            return "telegram up to date"

        import telebot   # optional: a missing package must not break plotting

        bot = telebot.TeleBot(token)

        def save() -> None:   # after every message, so a failure never duplicates one
            tmp = state_file.with_suffix(".tmp")
            tmp.write_text(json.dumps(state))
            os.replace(tmp, state_file)

        if key != state.get("key"):
            text, message = status_text(run), state.get("text")
            if not (message and _edit(lambda: bot.edit_message_text(
                    text, chat_id, message, timeout=30))):
                state["text"] = bot.send_message(chat_id, text, timeout=30).message_id
            state["key"] = key
            save()
        for name in changed:
            png, message = pngs[name], docs.get(name, {}).get("id")
            with png.open("rb") as fh:   # as a document: photos get downscaled
                media = telebot.types.InputMediaDocument(fh, caption=png.stem)
                edited = bool(message) and _edit(lambda: bot.edit_message_media(
                    media, chat_id, message, timeout=60))
            if not edited:
                with png.open("rb") as fh:
                    message = bot.send_document(chat_id, fh, caption=png.stem, timeout=60,
                                                disable_notification=True).message_id
            docs[name] = {"id": message, "sha": hashes[name]}
            save()
        return f"telegram updated ({len(changed)} plots)"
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
