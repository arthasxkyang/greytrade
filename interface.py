"""生成客户端目录、搜获物模型和像素贴图。"""
import csv
import json
import os
import struct
import zlib
from pathlib import Path

ROOT = Path(__file__).resolve().parent
RES = ROOT / "src/main/resources"
TABLES = ROOT / "outputs/steam-181/grey-trade"


def shop_catalog(model):
    """界面独立呈现档位、适配和起装信息，成交仍须取得服务端报价。"""
    types = model["types"]
    modes = {"auto": "全自动", "semi": "半自动", "burst": "点射"}
    status = {"OPEN": "", "HIDDEN": "隐藏配件，暂停供应", "SPECIAL": "暂无适配的北方枪械",
              "EXPLOSIVE": "爆炸类配件，暂停供应"}
    columns = ("id tab name category tier price qty memory note source ammo rounds pack damage rpm "
               "capacity pierce modes slot fits available iron diamond permits unlock").split()
    entries = {}

    def add(tab, item, **details):
        key = item["id"]
        if key in entries or details.keys() - set(columns):
            raise ValueError("三店商品重复或字段错误 " + key)
        row = dict.fromkeys(columns, "")
        row.update(id=key, tab=tab, name=item["name"], category=item.get("category", types.get(item.get("type"))),
                   tier=f'T{item["tier"]}' if "tier" in item else "", price=item.get("price", 0),
                   qty=item.get("count", 1), memory=item.get("memory", ""), note=item.get("note", ""),
                   rounds=0, pack=0, available=1, iron=0, diamond=0, permits=0, unlock=0)
        row.update(details)
        if not row["category"] or any(any(c in str(v) for c in "\t\r\n") for v in row.values()):
            raise ValueError("三店商品缺少分类或含换行 " + key)
        entries[key] = row

    for item in model["finds"]:
        add("图鉴", item, tier=item["color"], source=item["best"], note=item["desc"])
    for item in model["goods"]:
        add("供货", item)
    bullets = {a["id"]: a for a in model["ammo"]}
    guns = model["guns"]
    for gun in guns:
        ammo = bullets[gun["ammo"]]
        mode = " / ".join(modes[m] for m in gun["modes"])
        if gun["pellets"] > 1:
            mode += f' · 每发 {gun["pellets"]} 枚弹丸'
        # 目录中的近伤已按一整发计算，不能再乘一次弹丸数。
        add("枪械", gun, ammo=ammo["id"], rounds=ammo["count"], pack=gun["price"] + ammo["price"],
            damage=gun["near_damage"], rpm=gun["rpm"], capacity=gun["capacity"] or "背包",
            pierce=f'{gun["armor_ignore"]:.0%}', modes=mode)
    for ammo in bullets.values():
        fits = [g for g in guns if g["ammo"] == ammo["id"]]
        tiers = {}
        for g in fits:
            line = types[g["type"]]
            tiers[line] = max(tiers.get(line, 0), g["tier"])
        note = "、".join(f"{line} T{tier}" for line, tier in tiers.items()) + "，满足任一即可"
        add("弹药", ammo, category="弹药", fits=",".join(g["id"] for g in fits), note=note)
    for cost in model["levels"]:
        line, tier = cost["type"], cost["tier"]
        unlock = sum(g["type"] == line and g["tier"] == tier for g in guns)
        member = dict(cost, id=f"{line.upper()}:{tier}", name=f"{types[line]} T{tier}")
        add("会员", member, iron=cost["iron"], diamond=cost["diamond"], permits=cost["permits"],
            unlock=unlock, note=f"解锁 {unlock} 款枪械")
    for item in model["extended"]:
        add("扩展", item, available=0, note="扩展装备暂停供应")
    with (RES / "tech.tsv").open(encoding="utf8", newline="") as f:
        stock = {key: state for key, _, _, _, state in csv.reader(f, delimiter="\t")}
    for item in model["attachments"]:
        state = stock[item["id"]]
        add("配件", item, available=int(state == "OPEN"), slot=item["slot"], fits=",".join(item["guns"]),
            note=status[state] or item["effect"])

    # 与玩家可见的 CSV 逐件核对，尤其检查起装总价与同名配件的命名空间。
    unchecked = set(entries)
    with (TABLES / "03-北方会员.csv").open(encoding="utf-8-sig", newline="") as f:
        members = [row for row in entries.values() if row["tab"] == "会员"]
        for row, ref in zip(members, csv.DictReader(f), strict=True):
            if (row["category"], row["tier"], row["iron"], row["diamond"], row["permits"], row["unlock"]) != (
                    ref["枪种"], ref["档位"], int(ref["铁锭"]), int(ref["钻石"]), int(ref["许可"]), int(ref["新增枪数"])):
                raise ValueError("北方会员条件不符 " + row["id"])
            unchecked.remove(row["id"])
    for number, key, name, price in [(2, "ID", "商品", "整批G价"), (4, "GunId", "商品", "裸枪G"),
                                     (5, "AmmoId", "弹药", "整批G价"), (6, "ID", "商品", "G价"),
                                     (7, "AttachmentId", "改装件", "单件G价")]:
        with next(TABLES.glob(f"0{number}-*.csv")).open(encoding="utf-8-sig", newline="") as f:
            for ref in csv.DictReader(f):
                row = entries[ref[key]]
                unchecked.remove(ref[key])
                if (row["name"], row["price"]) != (ref[name], int(ref[price])):
                    raise ValueError("三店名称或报价不符 " + ref[key])
                if number == 4 and (row["pack"], row["rounds"], row["ammo"]) != (
                        int(ref["枪加一批G"]), int(ref["一批发数"]), ref["AmmoId"]):
                    raise ValueError("起装报价不符 " + ref[key])
                if number == 7 and row["fits"] != ref["适配GunId"].replace("、", ","):
                    raise ValueError("配件适配表不符 " + ref[key])
    if unchecked:
        raise ValueError("缺少商品明细 " + min(unchecked))
    return "\n".join("\t".join(map(str, row.values())) for row in entries.values()).encode("utf8")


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


