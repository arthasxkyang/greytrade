"""Inventory static loot tables and LootTable references from the server root."""
import collections
import gzip
import io
import json
from pathlib import Path
import re
from zipfile import ZipFile

tables = collections.defaultdict(set)
refs = collections.Counter()
counts = collections.Counter()


def scan(name, read):
    if name.endswith(".jar"):
        archive(io.BytesIO(read()))
        return
    m = re.search(r"(?:^|/)data/([\w.-]+)/loot_table/(.+)\.json$", name)
    if m:
        key = ":".join(m.groups())
        try:
            kind = json.loads(read().decode("utf-8-sig")).get("type", "-")
        except ValueError:
            kind = "invalid"
        tables[key].add(kind)
    elif name.endswith(".nbt"):
        raw = read()
        if raw.startswith(b"\x1f\x8b"):
            raw = gzip.decompress(raw)
        counts["nbt"] += 1
        for match in re.finditer(rb"\x08\x00\x09LootTable(..)", raw, re.S):
            n = int.from_bytes(match[1], "big")
            key = raw[match.end():match.end()+n].decode("utf8")
            refs[key if ":" in key else "minecraft:" + key] += 1


def archive(path):
    counts["archives"] += 1
    with ZipFile(path) as z:
        for name in z.namelist():
            scan(name, lambda: z.read(name))


if __name__ == "__main__":
    for path in Path("libraries/net/minecraft/server").rglob("*-unpacked.jar"):
        archive(path)
    for root in ("mods", "world/datapacks", "moonlight-global-datapacks",
                 "kubejs", "config/flyhigher_datapack", "dynamic-data-pack-cache"):
        for path in Path(root).rglob("*"):
            if path.is_file():
                if path.suffix in (".jar", ".zip"):
                    archive(path)
                else:
                    scan(path.as_posix(), path.read_bytes)
    print(json.dumps(dict(counts=counts, tables={k: sorted(v) for k, v in tables.items()}, refs=refs)))
