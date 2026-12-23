"""客户端编译依赖留在本机，包内只写入自制图标、按钮和商品说明。"""
import json
import os
import struct
import zlib
from pathlib import Path


def client_path(root):
    libs = Path.home() / "Downloads/.minecraft/libraries"
    mods = next(p / "local-only/zjvma-181/multiplayer/mods" for p in root.parents
                if (p / "local-only/zjvma-181/multiplayer/mods").is_dir())
    paths = [libs / "net/neoforged/neoforge/21.1.264/neoforge-21.1.264-client.jar",
             libs / "net/minecraft/client/1.21.1-20240808.144430/client-1.21.1-20240808.144430-srg.jar",
             mods / "ftb-library-neoforge-2101.1.37.jar", mods / "architectury-13.0.11-neoforge.jar"]
    for path in paths:
        if not path.is_file():
            raise FileNotFoundError(path)
    return os.pathsep.join(map(str, paths))


def icon(shop):
    def chunk(key, data):
        return struct.pack(">I", len(data)) + key + data + struct.pack(">I", zlib.crc32(key + data))

    def pixel(x, y):
        a, b = abs(x - 7.5), abs(y - 7.5)
        if shop == "grey" and a < 7 and b < 6:
            return "ffda86ff" if a > 5 or b > 4 or y == 7 or a < 1 else "94572aff"
        if shop == "north" and 1 <= y <= 14 and a < min(6, 15 - y):
            return "b7e1ffff" if a > 4 or y < 3 or a < 1 or y == 6 else "355578ff"
        if shop == "tech" and (24 < a*a+b*b < 42 or min(a, b) < 1):
            return "62ffd4ff"
        return "00000000"

    raw = b"".join(b"\0" + bytes.fromhex("".join(pixel(x, y) for x in range(16))) for y in range(16))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 16, 16, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))


def resources(model):
    files, lang, rows = {}, {}, []
    for i, (key, name) in enumerate(zip(("grey", "north", "tech"), ("格雷商行", "北方兵器", "泰克改枪店"))):
        files[f"assets/greytrade/textures/{key}.png"] = icon(key)
        files[f"assets/greytrade/sidebar_buttons/{key}.json"] = json.dumps({
            "icon": f"greytrade:textures/{key}.png", "sort_index": 1001+i,
            "required_server_mods": ["greytrade"], "click": [f"static_method:greytrade.Sidebar:{key}"]}).encode()
        lang["sidebar_button.greytrade."+key] = name
        lang["sidebar_button.greytrade."+key+".tooltip"] = "打开"+name
    files["assets/greytrade/lang/zh_cn.json"] = json.dumps(lang).encode()
    for group in ("goods", "guns", "ammo", "extended", "attachments", "finds"):
        for q in model[group]:
            info = " ".join(str(q.get(k, "")) for k in ("category", "effect", "note", "desc", "best")).strip()
            if group == "guns":
                info += f" 弹容 {q['capacity']} 穿甲 {q['armor_ignore']} 近伤 {q['near_damage']} 射速 {q['rpm']}"
            if group == "attachments":
                info += " 适配 " + " ".join(q["guns"])
            rows.append("\t".join([q["id"], q["name"], " ".join(info.split())]))
    files["greytrade/catalog/display.tsv"] = "\n".join(rows).encode()
    return files