def png16(pixel):
    def chunk(key, data):
        return struct.pack(">I", len(data)) + key + data + struct.pack(">I", zlib.crc32(key + data))

    raw = b"".join(b"\0" + bytes.fromhex("".join(pixel(x, y) for x in range(16))) for y in range(16))
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 16, 16, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw)) + chunk(b"IEND", b""))


def icon(shop):
    def pixel(x, y):
        a, b = abs(x - 7.5), abs(y - 7.5)
        if shop == "grey" and a < 7 and b < 6:
            return "ffda86ff" if a > 5 or b > 4 or y == 7 or a < 1 else "94572aff"
        if shop == "north" and 1 <= y <= 14 and a < min(6, 15 - y):
            return "b7e1ffff" if a > 4 or y < 3 or a < 1 or y == 6 else "355578ff"
        if shop == "tech" and (24 < a*a+b*b < 42 or min(a, b) < 1):
            return "62ffd4ff"
        return "00000000"

    return png16(pixel)


PALETTE = {
    "0": "1a1625", "1": "343449", "2": "556782", "3": "849ab1", "4": "bdd6dc", "5": "f5ffef",
    "d": "60342a", "c": "995139", "C": "d0773d", "y": "ec9f36", "Y": "ffdb63", "W": "fff1ae",
    "r": "822439", "R": "dc393b", "P": "ff8972", "o": "42482f", "O": "80824a", "A": "c7bc77",
    "g": "165445", "G": "16935c", "L": "8ee85e", "t": "146073", "T": "18beaf", "U": "8dfff4",
    "b": "203d7b", "B": "3274c9", "H": "76d5ff", "v": "563b88", "V": "b564ed", "F": "efb2ff",
}


