"""Check pinned FAST IDs against the current i.mjh.nz directories (Python 3.10+).

Read-only. No video requests, device headers, licence URLs or programme data
are copied into the registry. Pass --offline to reuse a previous download.
"""
import argparse
from collections import Counter
import gzip
import json
from pathlib import Path
import re
import unicodedata
from urllib.request import urlopen

ROOT = Path(__file__).resolve().parents[1]
REGISTRY = ROOT / "app/src/main/assets/fast.tsv"
CACHE = ROOT / ".tools/fast"
DIRECTORIES = {
    "samsungtvplus": ("SamsungTVPlus", "stvp-"),
    "plutotv": ("PlutoTV", "plu-"),
    "roku": ("Roku", "rok-"),
    "plex": ("Plex", "plex-"),
}


def directory(name, offline):
    path = CACHE / (name + ".json.gz")
    if offline:
        raw = path.read_bytes()
    else:
        url = f"https://raw.githubusercontent.com/matthuisman/i.mjh.nz/master/{name}/.channels.json.gz"
        with urlopen(url, timeout=60) as response:
            raw = response.read(16 * 1024**2 + 1)
            if not response.geturl().startswith("https://") or len(raw) > 16 * 1024**2:
                raise ValueError(f"Unexpected response for {name}")
    data = json.loads(gzip.decompress(raw))
    result = {}
    if name in ("Roku", "Plex"):
        for key, row in data["channels"].items():
            for region in (["us"] if name == "Roku" else row["regions"]):
                result[region, key] = row
    else:
        for region, group in data["regions"].items():
            for key, row in group["channels"].items():
                result[region, key] = row
    if not result:
        raise ValueError(f"Empty directory for {name}")
    if not offline:
        CACHE.mkdir(parents=True, exist_ok=True)
        path.write_bytes(raw)
    return result


def title(text):
    name = unicodedata.normalize("NFKC", text).casefold().replace("+", " plus ").replace("&", " and ")
    return re.sub(r"[\W_]+", "", name)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--offline", action="store_true")
    args = parser.parse_args()
    rows = [line.split("\t") for line in REGISTRY.read_text(encoding="utf-8").splitlines()
            if line and not line.startswith("#")]
    for source, (name, prefix) in DIRECTORIES.items():
        channels = directory(name, args.offline)
        counts = Counter()
        for channel, label, _, _, provider, url, *_ in rows:
            if provider != source:
                continue
            market = channel.rsplit(".", 1)[1]
            market = "gb" if market == "uk" else market
            key = url.removeprefix("https://jmp2.uk/" + prefix).removesuffix(".m3u8")
            entry = channels.get((market, key))
            if not entry:
                status = "missing"
            elif entry.get("license_url"):
                status = "DRM"
            elif title(entry["name"]) != title(label):
                status = "review name"
            else:
                status = "matched"
            counts[status] += 1
            if status != "matched":
                print(name, status, channel, key, sep="\t")
        print(name, dict(counts))


if __name__ == "__main__":
    main()
