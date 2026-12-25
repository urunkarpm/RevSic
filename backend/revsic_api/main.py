import asyncio
from pathlib import Path
from typing import Annotated

from fastapi import FastAPI, File, HTTPException, UploadFile
from pydantic import BaseModel

from revsic_api.audio_analysis import analyze_audio

app = FastAPI(
    title="RevSic API",
    version="0.2.0",
    description="Audio intelligence service for the RevSic application.",
)

MAX_UPLOAD_BYTES = 50 * 1024 * 1024
SUPPORTED_EXTENSIONS = {".wav", ".mp3", ".flac", ".m4a", ".ogg"}


class HealthResponse(BaseModel):
    status: str
    service: str
    version: str


@app.get("/health", response_model=HealthResponse, tags=["operations"])
async def health() -> HealthResponse:
    return HealthResponse(status="ok", service="revsic-api", version=app.version)


@app.post("/v1/analyze", tags=["analysis"])
async def analyze(file: Annotated[UploadFile, File()]) -> dict:
    """Analyse a user-provided audio file and return measured features."""
    filename = Path(file.filename or "audio").name
    if Path(filename).suffix.lower() not in SUPPORTED_EXTENSIONS:
        raise HTTPException(status_code=415, detail="Unsupported audio format. Use WAV, MP3, FLAC, M4A or OGG.")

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
        raise HTTPException(status_code=422, detail="The audio could not be decoded or analysed. Try a WAV, MP3 or FLAC file.") from exc
