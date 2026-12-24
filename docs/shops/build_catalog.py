"""从归航贸易结算目录生成独立预览用的只读商品数据。仅使用 Python 标准库。"""
import argparse
import csv
import json
from collections import Counter
from pathlib import Path

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
TABLES = ROOT / "outputs/steam-181/grey-trade"
DATA = TABLES / "data"
RES = ROOT / "src/main/resources"
OUT = HERE / "catalog.js"

MODES = {"semi": "半自动", "auto": "全自动", "burst": "点射"}
SLOTS = {"SCOPE": "瞄具", "MUZZLE": "枪口", "GRIP": "握把",
         "STOCK": "枪托", "LASER": "激光", "EXTENDED_MAG": "弹匣"}
STATUS = {"OPEN": "", "SPECIAL": "暂无适配的北方枪械", "HIDDEN": "隐藏配件，暂停供应",
          "EXPLOSIVE": "爆炸类配件，暂停供应"}
COUNTS = {"finds": 36, "supply": 48, "guns": 78, "ammo": 24, "members": 21, "extras": 9, "parts": 126}


def require(ok, label):
    if not ok:
        raise ValueError("商品目录不符：" + label)


def read_csv(path, delimiter=","):
    with path.open(encoding="utf-8-sig", newline="") as file:
        return list(csv.DictReader(file, delimiter=delimiter))


def record(row, category=None, tier=None, available=True, **fields):
    if tier is None:
        tier = f"T{row['tier']}" if "tier" in row else ""
    return dict(id=row["id"], name=row["name"], price=row["price"], qty=row.get("count", 1),
                category=category or row["category"], tier=tier, available=available,
                note=row.get("note", ""), **fields)


