from fastapi import FastAPI
from pydantic import BaseModel

app = FastAPI(
    title="RevSic API",
    version="0.1.0",
    description="Audio intelligence service for the RevSic application.",
)


class HealthResponse(BaseModel):
    status: str
    service: str
    version: str


@app.get("/health", response_model=HealthResponse, tags=["operations"])
async def health() -> HealthResponse:
    return HealthResponse(status="ok", service="revsic-api", version=app.version)
