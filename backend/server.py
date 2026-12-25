"""Backend opcional para ClipSaver basado en FastAPI + yt-dlp.

Incluye:
- Autenticación opcional por API key (variable CLIPSAVER_API_KEY, header X-API-Key).
- Límite de descargas concurrentes (CLIPSAVER_MAX_CONCURRENT, default 3).
- Límite máximo de archivo (CLIPSAVER_MAX_SIZE_MB, default 500 MB).
- Limpieza de directorios temporales huérfanos al iniciar.
- Extracción de solo audio (MP3 con FFmpeg o M4A sin FFmpeg).
- Autodescubrimiento LAN vía UDP (puerto 41234) y código QR en consola.

Uso responsable: pensado únicamente para uso personal, videos propios o
contenido para el que cuentes con permiso. No incluye mecanismos para evadir
CAPTCHAs ni controles de acceso.
"""

from __future__ import annotations

import hmac
import ipaddress
import json
import os
import re
import shutil
import socket
import tempfile
import threading
from contextlib import asynccontextmanager
from pathlib import Path
from typing import Any
from urllib.parse import quote, urlparse

from fastapi import Depends, FastAPI, Header, HTTPException, Query
from fastapi.middleware.cors import CORSMiddleware
from fastapi.responses import FileResponse
from pydantic import BaseModel
from starlette.background import BackgroundTask

APP_VERSION = "1.1.0"
DISCOVERY_PORT = 41234
DISCOVERY_MESSAGE = b"CLIPSAVER_DISCOVER"

API_KEY = os.getenv("CLIPSAVER_API_KEY", "").strip()
SERVER_PORT = int(os.getenv("CLIPSAVER_PORT", "8000"))
MAX_CONCURRENT = max(1, int(os.getenv("CLIPSAVER_MAX_CONCURRENT", "3")))
MAX_SIZE_MB = max(1, int(os.getenv("CLIPSAVER_MAX_SIZE_MB", "500")))
MAX_SIZE_BYTES = MAX_SIZE_MB * 1024 * 1024
_RAW_CORS = os.getenv("CLIPSAVER_CORS_ORIGINS", "*").strip()
CORS_ORIGINS = [o.strip() for o in _RAW_CORS.split(",") if o.strip()] or ["*"]

_download_semaphore = threading.BoundedSemaphore(MAX_CONCURRENT)
_active_lock = threading.Lock()
_active_downloads = 0
_discovery_stop = threading.Event()
_discovery_thread: threading.Thread | None = None


def _load_yt_dlp() -> Any:
    try:
        import yt_dlp  # type: ignore

        return yt_dlp
    except ImportError as exc:
        raise HTTPException(
            status_code=503,
            detail="yt-dlp no está instalado en el servidor. Ejecuta: pip install -r requirements.txt",
        ) from exc


def _get_yt_dlp_version() -> str:
    try:
        import yt_dlp  # type: ignore

        return str(getattr(getattr(yt_dlp, "version", None), "__version__", "unknown"))
    except Exception:
        return "not-installed"


def _has_ffmpeg() -> bool:
    return shutil.which("ffmpeg") is not None


def _get_local_ip() -> str:
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(("8.8.8.8", 80))
            return s.getsockname()[0]
    except OSError:
        return "127.0.0.1"


def _cleanup_dir(path: str) -> None:
    shutil.rmtree(path, ignore_errors=True)


def cleanup_orphan_temp_dirs(base_temp_dir: str | None = None) -> int:
    root = Path(base_temp_dir or tempfile.gettempdir())
    removed = 0
    if not root.exists():
        return 0
    for entry in root.iterdir():
        if entry.is_dir() and entry.name.startswith("clipsaver_"):
            shutil.rmtree(entry, ignore_errors=True)
            removed += 1
    return removed


def _release_download_slot(temp_dir: str) -> None:
    global _active_downloads
    _cleanup_dir(temp_dir)
    with _active_lock:
        _active_downloads = max(0, _active_downloads - 1)
    _download_semaphore.release()


def _verify_api_key(x_api_key: str | None = Header(default=None, alias="X-API-Key")) -> None:
    if not API_KEY:
        return
    if not x_api_key or not hmac.compare_digest(x_api_key.strip(), API_KEY):
        raise HTTPException(status_code=401, detail="API Key inválida o faltante (header X-API-Key).")