def find_texture(rows):
    # 原稿仅画主体，居中并给轮廓和孔洞补一像素暗边。
    w, h = max(map(len, rows)), len(rows)
    if w > 14 or h > 14:
        raise ValueError("搜获物贴图超出 14×14")
    dots = {(x + (16 - w) // 2, y + (16 - h) // 2): PALETTE[c] + "ff"
            for y, row in enumerate(rows) for x, c in enumerate(row) if c != "."}

    def pixel(x, y):
        if (x, y) in dots:
            return dots[x, y]
        if any(p in dots for p in ((x-1, y), (x+1, y), (x, y-1), (x, y+1))):
            return PALETTE["0"] + "ff"
        return "00000000"
    return png16(pixel)


def find_sounds(files, zh, en):
    sounds = {}
    for grade, color in zip(("gray", "green", "blue", "purple", "gold", "red"), "灰绿蓝紫金红"):
        for phase in ("search", "reveal"):
            key = f"{phase}_{grade}"
            subtitle = "subtitles.greytrade." + ("search" if phase == "search" else key)
            zh[subtitle] = "翻找物品" if phase == "search" else f"发现{color}色搜获物"
            en[subtitle] = "Searching" if phase == "search" else f"{grade.title()} find discovered"
            sounds[key] = {"subtitle": subtitle, "sounds": ["greytrade:" + key]}
            path = f"assets/greytrade/sounds/{key}.ogg"
            data = (RES / path).read_bytes()
            if data[:4] != b"OggS" or data[28:40] != b"\x01vorbis\x00\x00\x00\x00\x01":
                raise ValueError("搜获音效须为单声道 Ogg Vorbis " + path)
            files[path] = data
    files["assets/greytrade/sounds.json"] = json.dumps(sounds).encode()


def find_assets(model, files, zh):
    en = {"tooltip.greytrade.find": "%s find · Sell for %s G each",
          "tooltip.greytrade.memory": "+1 %s Memory per item"}
    zh.update({"tooltip.greytrade.find": "%s搜获物 · 每件回收 %s G",
               "tooltip.greytrade.memory": "每件另得 1 点%s记忆"})
    for key, color, name in (("gray", "灰色", "Gray"), ("green", "绿色", "Green"), ("aqua", "蓝色", "Blue"),
                             ("light_purple", "紫色", "Purple"), ("gold", "金色", "Gold"), ("red", "红色", "Red")):
        zh["tooltip.greytrade.grade." + key] = color
        en["tooltip.greytrade.grade." + key] = name
    names = {item["id"]: item["name"] for item in model["finds"]}
    for block in (RES / "finds.pixel").read_text("utf8").strip().split("\n\n"):
        title, *rows = block.splitlines()
        key, english = title.split(" ", 1)
        item = "greytrade:find/" + key
        translation = "item.greytrade.find." + key
        zh[translation] = names.pop(item)
        en[translation] = english
        files[f"assets/greytrade/textures/item/find/{key}.png"] = find_texture(rows)
        files[f"assets/greytrade/models/item/find/{key}.json"] = json.dumps({
            "parent": "minecraft:item/generated", "textures": {"layer0": "greytrade:item/find/" + key}}).encode()
    if names:
        raise ValueError("缺少搜获物贴图 " + min(names))
    find_sounds(files, zh, en)
    files["assets/greytrade/lang/en_us.json"] = json.dumps(en).encode()


def resources(model):
    files, lang, rows = {}, {}, []
    for i, (key, name) in enumerate(zip(("grey", "north", "tech"), ("格雷商行", "北方兵器", "泰克改枪店"))):
        files[f"assets/greytrade/textures/{key}.png"] = icon(key)
        files[f"assets/greytrade/sidebar_buttons/{key}.json"] = json.dumps({
            "icon": f"greytrade:textures/{key}.png", "sort_index": 1001+i,
            "required_server_mods": ["greytrade"], "click": [f"static_method:greytrade.Sidebar:{key}"]}).encode()
        lang["sidebar_button.greytrade."+key] = name
        lang["sidebar_button.greytrade."+key+".tooltip"] = "打开"+name
    find_assets(model, files, lang)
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
    files["greytrade/catalog/shop.tsv"] = shop_catalog(model)
    for path in sorted((RES / "assets/greytrade/textures").rglob("*.png")):
        files[path.relative_to(RES).as_posix()] = path.read_bytes()
    return files
