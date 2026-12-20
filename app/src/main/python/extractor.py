import json
import os
from yt_dlp import YoutubeDL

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
    }

    with YoutubeDL(options) as ydl:
        info = ydl.extract_info(url.strip(), download=False)

    if not info:
        raise RuntimeError("No media information was returned")

    formats = []
    for item in info.get("formats") or []:
        if not item.get("url"):
            continue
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
            "vcodec": str(item.get("vcodec") or "none"),
            "acodec": str(item.get("acodec") or "none"),
            "url": item.get("url"),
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