def _validate_http_url(url: str) -> str:
    cleaned = url.strip()
    parsed = urlparse(cleaned)
    if parsed.scheme not in {"http", "https"} or not parsed.netloc:
        raise HTTPException(
            status_code=400,
            detail="La URL debe comenzar por http:// o https:// y ser válida.",
        )

    host = (parsed.hostname or "").strip().lower().rstrip(".")
    if not host:
        raise HTTPException(status_code=400, detail="La URL no contiene un host válido.")

    if host in {"localhost", "metadata.google.internal"} or host.endswith(".local"):
        raise HTTPException(status_code=400, detail="Host local/interno no permitido por seguridad.")

    try:
        ip = ipaddress.ip_address(host)
    except ValueError:
        ip = None

    if ip is not None and (
        ip.is_private
        or ip.is_loopback
        or ip.is_link_local
        or ip.is_reserved
        or ip.is_multicast
        or ip.is_unspecified
    ):
        raise HTTPException(status_code=400, detail="Dirección IP privada o reservada no permitida por seguridad.")

    return cleaned


def _sanitize_filename(name: str, max_length: int = 60) -> str:
    cleaned = re.sub(r'[\\/:*?"<>|\r\n\t]+', " ", name)
    cleaned = re.sub(r"\s+", " ", cleaned).strip().strip(".")
    if not cleaned:
        return "video"
    return cleaned[:max_length].strip()


def _extract_formats(info: dict[str, Any], has_ffmpeg: bool) -> list[dict[str, Any]]:
    formats_out: list[dict[str, Any]] = [
        {
            "id": "best",
            "label": "Mejor calidad disponible (hasta Full HD)",
            "resolution": "Auto (Full HD)",
            "ext": "mp4",
            "file_size_bytes": None,
            "is_audio": False,
        }
    ]

    raw_formats = info.get("formats") or []
    best_by_height: dict[int, dict[str, Any]] = {}

    for fmt in raw_formats:
        vcodec = fmt.get("vcodec")
        if not vcodec or vcodec == "none":
            continue

        height = fmt.get("height")
        if not isinstance(height, int) or height <= 0:
            continue

        has_audio = bool(fmt.get("acodec") and fmt.get("acodec") != "none")
        if not has_ffmpeg and not has_audio:
            continue

        ext = (fmt.get("ext") or "mp4").lower()
        filesize = fmt.get("filesize") or fmt.get("filesize_approx")
        tbr = fmt.get("tbr") or 0

        existing = best_by_height.get(height)
        is_mp4 = 1 if ext == "mp4" else 0
        existing_score = (
            (1 if existing and existing["ext"] == "mp4" else 0),
            (1 if existing and existing["has_audio"] else 0),
            (existing["tbr"] if existing else 0),
        )
        candidate_score = (is_mp4, 1 if has_audio else 0, tbr)

        if existing is None or candidate_score > existing_score:
            best_by_height[height] = {
                "format_id": str(fmt.get("format_id")),
                "height": height,
                "ext": "mp4" if has_ffmpeg else ext,
                "file_size_bytes": int(filesize) if isinstance(filesize, (int, float)) and filesize > 0 else None,
                "has_audio": has_audio,
                "tbr": tbr,
            }

    for height in sorted(best_by_height.keys(), reverse=True):
        entry = best_by_height[height]
        res_label = f"{height}p Full HD" if height >= 1080 else f"{height}p"
        selector = (
            f"bestvideo[height<={height}][ext=mp4]+bestaudio[ext=m4a]/best[height<={height}][ext=mp4]/best[height<={height}]"
            if has_ffmpeg
            else entry["format_id"]
        )
        formats_out.append(
            {
                "id": selector,
                "label": f"{res_label} ({entry['ext'].upper()})",
                "resolution": res_label,
                "ext": entry["ext"],
                "file_size_bytes": entry["file_size_bytes"],
                "is_audio": False,
            }
        )

    audio_ext = "mp3" if has_ffmpeg else "m4a"
    formats_out.append(
        {
            "id": "audio_only",
            "label": f"Solo audio ({audio_ext.upper()})",
            "resolution": "Solo audio",
            "ext": audio_ext,
            "file_size_bytes": None,
            "is_audio": True,
        }
    )

    return formats_out


