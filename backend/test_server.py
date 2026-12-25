"""Tests unitarios para ClipSaver backend (server.py)."""

from __future__ import annotations

import os
import sys
import tempfile
import types
import unittest
from pathlib import Path
from unittest import mock

from fastapi import HTTPException

sys.path.insert(0, str(Path(__file__).resolve().parent))
import server  # noqa: E402


class FakeDownloadError(Exception):
    pass


def _make_fake_yt_dlp(info: dict, write_file_ext: str = "mp4", content: bytes = b"video-bytes"):
    class FakeYoutubeDL:
        def __init__(self, opts: dict):
            self.opts = opts

        def __enter__(self):
            return self

        def __exit__(self, *_args):
            return False

        def extract_info(self, url: str, download: bool = False):
            if download:
                outtmpl = self.opts["outtmpl"]
                target_dir = os.path.dirname(outtmpl)
                ext = "mp3" if self.opts.get("postprocessors") else write_file_ext
                Path(target_dir, f"sample.{ext}").write_bytes(content)
            return info

    mod = types.ModuleType("yt_dlp")
    mod.YoutubeDL = FakeYoutubeDL
    mod.utils = types.SimpleNamespace(DownloadError=FakeDownloadError)
    mod.version = types.SimpleNamespace(__version__="2026.12.01")
    return mod


class ClipSaverBackendTests(unittest.TestCase):
    def test_validate_http_url(self):
        self.assertEqual(server._validate_http_url("  https://example.com/v  "), "https://example.com/v")
        for blocked in [
            "ftp://example.com/file.mp4",
            "http://127.0.0.1:8000/secret",
            "http://169.254.169.254/latest/meta-data/",
            "http://192.168.1.1/admin",
            "http://localhost/health",
            "http://printer.local/test",
        ]:
            with self.assertRaises(HTTPException) as ctx:
                server._validate_http_url(blocked)
            self.assertEqual(ctx.exception.status_code, 400)

    def test_extract_formats_with_and_without_ffmpeg(self):
        info = {
            "formats": [
                {"format_id": "1080v", "height": 1080, "vcodec": "avc1", "acodec": "none", "ext": "mp4", "tbr": 2000},
                {"format_id": "720av", "height": 720, "vcodec": "avc1", "acodec": "mp4a", "ext": "mp4", "tbr": 1200},
            ]
        }

        with_ffmpeg = server._extract_formats(info, has_ffmpeg=True)
        resolutions_ff = [f["resolution"] for f in with_ffmpeg]
        self.assertIn("1080p Full HD", resolutions_ff)
        self.assertIn("720p", resolutions_ff)
        self.assertEqual(with_ffmpeg[-1]["id"], "audio_only")
        self.assertEqual(with_ffmpeg[-1]["ext"], "mp3")
        self.assertTrue(with_ffmpeg[-1]["is_audio"])

        no_ffmpeg = server._extract_formats(info, has_ffmpeg=False)
        resolutions_no = [f["resolution"] for f in no_ffmpeg]
        self.assertNotIn("1080p Full HD", resolutions_no)
        self.assertIn("720p", resolutions_no)
        self.assertEqual(no_ffmpeg[-1]["ext"], "m4a")

    def test_cleanup_orphan_temp_dirs(self):
        with tempfile.TemporaryDirectory() as sandbox:
            orphan = Path(sandbox, "clipsaver_abc123")
            keep = Path(sandbox, "other_dir")
            orphan.mkdir()
            keep.mkdir()
            removed = server.cleanup_orphan_temp_dirs(sandbox)
            self.assertEqual(removed, 1)
            self.assertFalse(orphan.exists())
            self.assertTrue(keep.exists())

    def test_verify_api_key(self):
        with mock.patch.object(server, "API_KEY", "secret-123"):
            server._verify_api_key("secret-123")
            with self.assertRaises(HTTPException) as ctx:
                server._verify_api_key("wrong")
            self.assertEqual(ctx.exception.status_code, 401)
            with self.assertRaises(HTTPException):
                server._verify_api_key(None)

        with mock.patch.object(server, "API_KEY", ""):
            server._verify_api_key(None)

    def test_health_endpoint(self):
        data = server.health()
        self.assertEqual(data["status"], "ok")
        self.assertIn("ffmpeg", data)
        self.assertIn("yt_dlp_version", data)
        self.assertIn("auth_required", data)
        self.assertIn("max_concurrent", data)

    def test_resolve_and_download_audio_only(self):
        fake_info = {
            "title": "Mi Video / Prueba",
            "uploader": "Autor Test",
            "duration": 95,
            "thumbnail": "https://example.com/thumb.jpg",
            "formats": [
                {"format_id": "1080", "height": 1080, "vcodec": "avc1", "acodec": "none", "ext": "mp4"},
            ],
        }
        fake_yt_dlp = _make_fake_yt_dlp(fake_info)
        with mock.patch.object(server, "_load_yt_dlp", return_value=fake_yt_dlp), \
             mock.patch.object(server, "_has_ffmpeg", return_value=True):
            resolved = server.resolve_video(server.ResolveRequest(url="https://example.com/video"))
            self.assertEqual(resolved["title"], "Mi Video / Prueba")
            self.assertEqual(resolved["duration_seconds"], 95)
            self.assertTrue(any(f["id"] == "audio_only" for f in resolved["formats"]))

            response = server.download_video(url="https://example.com/video", format_id="audio_only")
            self.assertEqual(response.media_type, "audio/mpeg")
            self.assertTrue(response.filename.endswith(".mp3"))
            # Cleanup via background task
            response.background.func(*response.background.args, **response.background.kwargs)
            self.assertEqual(server._active_downloads, 0)


if __name__ == "__main__":
    unittest.main()
