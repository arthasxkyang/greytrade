"""泰克改枪店。以性能数据 ID 定价，以完整配件 ID 交付。"""
from collections import Counter
import math

CATEGORIES = dict(scope="瞄具", muzzle="枪口", grip="握把", stock="枪托", laser="激光", extended_mag="弹匣")
MEMORY = {0:"红", 1:"金", 2:"紫", 3:""}
# 同一行是同一价格。按游戏配置中的功能、收益和代价手工分档。
PRICES = {
    3: {
        16: "create_armorer:sight_simple sight_okp7",
        20: "sight_coyote 1001:sight_coyote create_armorer:sight_standard sight_p90",
        24: "sight_deltapoint_pistol sight_deltapoint_rifle sight_fastfire_pistol sight_fastfire_rifle "
            "grip_td stock_m4ss 1001:scope_create2x",
        28: "sight_t1 sight_t2 sight_srs_02 sight_uh1 light_extended_mag_1 "
            "grip_cobra grip_magpul_afg_2 oem_stock_light stock_carbon_bone_c5",
        32: "sight_sro_dot sight_552 sight_exp3 laser_nightstick extended_mag_1 shotgun_extended_mag_1 "
            "create_armorer:extended_mag_ca_1 bayonet_6h3 grip_rk0 stock_moe",
        36: "sight_rmr_dot sniper_extended_mag_1 bayonet_m9 grip_osovets_black grip_rk6 "
            "create_armorer:grip_wooden create_armorer:sight_reflex stock_ripstock",
        40: "scope_retro_2x scope_aug_default muzzle_choke_sg stock_sba3",
    },
    2: {
        48: "sight_acro_pistol sight_pk06_pistol sight_pk06_rifle grip_vertical_talon "
            "create_armorer:grip_shaft light_extended_mag_2 scope_acog_ta31",
        52: "sight_acro_rifle scope_qmk152 scope_98k muzzle_brake_cthulhu laser_peq15 stock_ak12",
        56: "scope_contender extended_mag_2 shotgun_extended_mag_2 laser_compact "
            "create_armorer:extended_mag_ca_2 muzzle_brake_cyclone_d2 stock_tactical_spas_12",
        60: "muzzle_brake_trex 1001:scope_create3x create_armorer:sight_medium_distance "
            "muzzle_silencer_mirage oem_stock_tactical grip_cqr",
        64: "sniper_extended_mag_2 muzzle_compensator_trident muzzle_brake_pioneer stock_hk_slim_line "
            "stock_tactical_ar grip_se_5",
        68: "muzzle_brake_mastiff_sg grip_vertical_military muzzle_silencer_ptilopsis scope_elcan_4x",
        72: "scope_hamr scope_1873_6x stock_heavy_spas_12 oem_stock_heavy "
            "create_armorer:muzzle_refit_iron_spike create_armorer:muzzle_refit_energy_blade",
        76: "muzzle_silencer_phantom_s1 grip_rk1_b25u create_armorer:muzzle_refit_brass_retractor",
        80: "muzzle_silencer_ursus muzzle_silencer_knight_qd deagle_golden_long_barrel",
    },
    1: {
        96: "light_extended_mag_3 scope_lpvo_1_6",
        104: "extended_mag_3 shotgun_extended_mag_3 create_armorer:extended_mag_ca_3",
        112: "sniper_extended_mag_3 laser_lopro create_armorer:scope_telephoto",
        120: "1001:scope_create8x grip_vertical_ranger create_armorer:grip_gantry_shaft",
        128: "scope_scout scope_vudu muzzle_silencer_sg",
        136: "muzzle_silencer_wraith laser_peq6",
        144: "ammo_mod_hp ammo_mod_fmj create_armorer:muzzle_refit_bigger_cylinder",
        152: "ammo_mod_slug ammo_mod_i create_armorer:muzzle_refit_lava_perfusion_bottle",
        176: "muzzle_brake_timeless50 create_armorer:muzzle_refit_ap_grenade",
        192: "create_armorer:refit_blasting_protocol",
    },
    0: {
        240: "stock_militech_b5",
        280: "muzzle_silencer_vulture",
        320: "scope_mk5hd",
        360: "ammo_mod_he",
    },
}

SPECIAL = {
    "tacz:ammo_mod_fmj": "按原值提高穿甲，伤害 ×0.9",
    "tacz:ammo_mod_he": "启用爆炸，射速 ×0.85，爆头倍率改为 1",
    "tacz:ammo_mod_hp": "伤害 ×1.3，穿甲 ×0.5",
    "tacz:ammo_mod_i": "点燃目标，伤害 ×1.1，穿甲 ×0.8",
    "tacz:ammo_mod_slug": "瞄准散布 ×0.04，伤害 ×0.9",
    "create_armorer:muzzle_refit_ap_grenade": "穿甲 +0.25，爆炸半径 −3，含方块破坏标记",
    "create_armorer:refit_blasting_protocol": "启用爆炸，含方块破坏标记",
    "create_armorer:muzzle_refit_lava_perfusion_bottle": "点燃目标，爆头加成 +0.2，射速 −120",
    "create_armorer:muzzle_refit_brass_retractor": "瞄准散布 −1，增加近战攻击和穿甲",
    "create_armorer:muzzle_refit_bigger_cylinder": "射速 +120，伤害 +1，双向后坐 ×2",
    "tacz:muzzle_brake_timeless50": "纵向后坐 ×0.35，横向后坐 ×0.75，腰射散布 ×0.6",
    "tacz:muzzle_silencer_vulture": "消音，爆头加成 +0.25，双向减后坐，开镜 +90 ms",
    "tacz:stock_militech_b5": "纵向后坐 ×0.68，横向后坐 ×0.6，开镜耗时 ×1.1",
    "tacz:laser_peq6": "爆头加成 +0.25，腰射和瞄准散布 ×0.5，开镜 +70 ms",
}


