"""SQLite storage for sync. SQLite allows one writer at a time, so change numbers are handed out in commit
order and a phone that pulls "everything after N" can never skip a change that was still being written."""

import json
import sqlite3
from contextlib import contextmanager
from typing import Iterator

from pydantic import ValidationError

from .triage import Assessment, triage

SCHEMA = """
CREATE TABLE IF NOT EXISTS record (
  post_id TEXT NOT NULL, kind TEXT NOT NULL, entity_id TEXT NOT NULL,
  version INTEGER NOT NULL, payload TEXT NOT NULL, worker_id TEXT NOT NULL, seq INTEGER NOT NULL,
  PRIMARY KEY (post_id, kind, entity_id)
);
CREATE UNIQUE INDEX IF NOT EXISTS record_seq ON record (seq);
CREATE TABLE IF NOT EXISTS history (
  seq INTEGER PRIMARY KEY AUTOINCREMENT, post_id TEXT NOT NULL, kind TEXT NOT NULL, entity_id TEXT NOT NULL,
  version INTEGER NOT NULL, payload TEXT NOT NULL, worker_id TEXT NOT NULL,
  at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
);
CREATE TABLE IF NOT EXISTS answered (
  post_id TEXT NOT NULL, op_id TEXT NOT NULL, result TEXT NOT NULL, PRIMARY KEY (post_id, op_id)
);
"""


class Store:
    def __init__(self, path: str):
        self.path = path
        with self._connect() as db:
            db.execute("PRAGMA journal_mode = WAL")
            db.executescript(SCHEMA)

    @contextmanager
    def _connect(self) -> Iterator[sqlite3.Connection]:
        db = sqlite3.connect(self.path, timeout=10, isolation_level=None)
        db.row_factory = sqlite3.Row
        try:
            yield db
        finally:
            db.close()

    def push(self, post_id: str, worker_id: str, op: dict) -> dict:
        """Applies one change exactly once and returns the answer, or the first answer if this is a resend."""
        with self._connect() as db:
            db.execute("BEGIN IMMEDIATE")
            try:
                seen = db.execute("SELECT result FROM answered WHERE post_id = ? AND op_id = ?", (post_id, op["opId"])).fetchone()
                if seen:
                    db.execute("ROLLBACK")
                    return json.loads(seen["result"])
                result = self._apply(db, post_id, worker_id, op)
                db.execute("INSERT INTO answered VALUES (?, ?, ?)", (post_id, op["opId"], json.dumps(result)))
                db.execute("COMMIT")
                return result
            except BaseException:
                if db.in_transaction:
                    db.execute("ROLLBACK")
                raise

    def _apply(self, db: sqlite3.Connection, post_id: str, worker_id: str, op: dict) -> dict:
        kind, entity_id, payload = op["kind"], op["entityId"], op["payload"]
        current = self._get(db, post_id, kind, entity_id)
        if (current["version"] if current else 0) != op["baseVersion"]:
            if current is None:
                return {"opId": op["opId"], "outcome": "REJECTED", "reason": "unknown_record"}
            return {"opId": op["opId"], "outcome": "CONFLICT", "current": current}
        if kind == "VISIT":
            if current:
                return {"opId": op["opId"], "outcome": "REJECTED", "reason": "visits_cannot_be_edited"}
            if reason := self._check_visit(db, post_id, payload):
                return {"opId": op["opId"], "outcome": "REJECTED", "reason": reason}

        version, body = op["baseVersion"] + 1, json.dumps(payload, ensure_ascii=False)
        seq = db.execute(
            "INSERT INTO history (post_id, kind, entity_id, version, payload, worker_id) VALUES (?, ?, ?, ?, ?, ?)",
            (post_id, kind, entity_id, version, body, worker_id),
        ).lastrowid
        db.execute(
            "INSERT INTO record VALUES (?, ?, ?, ?, ?, ?, ?) ON CONFLICT (post_id, kind, entity_id) "
            "DO UPDATE SET version = excluded.version, payload = excluded.payload, worker_id = excluded.worker_id, seq = excluded.seq",
            (post_id, kind, entity_id, version, body, worker_id, seq),
        )
        return {"opId": op["opId"], "outcome": "ACCEPTED", "version": version}

    def _check_visit(self, db: sqlite3.Connection, post_id: str, payload: dict) -> str | None:
        if self._get(db, post_id, "CHILD", str(payload.get("childId"))) is None:
            return "unknown_child"
        try:
            assessment = Assessment.model_validate(payload.get("assessment"))
        except ValidationError:
            return "bad_assessment"
        # An old or altered app must not be able to store a level that its own answers do not support.
        if triage(assessment)[0].name != payload.get("level"):
            return "level_does_not_match_answers"
        return None

    @staticmethod
    def _get(db: sqlite3.Connection, post_id: str, kind: str, entity_id: str) -> dict | None:
        row = db.execute(
            "SELECT * FROM record WHERE post_id = ? AND kind = ? AND entity_id = ?", (post_id, kind, entity_id)
        ).fetchone()
        return _record(row) if row else None

    def pull(self, post_id: str, cursor: int, limit: int) -> dict:
        with self._connect() as db:
            rows = db.execute(
                "SELECT * FROM record WHERE post_id = ? AND seq > ? ORDER BY seq LIMIT ?", (post_id, cursor, limit + 1)
            ).fetchall()
        page = rows[:limit]
        return {
            "records": [_record(r) for r in page],
            "cursor": page[-1]["seq"] if page else cursor,
            "more": len(rows) > limit,
        }


def _record(row: sqlite3.Row) -> dict:
    return {"kind": row["kind"], "entityId": row["entity_id"], "version": row["version"], "payload": json.loads(row["payload"])}
