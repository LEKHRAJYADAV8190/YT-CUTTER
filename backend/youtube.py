import re
import shutil
import subprocess
import tempfile
import uuid
from pathlib import Path

import imageio_ffmpeg
import yt_dlp

BIN_DIR = Path(__file__).resolve().parent / "bin"


def get_ffmpeg_dir() -> str:
    """Expose ffmpeg/ffprobe as standard binary names for yt-dlp."""
    BIN_DIR.mkdir(exist_ok=True)
    ffmpeg_exe = BIN_DIR / "ffmpeg.exe"
    ffprobe_exe = BIN_DIR / "ffprobe.exe"
    if not ffmpeg_exe.exists() or not ffprobe_exe.exists():
        src = Path(imageio_ffmpeg.get_ffmpeg_exe())
        shutil.copy2(src, ffmpeg_exe)
        shutil.copy2(src, ffprobe_exe)
    return str(BIN_DIR)


def _ffmpeg_exe() -> Path:
    get_ffmpeg_dir()
    return BIN_DIR / "ffmpeg.exe"


def _base_ydl_opts() -> dict:
    return {
        "quiet": True,
        "no_warnings": True,
        "ffmpeg_location": get_ffmpeg_dir(),
        "retries": 10,
        "fragment_retries": 10,
        "skip_unavailable_fragments": True,
    }


def parse_time_to_seconds(value: str) -> float:
    """Parse HH:MM:SS, MM:SS, or raw seconds."""
    value = value.strip()
    if not value:
        raise ValueError("Time is empty")

    if re.fullmatch(r"\d+(\.\d+)?", value):
        return float(value)

    parts = value.split(":")
    if len(parts) == 2:
        minutes, seconds = parts
        hours = 0
    elif len(parts) == 3:
        hours, minutes, seconds = parts
    else:
        raise ValueError(f"Invalid time format: {value}")

    return int(hours) * 3600 + int(minutes) * 60 + float(seconds)


def seconds_to_timestamp(seconds: float) -> str:
    seconds = max(0, int(seconds))
    hours, rem = divmod(seconds, 3600)
    minutes, secs = divmod(rem, 60)
    if hours:
        return f"{hours}:{minutes:02d}:{secs:02d}"
    return f"{minutes}:{secs:02d}"


def get_video_info(url: str) -> dict:
    ydl_opts = {
        **_base_ydl_opts(),
        "skip_download": True,
    }
    with yt_dlp.YoutubeDL(ydl_opts) as ydl:
        info = ydl.extract_info(url, download=False)

    duration = info.get("duration") or 0
    return {
        "title": info.get("title", "Unknown"),
        "duration": duration,
        "duration_text": seconds_to_timestamp(duration),
        "thumbnail": info.get("thumbnail"),
        "uploader": info.get("uploader"),
        "video_id": info.get("id"),
    }


def _normalize_quality(height: int) -> int:
    mapping = {420: 480, 1020: 1080}
    h = mapping.get(height, height)
    return h if h in {360, 480, 720, 1080} else 720


def _format_for_quality(height: int = 720) -> str:
    h = _normalize_quality(height)
    return f"bv*[height<={h}]+ba/b[height<={h}]/bv*+ba/b"


def _format_sort_for_quality(height: int) -> list[str]:
    h = _normalize_quality(height)
    return [f"res:{h}", "br", "fps"]


def _ydl_quality_opts(quality: int) -> dict:
    return {
        "format": _format_for_quality(quality),
        "format_sort": _format_sort_for_quality(quality),
    }


def _pick_progressive_format(info: dict, max_height: int = 720) -> dict:
    """Pick a single-file mp4 format up to max_height for reliable trimming."""
    formats = info.get("formats") or []
    candidates = [
        f for f in formats
        if f.get("vcodec") not in (None, "none")
        and f.get("acodec") not in (None, "none")
        and f.get("url")
        and (f.get("ext") == "mp4" or "mp4" in (f.get("format") or ""))
    ]
    candidates.sort(key=lambda f: (
        -(f.get("height") or 0),
        -(f.get("tbr") or 0),
    ))
    for fmt in candidates:
        if (fmt.get("height") or 9999) <= max_height:
            return fmt
    return candidates[0] if candidates else {}


def _get_stream(url: str, quality: int = 720) -> tuple[str, dict]:
    ydl_opts = {
        **_base_ydl_opts(),
        **_ydl_quality_opts(quality),
        "skip_download": True,
    }
    with yt_dlp.YoutubeDL(ydl_opts) as ydl:
        info = ydl.extract_info(url, download=False)

    if info.get("url"):
        return info["url"], info.get("http_headers") or {}

    fmt = _pick_progressive_format(info, max_height=_normalize_quality(quality))
    if fmt.get("url"):
        return fmt["url"], fmt.get("http_headers") or info.get("http_headers") or {}

    raise RuntimeError("Is video ka direct stream nahi mila")


