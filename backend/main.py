import asyncio
from contextlib import asynccontextmanager
from pathlib import Path
from typing import Optional

from fastapi import BackgroundTasks, FastAPI, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse
from fastapi.staticfiles import StaticFiles
from pydantic import BaseModel, Field

from youtube import (
    cleanup_dir,
    create_temp_dir,
    download_clip,
    download_clips_combined,
    get_video_info,
    parse_time_to_seconds,
    safe_filename,
    seconds_to_timestamp,
)

BASE_DIR = Path(__file__).resolve().parent.parent
STATIC_DIR = BASE_DIR / "static"


@asynccontextmanager
async def lifespan(app: FastAPI):
    yield


app = FastAPI(title="YT Cutter", lifespan=lifespan)

app.add_middleware(
    CORSMiddleware,
    allow_origins=["*"],
    allow_methods=["*"],
    allow_headers=["*"],
)


class InfoRequest(BaseModel):
    url: str = Field(min_length=10)


class SegmentModel(BaseModel):
    start: str
    end: str


class DownloadRequest(BaseModel):
    url: str = Field(min_length=10)
    start: Optional[str] = None
    end: Optional[str] = None
    segments: Optional[list[SegmentModel]] = None
    quality: int = 720
    transition: str = "fade"
    transition_duration: float = 0.6


@app.get("/api/health")
async def health():
    return {"status": "ok"}


@app.post("/api/info")
async def video_info(body: InfoRequest):
    try:
        info = await asyncio.to_thread(get_video_info, body.url.strip())
        return info
    except Exception as exc:
        raise HTTPException(status_code=400, detail=str(exc)) from exc


@app.post("/api/download")
async def download_video(body: DownloadRequest, background_tasks: BackgroundTasks):
    url = body.url.strip()
    work_dir = create_temp_dir()

    try:
        if body.segments:
            segment_pairs = []
            for i, seg in enumerate(body.segments):
                try:
                    start_seconds = parse_time_to_seconds(seg.start)
                    end_seconds = parse_time_to_seconds(seg.end)
                except ValueError as exc:
                    raise HTTPException(status_code=400, detail=str(exc)) from exc
                segment_pairs.append((start_seconds, end_seconds))

            info = await asyncio.to_thread(get_video_info, url)
            duration = info.get("duration") or 0
            for i, (start, end) in enumerate(segment_pairs):
                if duration and end > duration + 2:
                    raise HTTPException(
                        status_code=400,
                        detail=f"Option {i + 1} end time video length se zyada hai",
                    )

            clip_path = await asyncio.to_thread(
                download_clips_combined,
                url,
                segment_pairs,
                work_dir,
                body.transition,
                body.transition_duration,
                body.quality,
            )
            suffix = "_combined" if len(segment_pairs) > 1 else ""
            filename = f"{safe_filename(info.get('title', 'clip'))}{suffix}.mp4"
        else:
            if not body.start or not body.end:
                raise HTTPException(status_code=400, detail="Segments ya start/end required")
            try:
                start_seconds = parse_time_to_seconds(body.start)
                end_seconds = parse_time_to_seconds(body.end)
            except ValueError as exc:
                raise HTTPException(status_code=400, detail=str(exc)) from exc

            if end_seconds - start_seconds < 1:
                raise HTTPException(status_code=400, detail="Clip must be at least 1 second long")
            if end_seconds - start_seconds > 600:
                raise HTTPException(status_code=400, detail="Maximum clip length is 10 minutes")

            info = await asyncio.to_thread(get_video_info, url)
            duration = info.get("duration") or 0
            if duration and end_seconds > duration + 2:
                raise HTTPException(
                    status_code=400,
                    detail=f"End time exceeds video length ({seconds_to_timestamp(duration)})",
                )

            clip_path = await asyncio.to_thread(
                download_clip, url, start_seconds, end_seconds, work_dir, body.quality
            )
            filename = f"{safe_filename(info.get('title', 'clip'))}.mp4"

        background_tasks.add_task(cleanup_dir, work_dir)
        return FileResponse(
            path=clip_path,
            media_type="video/mp4",
            filename=filename,
            background=background_tasks,
        )
    except HTTPException:
        cleanup_dir(work_dir)
        raise
    except Exception as exc:
        cleanup_dir(work_dir)
        msg = str(exc)
        if "HTTP Error" in msg or "ERROR:" in msg:
            msg = "Download fail — thodi der baad dobara try karo"
        raise HTTPException(status_code=500, detail=msg) from exc


app.mount("/", StaticFiles(directory=str(STATIC_DIR), html=True), name="static")