def _run_lan_discovery_responder(server_url: str) -> None:
    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    try:
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        sock.bind(("0.0.0.0", DISCOVERY_PORT))
        sock.settimeout(0.5)
        reply = json.dumps(
            {
                "url": server_url,
                "auth_required": bool(API_KEY),
                "version": APP_VERSION,
            }
        ).encode("utf-8")

        while not _discovery_stop.is_set():
            try:
                data, addr = sock.recvfrom(1024)
            except socket.timeout:
                continue
            except OSError:
                break
            if data.strip() == DISCOVERY_MESSAGE:
                try:
                    sock.sendto(reply, addr)
                except OSError:
                    pass
    except OSError as exc:
        print(f"[ClipSaver] Aviso: autodescubrimiento UDP deshabilitado ({exc})")
    finally:
        sock.close()


def _print_startup_banner(server_url: str) -> None:
    deep_link = f"clipsaver://connect?url={quote(server_url, safe='')}"
    if API_KEY:
        deep_link += f"&key={quote(API_KEY, safe='')}"

    print("=" * 60)
    print(f"ClipSaver Backend v{APP_VERSION}")
    print(f"URL local:       {server_url}")
    print(f"yt-dlp:          {_get_yt_dlp_version()}")
    print(f"FFmpeg:          {'SI (Full HD / MP3 listos)' if _has_ffmpeg() else 'NO (calidad progresiva / M4A)'}")
    print(f"API Key:         {'ACTIVA (header X-API-Key)' if API_KEY else 'desactivada'}")
    print(f"Concurrencia:    máx. {MAX_CONCURRENT} descargas simultáneas")
    print(f"Tamaño máx.:     {MAX_SIZE_MB} MB por archivo")
    print(f"Deep link QR:    {deep_link}")
    try:
        import qrcode  # type: ignore

        qr = qrcode.QRCode(border=1)
        qr.add_data(deep_link)
        qr.make(fit=True)
        print("\nEscanea este QR con tu móvil para conectar ClipSaver:")
        qr.print_ascii(invert=True)
    except ImportError:
        print("(Instala 'qrcode' para ver el código QR directamente en consola)")
    print("=" * 60)


@asynccontextmanager
async def lifespan(_app: FastAPI):
    global _discovery_thread
    cleaned = cleanup_orphan_temp_dirs()
    if cleaned:
        print(f"[ClipSaver] Limpiados {cleaned} directorio(s) temporal(es) huérfano(s).")

    local_url = f"http://{_get_local_ip()}:{SERVER_PORT}"
    _discovery_stop.clear()
    _discovery_thread = threading.Thread(
        target=_run_lan_discovery_responder,
        args=(local_url,),
        daemon=True,
    )
    _discovery_thread.start()
    _print_startup_banner(local_url)
    try:
        yield
    finally:
        _discovery_stop.set()
        if _discovery_thread is not None:
            _discovery_thread.join(timeout=1.5)


app = FastAPI(title="ClipSaver Companion Backend", version=APP_VERSION, lifespan=lifespan)

app.add_middleware(
    CORSMiddleware,
    allow_origins=CORS_ORIGINS,
    allow_credentials=False,
    allow_methods=["*"],
    allow_headers=["*"],
)


class ResolveRequest(BaseModel):
    url: str


@app.get("/health")
def health() -> dict[str, Any]:
    with _active_lock:
        active = _active_downloads
    return {
        "status": "ok",
        "version": APP_VERSION,
        "ffmpeg": _has_ffmpeg(),
        "yt_dlp_version": _get_yt_dlp_version(),
        "auth_required": bool(API_KEY),
        "max_concurrent": MAX_CONCURRENT,
        "max_size_mb": MAX_SIZE_MB,
        "active_downloads": active,
    }


@app.post("/api/resolve", dependencies=[Depends(_verify_api_key)])
def resolve_video(payload: ResolveRequest) -> dict[str, Any]:
    url = _validate_http_url(payload.url)
    yt_dlp = _load_yt_dlp()
    has_ffmpeg = _has_ffmpeg()

    ydl_opts: dict[str, Any] = {
        "quiet": True,
        "no_warnings": True,
        "skip_download": True,
        "noplaylist": True,
    }

    try:
        with yt_dlp.YoutubeDL(ydl_opts) as ydl:
            info = ydl.extract_info(url, download=False)
    except yt_dlp.utils.DownloadError as exc:
        raise HTTPException(
            status_code=422,
            detail=f"No se pudo analizar el enlace con yt-dlp: {exc}",
        ) from exc
    except Exception as exc:
        raise HTTPException(
            status_code=500,
            detail=f"Error inesperado al analizar el video: {exc}",
        ) from exc

    if not info:
        raise HTTPException(status_code=404, detail="No se encontró información del video.")

    duration = info.get("duration")
    return {
        "title": info.get("title") or "Video sin título",
        "author": info.get("uploader") or info.get("creator") or info.get("channel") or "Autor desconocido",
        "duration_seconds": int(duration) if isinstance(duration, (int, float)) else None,
        "thumbnail_url": info.get("thumbnail"),
        "formats": _extract_formats(info, has_ffmpeg=has_ffmpeg),
    }