def build():
    model = json.loads((DATA / "market.json").read_text(encoding="utf8"))
    require((model["version"], model["lootVersion"]) == ("0.4", "0.2"), "目录版本")
    types = model["types"]
    finds = [record({**x, "note": x["desc"]}, tier=x["color"], source=x["best"],
                    peak=x["peak"] / 10000, memory=x["memory"]) for x in model["finds"]]
    supply = [record(x) for x in model["goods"]]
    bullets = {x["id"]: x for x in model["ammo"]}
    guns = []
    for item in model["guns"]:
        ammo = bullets[item["ammo"]]
        guns.append(record(
            item, types[item["type"]], line=item["type"], ammoId=ammo["id"], ammoName=ammo["name"],
            pack=item["price"] + ammo["price"], rounds=ammo["count"], damage=item["near_damage"],
            rpm=item["rpm"], capacity=item["capacity"] or "背包", pierce=f'{item["armor_ignore"]:.0%}',
            range=item["first"], modes=" / ".join(MODES[m] for m in item["modes"]), pellets=item["pellets"],
        ))
    ammo = []
    for bullet in bullets.values():
        matching = [g for g in guns if g["ammoId"] == bullet["id"]]
        require(matching, bullet["id"])
        tiers = {}
        for gun in matching:
            tiers[gun["category"]] = max(gun["tier"], tiers.get(gun["category"], ""))
        note = "、".join(f"{name} {tier}" for name, tier in tiers.items()) + "，满足任一即可"
        ammo.append(record({**bullet, "note": note}, "弹药", fits=[g["id"] for g in matching]))

    members = []
    for entry in model["levels"]:
        line, number = entry["type"], entry["tier"]
        tier = f"T{number}"
        category = types[line]
        previous = ("默认" if line == "pistol" else "无") if number == 3 else f"T{number + 1}"
        unlock = sum(g["line"] == line and g["tier"] == tier for g in guns)
        members.append(dict(
            id=f"member:{line}:{tier}", name=f"{category} {tier}", price=0, qty=1,
            category=category, tier=tier, available=True, note=f"解锁 {unlock} 款枪械",
            line=line, iron=entry["iron"], diamond=entry["diamond"], permit=entry["permits"],
            previous=previous, unlock=unlock,
        ))

    extras = [record({**x, "note": "扩展装备暂停供应"}, types[x["type"]], available=False, line=x["type"])
              for x in model["extended"]]
    with (RES / "tech.tsv").open(encoding="utf8", newline="") as file:
        stock = {key: (SLOTS[slot], status) for key, slot, _, _, status in csv.reader(file, delimiter="\t")}
    require(set(stock) == {item["id"] for item in model["attachments"]}, "泰克库存")
    parts = []
    for item in model["attachments"]:
        slot, status = stock[item["id"]]
        require(slot == item["slot"], item["id"])
        require(item["memory"] == ("红", "金", "紫", "")[item["tier"]], item["id"])
        parts.append(record(
            {**item, "note": STATUS[status] or item["note"]}, available=status == "OPEN",
            fits=item["guns"], memory=item["memory"], spec=item["effect"], slot=slot,
        ))
    catalog = dict(finds=finds, supply=supply, guns=guns, ammo=ammo,
                   members=members, extras=extras, parts=parts)
    validate(catalog)
    supplies = read_csv(RES / "supply.tsv", "\t")
    items = {i["id"]: i for group in ("guns", "ammo", "supply", "parts") for i in catalog[group]}
    require(len(supplies) == len(items) == 276 and set(items) == {s["id"] for s in supplies}, "供货目录")
    for row in supplies:
        item = items[row["id"]]
        if row["kind"] == "GUN":
            item["materials"] = {k: int(n) for k, n in (pair.split("=") for pair in row["materials"].split(","))}
        else:
            item.update(qty=int(row["count"]), price=int(row["price"]))
    for gun in guns:
        bullet = items[gun["ammoId"]]
        cost = sum(n * items[k]["price"] // items[k]["qty"] for k, n in gun["materials"].items())
        require(all(items[k]["price"] % items[k]["qty"] == 0 for k in gun["materials"]), gun["id"])
        gun.update(price=cost, pack=cost + bullet["price"], rounds=bullet["qty"])
    return catalog


def validate(catalog):
    require({key: len(group) for key, group in catalog.items()} == COUNTS, "商品数量")
    by_id = {item["id"]: item for group in catalog.values() for item in group}
    require(len(by_id) == sum(COUNTS.values()), "重复 ID")
    require(by_id["greytrade:northern_permit"]["price"] == 300, "许可报价")
    require(sum(p["available"] for p in catalog["parts"]) == 112, "泰克供货数")
    require(all(not p["available"] for p in catalog["extras"]), "北方禁售清单")
    guns = {g["id"] for g in catalog["guns"]}
    ammo = {a["id"] for a in catalog["ammo"]}
    require(guns | ammo == {r["id"] for r in read_csv(RES / "north.tsv", "\t")}, "枪弹样本")
    for part in catalog["parts"]:
        require(set(part["fits"]) <= guns and (part["fits"] or not part["available"]), part["id"])
    columns = {"type": "line", "color": "tier", "permits": "permit"}
    for tsv, group in [("finds", "finds"), ("membership", "members"), ("attachments", "parts")]:
        rows = read_csv(DATA / f"{tsv}.tsv", "\t")
        for source, item in zip(rows, catalog[group], strict=True):
            for name, expected in source.items():
                value = str(item[columns.get(name, name)])
                require(expected == (value.removeprefix("T") if name == "tier" else value), item["id"])

    for num, groups, key, name, price in [
        (2, ("finds", "supply"), "ID", "商品", "整批G价"),
        (4, ("guns",), "GunId", "商品", "裸枪G"),
        (5, ("ammo",), "AmmoId", "弹药", "整批G价"),
        (6, ("extras",), "ID", "商品", "G价"),
        (7, ("parts",), "AttachmentId", "改装件", "单件G价"),
    ]:
        rows = read_csv(next(TABLES.glob(f"0{num}-*.csv")))
        expected = {x["id"] for group in groups for x in catalog[group]}
        require(len(rows) == len(expected) and {row[key] for row in rows} == expected, f"0{num} 商品清单")
        for row in rows:
            item = by_id[row[key]]
            require(item["name"] == row[name] and item["price"] == int(row[price]), item["id"])
            if num == 2:
                require(item["qty"] == int(row["数量"]), item["id"])
            if num == 4:
                require(item["pack"] == int(row["枪加一批G"]) and item["rounds"] == int(row["一批发数"])
                        and item["ammoId"] == row["AmmoId"], item["id"])
            if num == 5:
                require(item["qty"] == int(row["发数"]) and len(item["fits"]) == int(row["适用枪数"]), item["id"])
            if num == 7:
                require(item["spec"] == row["配置特点"]
                        and item["fits"] == list(filter(None, row["适配GunId"].split("、"))), item["id"])
    unlocks = Counter((g["category"], g["tier"]) for g in catalog["guns"])
    for row, member in zip(read_csv(TABLES / "03-北方会员.csv"), catalog["members"], strict=True):
        require((member["category"], member["tier"]) == (row["枪种"], row["档位"])
                and member["unlock"] == int(row["新增枪数"]) == unlocks[row["枪种"], row["档位"]]
                and member["previous"] == row["前置"], member["id"])


def render(catalog):
    def compact(item):
        return json.dumps(item, ensure_ascii=False, separators=(",", ":"), allow_nan=False).replace("<", "\\u003c")
    groups = []
    for key, rows in catalog.items():
        content = ",\n".join("    " + compact(row) for row in rows)
        groups.append(f'  "{key}": [\n{content}\n  ]')
    return "window.CATALOG = {\n" + ",\n".join(groups) + "\n};\n"


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="仅校验目录及已有文件")
    args = parser.parse_args()
    output = render(build())
    if args.check:
        require(OUT.read_text(encoding="utf8") == output, "catalog.js 与源目录不一致")
    else:
        OUT.write_text(output, encoding="utf8", newline="\n")
    print(f"三店目录已核对 {sum(COUNTS.values())} 项，包含暂停供应的 9 件扩展装备和 14 件配件。")
