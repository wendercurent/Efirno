"""Optional offline logos for frequently selected channels. Uses provider files as-is."""
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path
import json
import re
import struct
import subprocess
from urllib.parse import urlsplit

ROOT = Path(__file__).resolve().parents[1]
DATA = ROOT / ".tools/data"
ASSETS = ROOT / "app/src/main/assets/brands"
WANTED = """RussiaK Russia24 ChannelOne Russia1 Carousel Mir RBKTV Samara24 SamaraGIS OTR
GuberniaSamara Tolyatti24 MatchTV NTV STS TNT 5Kanal RENTV TVCentr Domashniy MuzTV TV3
2x2 1HDMusicTelevision 360 78 8Kanal""".split()
hosts = {"i.imgur.com", "upload.wikimedia.org", "samaragis.ru", "www.tricolor.ru", "i.ibb.co"}
sources = {name + ".ru": [] for name in WANTED}

for record in json.loads((DATA / "logos.json").read_text(encoding="utf-8")):
    if record["channel"] in sources and record["in_use"] and record["format"] == "PNG":
        sources[record["channel"]].append(record["url"])

for row in (DATA / "free.m3u").read_text(encoding="utf-8").splitlines():
    attrs = dict(re.findall(r'tvg-(\w+)="([^"]+)"', row))
    if attrs.get("id") in sources and attrs.get("logo", "").endswith(".png"):
        sources[attrs["id"]].append(attrs["logo"])


def download(item):
    key, urls = item
    target = ASSETS / (key + ".png")
    if target.exists():
        return
    for url in dict.fromkeys(urls):
        if urlsplit(url).hostname not in hosts or not url.startswith("https://"):
            continue
        result = subprocess.run(["curl", "--max-time", "22", "--max-filesize", "250000",
                                 "--proto", "=https", "-fsS", url], capture_output=True)
        data = result.stdout
        if result.returncode or not data.startswith(b"\x89PNG\r\n\x1a\n"):
            continue
        w, h = struct.unpack(">II", data[16:24])
        if (w, h) == (161, 81) or not (32 <= w <= 2400 and 24 <= h <= 2400):
            continue
        target.write_bytes(data)
        print(key, url, w, h, flush=True)
        return
    print(key, "network fallback", flush=True)


ASSETS.mkdir(parents=True, exist_ok=True)
with ThreadPoolExecutor(5) as pool:
    list(pool.map(download, sources.items()))