def describe(row):
    key = row["data_id"].removesuffix("_data")
    if key in SPECIAL:
        return SPECIAL[key]
    x = row["stats"]
    facts = []
    if row["zoom"]:
        facts.append("倍率 " + " / ".join(f"{v:g}×" for v in row["zoom"]))
    if "extended_mag_level" in x:
        facts.append(f"扩容 {x['extended_mag_level']} 级，容量随枪型变化")
    if "silence" in x:
        facts.append("消音")
    if "melee" in x and row["type"] == "muzzle":
        facts.append(f"近战伤害 {x['melee']['damage']:g}")
    for name, modifier in (("爆头加成", x.get("head_shot")), ("有效射程", x.get("effective_range")),
                           ("纵向后坐", x.get("recoil",{}).get("pitch")),
                           ("横向后坐", x.get("recoil",{}).get("yaw")),
                           ("瞄准散布", x.get("aim_inaccuracy")), ("腰射散布", x.get("inaccuracy"))):
        if modifier:
            value = f"×{modifier['multiplier']:g}" if "multiplier" in modifier else f"{modifier['addend']:+g}"
            facts.append(name + " " + value)
    if "ads" in x:
        ads = x["ads"]
        facts.append(f"开镜耗时 ×{ads['multiplier']:g}" if "multiplier" in ads
                     else f"开镜 {ads['addend']*1000:+g} ms")
    assert facts, key
    return "，".join(facts)


def catalog(source):
    costs = {}
    for tier, bands in PRICES.items():
        for price, ids in bands.items():
            for name in ids.split():
                key = (name if ":" in name else "tacz:"+name) + "_data"
                assert key not in costs, key
                costs[key] = (tier, price)
    rows = source["attachments"]
    ids = {r["data_id"] for r in rows}
    assert costs.keys() == ids, sorted(ids ^ costs.keys())
    out = []
    for row in rows:
        tier, price = costs[row["data_id"]]
        category = "弹药改装" if row["id"].startswith("tacz:ammo_mod_") else CATEGORIES[row["type"]]
        note = ""
        if row["builtin"]:
            note = "隐藏内置瞄具，需验证能否单独装卸"
        elif row["hidden"]:
            note = "隐藏配件，无独立配方"
        elif row["wrench"]:
            note = "仅适配机械扳手，不适配北方枪械"
        elif not row["guns"]:
            note = "未找到适配对象" + ("，与 TaCZ 同名件共用数据" if row["id"].startswith("1001:") else "")
        elif not row["recipe"]:
            note = "无独立配方，需验证能否单独发放"
        elif row["stats"].get("explosion",{}).get("destroy_block"):
            note = "需验证方块保护设置"
        name = row["name"]
        if row["type"] == "extended_mag" and category == "弹匣" and row["id"].startswith("tacz:"):
            name += " · " + "ⅠⅡⅢ"[row["stats"]["extended_mag_level"]-1]
        if row["data_id"].split(":")[0] != row["id"].split(":")[0]:
            name += " · 1001"
        out.append(dict(id=row["id"], name=name, category=category, slot=CATEGORIES[row["type"]],
                        tier=tier, price=price, memory=MEMORY[tier], effect=describe(row), note=note,
                        guns=row["guns"], recipe=row["recipe"], hidden=row["hidden"], dataId=row["data_id"]))
    order = [*CATEGORIES.values(), "弹药改装"]
    return sorted(out, key=lambda x: (order.index(x["category"]), -x["tier"], x["price"], x["id"]))


def memory_supply(rules, finds):
    result = []
    for group, grades in [("补给","ABC"), ("常规","LD"), ("攻坚","EFG"), ("全图","ABCLDEFG")]:
        rows = [r for r in rules if "ppm" in r and r["grade"] in grades and r["n"]]
        count = sum(r["n"] for r in rows)
        for color in "紫金红":
            weights = [(r["n"], sum(w for w,f in zip(r["ppm"], finds, strict=True)
                                     if f["color"] == color)) for r in rows]
            mean = sum(n*w for n,w in weights)/1_000_000
            p = mean/count
            hit = 1-math.prod((1-w/1_000_000)**n for n,w in weights)
            result.append(dict(group=group, color=color, count=count, mean=mean,
                               rate=round(p,9), ten=round(1-(1-p)**10,9), hit=round(hit,9)))
    return result


if __name__ == "__main__":
    import json
    from catalog import DATA
    parts = catalog(json.loads((DATA/"attachment_source.json").read_text("utf8")))
    print(Counter(x["category"] for x in parts))
    for tier in (3,2,1,0):
        prices = [x["price"] for x in parts if x["tier"] == tier]
        print(tier, len(prices), min(prices), max(prices), sum(prices))
