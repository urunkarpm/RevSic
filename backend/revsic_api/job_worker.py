from __future__ import annotations

import asyncio
from collections.abc import Callable
from pathlib import Path
from typing import Any

from revsic_api.audio_analysis import analyze_audio
from revsic_api.job_store import JobStore


def _analyse_path(audio_path: str, filename: str) -> dict[str, Any]:
    return analyze_audio(Path(audio_path).read_bytes(), filename)


async def process_next_job(
    store: JobStore,
    analyser: Callable[[str, str], dict[str, Any]] = _analyse_path,
) -> bool:
    """Process one queued job. Returns False when the queue is empty."""
    job = store.claim_next_job()
    if job is None:
        return False

    job_id = job["job_id"]
    if store.is_cancel_requested(job_id):
        store.mark_cancelled(job_id)
        return True

    try:
        result = await asyncio.to_thread(analyser, job["audio_path"], job["filename"])
    except ValueError as exc:
        if store.is_cancel_requested(job_id):
            store.mark_cancelled(job_id)
        else:
            store.mark_failed(job_id, str(exc))
    except Exception:  # noqa: BLE001 - isolate unexpected analysis failures to this job
        if store.is_cancel_requested(job_id):
            store.mark_cancelled(job_id)
        else:
            store.mark_failed(job_id, "Analysis failed unexpectedly. Please retry.")
    else:
        if store.is_cancel_requested(job_id):
            store.mark_cancelled(job_id)
        else:
            store.mark_completed(job_id, result)
    return True


async def run_worker(store: JobStore, poll_interval_seconds: float = 0.5) -> None:
    """Single-process worker loop; interrupted jobs are recovered at application startup."""
    while True:
        processed = await process_next_job(store)
        if not processed:
            await asyncio.sleep(poll_interval_seconds)
