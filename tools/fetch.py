"""Fetch fresh iptv-org data for the Gradle snapshot task (Python 3.10+)."""
import concurrent.futures
import json
from pathlib import Path
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / ".tools" / "data"
FILES = ["channels", "feeds", "streams", "blocklist", "subdivisions", "cities", "logos"]


def fetch(name):
    with urllib.request.urlopen(f"https://iptv-org.github.io/api/{name}.json", timeout=90) as response:
        raw = response.read(32 * 1024 * 1024)
    rows = json.loads(raw)
    if not isinstance(rows, list) or not rows:
        raise ValueError(f"Bad response for {name}")
    (DATA / f"{name}.json").write_bytes(raw)
    print(name, len(rows))


if __name__ == "__main__":
    DATA.mkdir(parents=True, exist_ok=True)
    with concurrent.futures.ThreadPoolExecutor(3) as pool:
        list(pool.map(fetch, FILES))
    url = "https://cdn.jsdelivr.net/gh/Free-TV/IPTV@master/playlist.m3u8"
    with urllib.request.urlopen(url, timeout=60) as response:
        playlist = response.read(4 * 1024 * 1024)
    if not playlist.startswith(b"#EXTM3U"):
        raise ValueError("Invalid Free-TV playlist")
    (DATA / "free.m3u").write_bytes(playlist)
    with urllib.request.urlopen("https://nexonic-technologies.github.io/nexonic-iptv/playlists/all.m3u", timeout=60) as response:
        playlist = response.read(8 * 1024 * 1024)
    if not playlist.startswith(b"#EXTM3U"):
        raise ValueError("Invalid Nexonic playlist")
    (DATA / "nexonic.m3u").write_bytes(playlist)
    for name, url in {
        "kodi": "https://raw.githubusercontent.com/jnk22/kodinerds-iptv/master/iptv/kodi/kodi_tv.m3u",
        "index": "https://iptv-org.github.io/iptv/index.m3u",
        "public": "https://raw.githubusercontent.com/freecasthub/public-iptv/main/playlist.m3u",
    }.items():
        with urllib.request.urlopen(url, timeout=60) as response:
            playlist = response.read(16 * 1024 * 1024)
        if not playlist.startswith(b"#EXTM3U"):
            raise ValueError(f"Invalid {name} playlist")
        (DATA / f"{name}.m3u").write_bytes(playlist)
