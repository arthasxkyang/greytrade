"""按整合包静态表生成新箱表到既有权重的映射。"""
import json
from pathlib import Path
import re
import sys

ROOT = Path(__file__).resolve().parents[1]
BASE = ROOT / "outputs/steam-181/grey-trade/data/rolls.tsv"
OUT = ROOT / "src/main/resources/loot_aliases.tsv"
VILLAGE = "minecraft:chests/village/village_"


def profile(key, base):
    room = key.split("/")[-1]
    if key.startswith("integrated_villages:"):
        for village in ("marketstead_village", "minka_village", "mossy_mounds", "airship_village"):
            name = key.split("/")[-2]
            candidate = f"integrated_villages:chests/{village}/{room.replace(name, village)}"
            if candidate in base:
                return candidate
    for pattern, target in (
        ("leatherworker|tannery", VILLAGE + "tannery"),
        ("cartograph|_map$", VILLAGE + "cartographer"),
        ("smith|forge|tool", VILLAGE + "toolsmith"),
        ("weapon|armory|armoury", VILLAGE + "weaponsmith"),
        ("armor|armour", VILLAGE + "armorer"),
        ("fisher", VILLAGE + "fisher"),
        ("library|enchant|books", "minecraft:chests/stronghold_library"),
        ("food|kitchen|farm|butcher|meat|pantry", "nova_structures:chests/food_supply"),
        ("treasure|boss|vault|legendary", "nova_structures:chests/dungeon_5"),
        ("barracks|guard|outpost", "minecraft:chests/pillager_outpost"),
        ("bedroom|house|village|common|trash", VILLAGE + "plains_house"),
    ):
        if re.search(pattern, room):
            return target
    if "village" in key:
        return VILLAGE + "plains_house"
    return "minecraft:chests/simple_dungeon"


def candidates(data):
    for key, types in data["tables"].items():
        group = key.split(":")[1].split("/")[0]
        if group in {"chest", "chests"} or (
            group in {"overworld", "pillagers", "village", "outpost", "loot"}
            and (key in data["refs"] or "minecraft:chest" in types)
        ):
            yield key
        elif (key in data["refs"] or set(types) & {"chest", "minecraft:chest"}) and group not in {
            "spawners", "spawner_projectile", "dispensers", "pots", "maps", "inject", "entity",
            "reward", "fishing", "tavern_quest", "archaeology", "archeology", "archaelogy"
        }:
            raise ValueError(f"需检查新类别 {key}")


def main():
    data = json.loads(Path(sys.argv[1]).read_text("utf8"))
    base = {line.split("\t")[0] for line in BASE.read_text("utf8").splitlines() if "\t\t" in line}
    keys = set(candidates(data))
    if not base <= keys:
        raise ValueError(sorted(base - keys))
    rows = ["table\tprofile"]
    for key in sorted(keys - base):
        target = profile(key, base)
        if target not in base:
            raise ValueError(target)
        rows.append(f"{key}\t{target}")
    result = "\n".join(rows) + "\n"
    print(len(keys), len(rows)-1, "missing", len(data["refs"].keys()-data["tables"].keys()))
    if "--write" in sys.argv:
        OUT.write_text(result, encoding="utf8", newline="\n")
    elif OUT.read_text("utf8") != result:
        raise SystemExit("箱表映射与扫描结果不同")


if __name__ == "__main__":
    main()