@app.get("/api/download", dependencies=[Depends(_verify_api_key)])
def download_video(
    url: str = Query(..., description="URL del video a descargar"),
    format_id: str | None = Query(default=None, description="Identificador de formato o audio_only"),
) -> FileResponse:
    global _active_downloads
    valid_url = _validate_http_url(url)
    yt_dlp = _load_yt_dlp()
    has_ffmpeg = _has_ffmpeg()

    if not _download_semaphore.acquire(blocking=False):
        raise HTTPException(
            status_code=429,
            detail=f"El servidor está ocupado ({MAX_CONCURRENT} descargas activas). Intenta en unos segundos.",
        )

    with _active_lock:
        _active_downloads += 1

    temp_dir = tempfile.mkdtemp(prefix="clipsaver_")
    slot_handed_off = False

    try:
        is_audio = format_id == "audio_only"
        out_template = os.path.join(temp_dir, "%(title).60s.%(ext)s")
        ydl_opts: dict[str, Any] = {
            "quiet": True,
            "no_warnings": True,
            "noplaylist": True,
            "outtmpl": out_template,
            "max_filesize": MAX_SIZE_BYTES,
        }

        if is_audio:
            ydl_opts["format"] = "bestaudio/best"
            if has_ffmpeg:
                ydl_opts["postprocessors"] = [
                    {
                        "key": "FFmpegExtractAudio",
                        "preferredcodec": "mp3",
                        "preferredquality": "192",
                    }
                ]
        elif format_id and format_id != "best":
            if not re.fullmatch(r"[A-Za-z0-9_+=/<>\[\]\-.,]+", format_id):
                raise HTTPException(status_code=400, detail="Identificador de formato no válido.")
            ydl_opts["format"] = format_id
            if has_ffmpeg:
                ydl_opts["merge_output_format"] = "mp4"
        elif has_ffmpeg:
            ydl_opts["format"] = "bestvideo[ext=mp4]+bestaudio[ext=m4a]/best[ext=mp4]/best"
            ydl_opts["merge_output_format"] = "mp4"
        else:
            ydl_opts["format"] = "best[ext=mp4]/best"

        try:
            with yt_dlp.YoutubeDL(ydl_opts) as ydl:
                info = ydl.extract_info(valid_url, download=True)
                title = _sanitize_filename((info or {}).get("title") or "video")
        except yt_dlp.utils.DownloadError as exc:
            raise HTTPException(
                status_code=422,
                detail=f"No se pudo descargar el archivo: {exc}",
            ) from exc

        files = [p for p in Path(temp_dir).iterdir() if p.is_file()]
        if not files:
            raise HTTPException(status_code=500, detail="El archivo descargado no fue generado.")

        target_file = max(files, key=lambda p: p.stat().st_size)
        if target_file.stat().st_size > MAX_SIZE_BYTES:
            raise HTTPException(
                status_code=413,
                detail=f"El archivo supera el límite máximo configurado ({MAX_SIZE_MB} MB).",
            )

        ext = target_file.suffix.lstrip(".").lower() or ("mp3" if is_audio and has_ffmpeg else "mp4")
        media_type = {
            "mp4": "video/mp4",
            "webm": "video/webm",
            "mov": "video/quicktime",
            "mkv": "video/x-matroska",
            "mp3": "audio/mpeg",
            "m4a": "audio/mp4",
            "ogg": "audio/ogg",
            "opus": "audio/ogg",
            "wav": "audio/wav",
        }.get(ext, "application/octet-stream")

        download_name = f"{title}.{ext}"
        slot_handed_off = True
        return FileResponse(
            path=str(target_file),
            media_type=media_type,
            filename=download_name,
            background=BackgroundTask(_release_download_slot, temp_dir),
        )
    finally:
        if not slot_handed_off:
            _release_download_slot(temp_dir)


if __name__ == "__main__":
    import uvicorn

    uvicorn.run("server:app", host="0.0.0.0", port=SERVER_PORT, reload=False)
