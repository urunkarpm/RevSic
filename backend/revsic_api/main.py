from __future__ import annotations

import asyncio
import os
from contextlib import asynccontextmanager
from pathlib import Path
from typing import Annotated
from uuid import uuid4

from fastapi import FastAPI, File, HTTPException, Query, Request, Response, UploadFile, status
from pydantic import BaseModel

from revsic_api.audio_analysis import analyze_audio
from revsic_api.job_store import JobStore
from revsic_api.job_worker import run_worker

MAX_UPLOAD_BYTES = 50 * 1024 * 1024
UPLOAD_CHUNK_BYTES = 1024 * 1024
SUPPORTED_EXTENSIONS = {".wav", ".mp3", ".flac", ".m4a", ".ogg"}


class HealthResponse(BaseModel):
    status: str
    service: str
    version: str


def _public_job(job: dict) -> dict:
    """Expose API fields only; never return server-side storage paths."""
    return {
        "id": job["job_id"],
        "filename": job["filename"],
        "status": job["status"],
        "stage": job["stage"],
        "result": job["result"],
        "error": job["error_message"],
        "created_at": job["created_at"],
        "updated_at": job["updated_at"],
    }


def create_app(data_dir: Path | None = None, start_worker: bool = True) -> FastAPI:
    @asynccontextmanager
    async def lifespan(application: FastAPI):
        persistent_dir = data_dir or Path(os.getenv("REVSIC_DATA_DIR", "./data"))
        store = JobStore(persistent_dir)
        store.initialize()
        store.recover_interrupted_jobs()
        application.state.job_store = store
        worker_task = asyncio.create_task(run_worker(store)) if start_worker else None
        try:
            yield
        finally:
            if worker_task is not None:
                worker_task.cancel()
                await asyncio.gather(worker_task, return_exceptions=True)

    application = FastAPI(
        title="RevSic API",
        version="0.3.0",
        description="Audio intelligence service for the RevSic application.",
        lifespan=lifespan,
    )

    def get_store(request: Request) -> JobStore:
        return request.app.state.job_store

    @application.get("/health", response_model=HealthResponse, tags=["operations"])
    async def health() -> HealthResponse:
        return HealthResponse(status="ok", service="revsic-api", version=application.version)

    @application.post("/v1/analyze", tags=["analysis", "legacy"])
    async def analyze(file: Annotated[UploadFile, File()]) -> dict:
        """Synchronous compatibility endpoint; new clients should use /v1/analyses."""
        filename = Path(file.filename or "audio").name
        if Path(filename).suffix.lower() not in SUPPORTED_EXTENSIONS:
            raise HTTPException(
                status_code=415,
                detail="Unsupported audio format. Use WAV, MP3, FLAC, M4A or OGG.",
            )

        audio_bytes = await file.read(MAX_UPLOAD_BYTES + 1)
        if not audio_bytes:
            raise HTTPException(status_code=400, detail="The uploaded audio file is empty.")
        if len(audio_bytes) > MAX_UPLOAD_BYTES:
            raise HTTPException(status_code=413, detail="Audio files must be 50 MB or smaller.")

        try:
            return await asyncio.to_thread(analyze_audio, audio_bytes, filename)
        except ValueError as exc:
            raise HTTPException(status_code=422, detail=str(exc)) from exc
        except Exception as exc:
            raise HTTPException(
                status_code=422,
                detail="The audio could not be decoded or analysed. Try a WAV, MP3 or FLAC file.",
            ) from exc

    @application.post(
        "/v1/analyses",
        status_code=status.HTTP_202_ACCEPTED,
        tags=["analysis"],
    )
    async def create_analysis(
        file: Annotated[UploadFile, File()],
        request: Request,
    ) -> dict:
        """Persist an upload and enqueue analysis without holding the request open."""
        filename = Path(file.filename or "audio").name
        extension = Path(filename).suffix.lower()
        if extension not in SUPPORTED_EXTENSIONS:
            raise HTTPException(
                status_code=415,
                detail="Unsupported audio format. Use WAV, MP3, FLAC, M4A or OGG.",
            )

        store = get_store(request)
        job_id = str(uuid4())
        audio_path = store.upload_dir / f"{job_id}{extension}"
        total_bytes = 0
        registered = False
        try:
            with audio_path.open("wb") as destination:
                while chunk := await file.read(UPLOAD_CHUNK_BYTES):
                    total_bytes += len(chunk)
                    if total_bytes > MAX_UPLOAD_BYTES:
                        raise HTTPException(
                            status_code=413,
                            detail="Audio files must be 50 MB or smaller.",
                        )
                    destination.write(chunk)

            if total_bytes == 0:
                raise HTTPException(status_code=400, detail="The uploaded audio file is empty.")

            job = store.create_job(job_id, filename, audio_path)
            registered = True
            return _public_job(job)
        finally:
            await file.close()
            if not registered:
                audio_path.unlink(missing_ok=True)

    @application.get("/v1/analyses", tags=["analysis"])
    async def list_analyses(
        request: Request,
        limit: Annotated[int, Query(ge=1, le=100)] = 50,
    ) -> dict:
        """Return recent analysis records for the current local installation."""
        jobs = get_store(request).list_jobs(limit=limit)
        return {"items": [_public_job(job) for job in jobs]}

    @application.post("/v1/analyses/{job_id}/cancel", tags=["analysis"])
    async def cancel_analysis(job_id: str, request: Request) -> dict:
        job = get_store(request).request_cancel(job_id)
        if job is None:
            raise HTTPException(status_code=404, detail="Analysis not found.")
        return _public_job(job)

    @application.get("/v1/analyses/{job_id}", tags=["analysis"])
    async def get_analysis(job_id: str, request: Request) -> dict:
        job = get_store(request).get_job(job_id)
        if job is None:
            raise HTTPException(status_code=404, detail="Analysis not found.")
        return _public_job(job)

    @application.delete("/v1/analyses/{job_id}", status_code=status.HTTP_204_NO_CONTENT, tags=["analysis"])
    async def delete_analysis(job_id: str, request: Request) -> Response:
        try:
            deleted_path = get_store(request).delete_job(job_id)
        except ValueError as exc:
            raise HTTPException(status_code=409, detail=str(exc)) from exc
        if deleted_path is None:
            raise HTTPException(status_code=404, detail="Analysis not found.")
        return Response(status_code=status.HTTP_204_NO_CONTENT)

    return application


app = create_app()