def _ffmpeg_header_args(headers: dict) -> list[str]:
    args: list[str] = []
    if not headers:
        return args
    header_lines = "".join(f"{k}: {v}\r\n" for k, v in headers.items())
    args.extend(["-headers", header_lines])
    return args


def _ffmpeg_trim_stream(
    video_url: str,
    headers: dict,
    start: float,
    duration: float,
    output: Path,
) -> None:
    ffmpeg = _ffmpeg_exe()
    base = [str(ffmpeg), "-y", "-ss", str(start), "-t", str(duration)]
    base.extend(_ffmpeg_header_args(headers))

    for copy_mode in (True, False):
        cmd = [*base, "-i", video_url]
        if copy_mode:
            cmd.extend(["-c", "copy", "-avoid_negative_ts", "make_zero"])
        else:
            cmd.extend([
                "-c:v", "libx264", "-preset", "veryfast", "-crf", "23",
                "-c:a", "aac", "-b:a", "128k",
            ])
        cmd.extend(["-movflags", "+faststart", str(output)])

        result = subprocess.run(cmd, capture_output=True, text=True)
        if result.returncode == 0 and output.exists() and output.stat().st_size > 0:
            return

    stderr = (result.stderr or "")[-400:]
    raise RuntimeError(f"Clip banane me problem aayi. Dobara try karo. ({stderr})")


def _download_via_sections(
    url: str, start: float, end: float, work_dir: Path, clip_id: str, quality: int = 720
) -> Path | None:
    output_template = str(work_dir / f"clip_{clip_id}.%(ext)s")
    section = f"*{seconds_to_timestamp(start)}-{seconds_to_timestamp(end)}"

    ydl_opts = {
        **_base_ydl_opts(),
        **_ydl_quality_opts(quality),
        "outtmpl": output_template,
        "download_sections": [section],
        "force_keyframes_at_cuts": True,
    }

    try:
        with yt_dlp.YoutubeDL(ydl_opts) as ydl:
            ydl.download([url])
    except Exception:
        return None

    candidates = list(work_dir.glob(f"clip_{clip_id}.*"))
    if not candidates:
        return None
    mp4_files = [p for p in candidates if p.suffix.lower() == ".mp4"]
    path = mp4_files[0] if mp4_files else candidates[0]
    return path if path.stat().st_size > 0 else None


def _download_full_then_trim(
    url: str, start: float, end: float, work_dir: Path, clip_id: str, quality: int = 720
) -> Path:
    raw_template = str(work_dir / f"raw_{clip_id}.%(ext)s")
    ydl_opts = {
        **_base_ydl_opts(),
        **_ydl_quality_opts(quality),
        "outtmpl": raw_template,
    }
    with yt_dlp.YoutubeDL(ydl_opts) as ydl:
        ydl.download([url])

    raw_files = list(work_dir.glob(f"raw_{clip_id}.*"))
    if not raw_files:
        raise RuntimeError("Video download fail ho gayi")

    raw_path = raw_files[0]
    output = work_dir / f"clip_{clip_id}.mp4"
    duration = end - start

    ffmpeg = _ffmpeg_exe()
    cmd = [
        str(ffmpeg), "-y",
        "-ss", str(start),
        "-i", str(raw_path),
        "-t", str(duration),
        "-c:v", "libx264", "-preset", "veryfast", "-crf", "23",
        "-c:a", "aac", "-b:a", "128k",
        "-movflags", "+faststart",
        str(output),
    ]
    result = subprocess.run(cmd, capture_output=True, text=True)
    if result.returncode != 0 or not output.exists():
        raise RuntimeError("Clip trim fail ho gayi")

    raw_path.unlink(missing_ok=True)
    return output


def download_clip(
    url: str, start_seconds: float, end_seconds: float, work_dir: Path, quality: int = 720
) -> Path:
    if end_seconds <= start_seconds:
        raise ValueError("End time start se baad hona chahiye")

    clip_id = uuid.uuid4().hex[:8]
    duration = end_seconds - start_seconds
    output = work_dir / f"clip_{clip_id}.mp4"

    try:
        video_url, headers = _get_stream(url, quality)
        _ffmpeg_trim_stream(video_url, headers, start_seconds, duration, output)
        return output
    except Exception:
        pass

    section_path = _download_via_sections(url, start_seconds, end_seconds, work_dir, clip_id, quality)
    if section_path:
        return section_path

    return _download_full_then_trim(url, start_seconds, end_seconds, work_dir, clip_id, quality)


def _map_transition(name: str) -> str:
    allowed = {
        "fade", "dissolve", "wipeleft", "wiperight", "slideleft", "slideright",
        "circleopen", "circleclose", "pixelize", "smoothleft", "smoothright",
    }
    return name if name in allowed else "fade"


