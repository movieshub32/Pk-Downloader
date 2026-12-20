import json
import os
from yt_dlp import YoutubeDL

AUDIO_EXTS = {"mp3", "m4a", "aac", "ogg", "opus", "wav", "flac", "weba"}


def _codecs(item):
    video = item.get("vcodec")
    audio = item.get("acodec")
    ext = str(item.get("ext") or "").lower()
    video = "unknown" if video in (None, "") else str(video)
    audio = "unknown" if audio in (None, "") else str(audio)
    if video == "unknown" and ext in AUDIO_EXTS and not item.get("height"):
        video = "none"
    return video, audio

def inspect_url(url):
    if not isinstance(url, str) or not url.strip().startswith(("https://", "http://")):
        raise ValueError("Please provide a valid http or https URL")

    options = {
        "quiet": True,
        "no_warnings": True,
        "skip_download": True,
        "noplaylist": True,
        "extract_flat": False,
        "socket_timeout": 20,
        "cachedir": False,
    }

    with YoutubeDL(options) as ydl:
        info = ydl.extract_info(url.strip(), download=False)

    if not info:
        raise RuntimeError("No media information was returned")

    if not info.get("formats") and info.get("entries"):
        info = next((entry for entry in info["entries"] if entry), info)

    formats = []
    for item in info.get("formats") or []:
        if not item.get("url") or str(item.get("ext") or "").lower() == "mhtml":
            continue
        vcodec, acodec = _codecs(item)
        formats.append({
            "format_id": str(item.get("format_id") or ""),
            "ext": str(item.get("ext") or ""),
            "resolution": str(item.get("resolution") or (
                (str(item.get("width")) + "x" + str(item.get("height")))
                if item.get("height") else "audio"
            )),
            "height": item.get("height"),
            "filesize": item.get("filesize") or item.get("filesize_approx"),
            "tbr": item.get("tbr"),
            "abr": item.get("abr"),
            "vcodec": vcodec,
            "acodec": acodec,
            "url": item.get("url"),
        })

    if not formats and info.get("url"):
        ext = str(info.get("ext") or "mp4")
        vcodec, acodec = _codecs({"ext": ext, "vcodec": info.get("vcodec"), "acodec": info.get("acodec"), "height": info.get("height")})
        formats.append({
            "format_id": str(info.get("format_id") or "best"),
            "ext": ext,
            "resolution": str(info.get("resolution") or "unknown"),
            "height": info.get("height"),
            "filesize": info.get("filesize") or info.get("filesize_approx"),
            "tbr": info.get("tbr"),
            "abr": info.get("abr"),
            "vcodec": vcodec,
            "acodec": acodec,
            "url": info.get("url"),
        })

    result = {
        "title": str(info.get("title") or "Untitled media"),
        "duration": info.get("duration"),
        "thumbnail": info.get("thumbnail"),
        "extractor": str(info.get("extractor_key") or info.get("extractor") or "Unknown"),
        "formats": formats,
    }
    return json.dumps(result, ensure_ascii=False)


def download_format(url, format_id, output_template, progress_path=None, control_path=None):
    if not isinstance(url, str) or not url.strip().startswith(("https://", "http://")):
        raise ValueError("Please provide a valid http or https URL")
    if not isinstance(format_id, str) or not format_id.strip():
        raise ValueError("A format must be selected")
    def progress_hook(data):
        if control_path:
            try:
                with open(control_path, "r", encoding="utf-8") as control:
                    command = control.read().strip().lower()
                if command in ("pause", "cancel"):
                    raise RuntimeError("PK_DOWNLOADER_" + command.upper())
            except FileNotFoundError:
                pass
        if not progress_path:
            return
        payload = {
            "status": data.get("status", "downloading"),
            "downloaded": data.get("downloaded_bytes", 0),
            "total": data.get("total_bytes") or data.get("total_bytes_estimate") or 0,
            "speed": data.get("speed") or 0,
            "eta": data.get("eta") or 0,
        }
        temporary = progress_path + ".tmp"
        try:
            with open(temporary, "w", encoding="utf-8") as handle:
                json.dump(payload, handle)
            os.replace(temporary, progress_path)
        except OSError:
            pass

    options = {
        "quiet": True,
        "no_warnings": True,
        "noplaylist": True,
        "socket_timeout": 30,
        "continuedl": True,
        "cachedir": False,
        "format": format_id.strip(),
        "outtmpl": output_template,
        "progress_hooks": [progress_hook],
    }
    with YoutubeDL(options) as ydl:
        info = ydl.extract_info(url.strip(), download=True)
        requested = info.get("requested_downloads") or []
        filepath = requested[0].get("filepath") if requested else None
        if not filepath:
            filepath = ydl.prepare_filename(info)
    return json.dumps({"filepath": filepath, "title": str(info.get("title") or "download")}, ensure_ascii=False)


def download_separate(url, video_format_id, audio_format_id, output_dir, progress_path=None, control_path=None):
    if not isinstance(url, str) or not url.strip().startswith(("https://", "http://")):
        raise ValueError("Please provide a valid http or https URL")

    def make_hook(offset, scale):
        def hook(data):
            if control_path:
                try:
                    with open(control_path, "r", encoding="utf-8") as control:
                        command = control.read().strip().lower()
                    if command in ("pause", "cancel"):
                        raise RuntimeError("PK_DOWNLOADER_" + command.upper())
                except FileNotFoundError:
                    pass
            if not progress_path:
                return
            total = data.get("total_bytes") or data.get("total_bytes_estimate") or 0
            done = data.get("downloaded_bytes", 0)
            fraction = min(1.0, done / total) if total else 0.0
            payload = {
                "status": data.get("status", "downloading"),
                "downloaded": int((offset + fraction * scale) * 100),
                "total": 100,
                "speed": data.get("speed") or 0,
                "eta": data.get("eta") or 0,
            }
            temporary = progress_path + ".tmp"
            try:
                with open(temporary, "w", encoding="utf-8") as handle:
                    json.dump(payload, handle)
                os.replace(temporary, progress_path)
            except OSError:
                pass
        return hook

    def fetch_one(format_id, output_name, offset, scale):
        template = os.path.join(output_dir, output_name + ".%(ext)s")
        options = {
            "quiet": True,
            "no_warnings": True,
            "noplaylist": True,
            "socket_timeout": 30,
            "continuedl": True,
            "format": str(format_id),
            "outtmpl": template,
            "progress_hooks": [make_hook(offset, scale)],
        }
        with YoutubeDL(options) as ydl:
            info = ydl.extract_info(url.strip(), download=True)
            requested = info.get("requested_downloads") or []
            path = requested[0].get("filepath") if requested else None
            if not path:
                path = ydl.prepare_filename(info)
        if not path or not os.path.isfile(path) or os.path.getsize(path) <= 0:
            raise RuntimeError("A separate media stream did not download correctly")
        return path, str(info.get("title") or "download")

    video_path, title = fetch_one(video_format_id, "video-stream", 0.0, 0.5)
    audio_path, _ = fetch_one(audio_format_id, "audio-stream", 0.5, 0.5)
    return json.dumps({"video_path": video_path, "audio_path": audio_path, "title": title}, ensure_ascii=False)
