from __future__ import annotations

import json
import sqlite3
from pathlib import Path
from typing import Any


class JobStore:
    """SQLite-backed job metadata store for a single API worker process."""

    def __init__(self, data_dir: Path) -> None:
        self.data_dir = data_dir
        self.upload_dir = data_dir / "uploads"
        self.database_path = data_dir / "jobs.sqlite3"
        self.upload_dir.mkdir(parents=True, exist_ok=True)

    def _connect(self) -> sqlite3.Connection:
        connection = sqlite3.connect(self.database_path, timeout=10)
        connection.row_factory = sqlite3.Row
        connection.execute("PRAGMA busy_timeout = 10000")
        return connection

    def initialize(self) -> None:
        self.data_dir.mkdir(parents=True, exist_ok=True)
        with self._connect() as connection:
            connection.execute("PRAGMA journal_mode = WAL")
            connection.execute(
                """
                CREATE TABLE IF NOT EXISTS analysis_jobs (
                    job_id TEXT PRIMARY KEY,
                    filename TEXT NOT NULL,
                    audio_path TEXT NOT NULL,
                    status TEXT NOT NULL CHECK (
                        status IN ('queued', 'running', 'completed', 'failed', 'cancelled')
                    ),
                    stage TEXT NOT NULL,
                    result_json TEXT,
                    error_message TEXT,
                    cancel_requested INTEGER NOT NULL DEFAULT 0,
                    created_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now')),
                    updated_at TEXT NOT NULL DEFAULT (strftime('%Y-%m-%dT%H:%M:%fZ', 'now'))
                )
                """
            )
            connection.execute(
                "CREATE INDEX IF NOT EXISTS idx_analysis_jobs_created "
                "ON analysis_jobs(created_at DESC)"
            )

    @staticmethod
    def _decode(row: sqlite3.Row | None) -> dict[str, Any] | None:
        if row is None:
            return None
        job = dict(row)
        job["result"] = json.loads(job.pop("result_json")) if job["result_json"] else None
        job["cancel_requested"] = bool(job["cancel_requested"])
        return job

    def create_job(self, job_id: str, filename: str, audio_path: Path) -> dict[str, Any]:
        with self._connect() as connection:
            connection.execute(
                "INSERT INTO analysis_jobs (job_id, filename, audio_path, status, stage) "
                "VALUES (?, ?, ?, 'queued', 'queued')",
                (job_id, filename, str(audio_path)),
            )
        job = self.get_job(job_id)
        assert job is not None
        return job

    def get_job(self, job_id: str) -> dict[str, Any] | None:
        with self._connect() as connection:
            row = connection.execute(
                "SELECT * FROM analysis_jobs WHERE job_id = ?", (job_id,)
            ).fetchone()
        return self._decode(row)

    def list_jobs(self, limit: int = 50) -> list[dict[str, Any]]:
        with self._connect() as connection:
            rows = connection.execute(
                "SELECT * FROM analysis_jobs ORDER BY created_at DESC, rowid DESC LIMIT ?",
                (limit,),
            ).fetchall()
        return [self._decode(row) for row in rows if row is not None]

    def recover_interrupted_jobs(self) -> None:
        """Requeue work left running by a process restart; preserve cancellation requests."""
        with self._connect() as connection:
            connection.execute(
                """
                UPDATE analysis_jobs
                SET status = CASE WHEN cancel_requested = 1 THEN 'cancelled' ELSE 'queued' END,
                    stage = CASE WHEN cancel_requested = 1 THEN 'cancelled' ELSE 'queued' END,
                    updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
                WHERE status = 'running'
                """
            )

    def claim_next_job(self) -> dict[str, Any] | None:
        with self._connect() as connection:
            connection.execute("BEGIN IMMEDIATE")
            row = connection.execute(
                "SELECT job_id FROM analysis_jobs WHERE status = 'queued' "
                "ORDER BY created_at, rowid LIMIT 1"
            ).fetchone()
            if row is None:
                connection.commit()
                return None
            job_id = row["job_id"]
            connection.execute(
                """
                UPDATE analysis_jobs
                SET status = 'running', stage = 'analysing',
                    updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
                WHERE job_id = ? AND status = 'queued'
                """,
                (job_id,),
            )
            claimed = connection.execute(
                "SELECT * FROM analysis_jobs WHERE job_id = ?", (job_id,)
            ).fetchone()
            connection.commit()
        return self._decode(claimed)

    def is_cancel_requested(self, job_id: str) -> bool:
        with self._connect() as connection:
            row = connection.execute(
                "SELECT cancel_requested FROM analysis_jobs WHERE job_id = ?", (job_id,)
            ).fetchone()
        return row is None or bool(row["cancel_requested"])

    def mark_completed(self, job_id: str, result: dict[str, Any]) -> None:
        with self._connect() as connection:
            connection.execute("BEGIN IMMEDIATE")
            cursor = connection.execute(
                """
                UPDATE analysis_jobs
                SET status = 'completed', stage = 'completed', result_json = ?,
                    error_message = NULL,
                    updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
                WHERE job_id = ? AND status = 'running' AND cancel_requested = 0
                """,
                (json.dumps(result, separators=(',', ':')), job_id),
            )
            if cursor.rowcount == 0:
                connection.execute(
                    """
                    UPDATE analysis_jobs
                    SET status = 'cancelled', stage = 'cancelled',
                        updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
                    WHERE job_id = ? AND status = 'running' AND cancel_requested = 1
                    """,
                    (job_id,),
                )
            connection.commit()

    def mark_failed(self, job_id: str, message: str) -> None:
        with self._connect() as connection:
            connection.execute("BEGIN IMMEDIATE")
            cursor = connection.execute(
                """
                UPDATE analysis_jobs
                SET status = 'failed', stage = 'failed', error_message = ?,
                    updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
                WHERE job_id = ? AND status = 'running' AND cancel_requested = 0
                """,
                (message, job_id),
            )
            if cursor.rowcount == 0:
                connection.execute(
                    """
                    UPDATE analysis_jobs
                    SET status = 'cancelled', stage = 'cancelled',
                        updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
                    WHERE job_id = ? AND status = 'running' AND cancel_requested = 1
                    """,
                    (job_id,),
                )
            connection.commit()

    def mark_cancelled(self, job_id: str) -> None:
        with self._connect() as connection:
            connection.execute(
                """
                UPDATE analysis_jobs
                SET status = 'cancelled', stage = 'cancelled',
                    updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
                WHERE job_id = ? AND status IN ('queued', 'running')
                """,
                (job_id,),
            )

    def request_cancel(self, job_id: str) -> dict[str, Any] | None:
        with self._connect() as connection:
            connection.execute("BEGIN IMMEDIATE")
            row = connection.execute(
                "SELECT status FROM analysis_jobs WHERE job_id = ?", (job_id,)
            ).fetchone()
            if row is None:
                connection.commit()
                return None
            if row["status"] == "queued":
                connection.execute(
                    """
                    UPDATE analysis_jobs SET status = 'cancelled', stage = 'cancelled',
                        updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
                    WHERE job_id = ?
                    """,
                    (job_id,),
                )
            elif row["status"] == "running":
                connection.execute(
                    """
                    UPDATE analysis_jobs SET cancel_requested = 1,
                        stage = 'cancellation_requested',
                        updated_at = strftime('%Y-%m-%dT%H:%M:%fZ', 'now')
                    WHERE job_id = ?
                    """,
                    (job_id,),
                )
            connection.commit()
        return self.get_job(job_id)

    def delete_job(self, job_id: str) -> Path | None:
        with self._connect() as connection:
            connection.execute("BEGIN IMMEDIATE")
            row = connection.execute(
                "SELECT status, audio_path FROM analysis_jobs WHERE job_id = ?", (job_id,)
            ).fetchone()
            if row is None:
                connection.commit()
                return None
            if row["status"] in {"queued", "running"}:
                connection.rollback()
                raise ValueError("Cancel or wait for the analysis to finish before deleting it.")
            audio_path = Path(row["audio_path"])
            connection.execute("DELETE FROM analysis_jobs WHERE job_id = ?", (job_id,))
            connection.commit()
        audio_path.unlink(missing_ok=True)
        return audio_path