def _build_xfade_filter(durations: list[float], transition: str, trans_sec: float) -> str:
    if len(durations) == 1:
        return "[0:v]copy[vout];[0:a]copy[aout]"

    parts: list[str] = []
    video_label = "[0:v]"
    audio_label = "[0:a]"
    offset = durations[0] - trans_sec

    for i in range(1, len(durations)):
        out_v = "[vout]" if i == len(durations) - 1 else f"[v{i}]"
        out_a = "[aout]" if i == len(durations) - 1 else f"[a{i}]"
        parts.append(
            f"{video_label}[{i}:v]xfade=transition={transition}:duration={trans_sec}:offset={offset}{out_v}"
        )
        parts.append(f"{audio_label}[{i}:a]acrossfade=d={trans_sec}{out_a}")
        video_label = out_v
        audio_label = out_a
        offset += durations[i] - trans_sec

    return ";".join(parts)


def merge_clips(
    clip_files: list[Path],
    durations: list[float],
    work_dir: Path,
    transition: str = "fade",
    transition_sec: float = 0.6,
) -> Path:
    output = work_dir / f"merged_{uuid.uuid4().hex[:8]}.mp4"
    if len(clip_files) == 1:
        shutil.copy2(clip_files[0], output)
        return output

    ffmpeg = _ffmpeg_exe()

    if transition in ("none", "direct", ""):
        list_file = work_dir / "concat.txt"
        list_file.write_text("\n".join(f"file '{p.resolve()}'" for p in clip_files))
        cmd = [
            str(ffmpeg), "-y", "-f", "concat", "-safe", "0",
            "-i", str(list_file), "-c", "copy", "-movflags", "+faststart", str(output),
        ]
        result = subprocess.run(cmd, capture_output=True, text=True)
        list_file.unlink(missing_ok=True)
        if result.returncode == 0 and output.exists():
            return output

    trans = max(0.3, min(1.5, transition_sec))
    trans_name = _map_transition(transition)
    filter_complex = _build_xfade_filter(durations, trans_name, trans)

    inputs: list[str] = []
    for clip in clip_files:
        inputs.extend(["-i", str(clip)])

    cmd = [
        str(ffmpeg), "-y",
        *inputs,
        "-filter_complex", filter_complex,
        "-map", "[vout]", "-map", "[aout]",
        "-c:v", "libx264", "-preset", "veryfast", "-crf", "22",
        "-c:a", "aac", "-b:a", "128k",
        "-movflags", "+faststart",
        str(output),
    ]
    result = subprocess.run(cmd, capture_output=True, text=True)
    if result.returncode != 0 or not output.exists():
        list_file = work_dir / "concat.txt"
        list_file.write_text("\n".join(f"file '{p.resolve()}'" for p in clip_files))
        cmd = [
            str(ffmpeg), "-y", "-f", "concat", "-safe", "0",
            "-i", str(list_file), "-c", "copy", str(output),
        ]
        result = subprocess.run(cmd, capture_output=True, text=True)
        list_file.unlink(missing_ok=True)
        if result.returncode != 0 or not output.exists():
            raise RuntimeError("Clips merge fail ho gayi")

    return output


def download_clips_combined(
    url: str,
    segments: list[tuple[float, float]],
    work_dir: Path,
    transition: str = "fade",
    transition_sec: float = 0.6,
    quality: int = 720,
) -> Path:
    if not segments:
        raise ValueError("Kam se kam 1 clip select karo")
    if len(segments) > 8:
        raise ValueError("Maximum 8 clips allowed")

    clip_files: list[Path] = []
    durations: list[float] = []

    for i, (start, end) in enumerate(segments):
        if end <= start:
            raise ValueError(f"Option {i + 1}: end start ke baad hona chahiye")
        if end - start > 600:
            raise ValueError(f"Option {i + 1}: max 10 minute")
        clip_files.append(download_clip(url, start, end, work_dir, quality))
        durations.append(end - start)

    total = sum(durations)
    if total > 1800:
        raise ValueError("Total time 30 minute se zyada nahi ho sakti")

    return merge_clips(clip_files, durations, work_dir, transition, transition_sec)


def safe_filename(title: str, max_len: int = 60) -> str:
    cleaned = re.sub(r'[<>:"/\\|?*]', "", title).strip()
    cleaned = re.sub(r"\s+", " ", cleaned)
    return (cleaned[:max_len] or "youtube-clip").strip()


def create_temp_dir() -> Path:
    return Path(tempfile.mkdtemp(prefix="ytcutter_"))


def cleanup_dir(path: Path) -> None:
    if path.exists():
        shutil.rmtree(path, ignore_errors=True)
