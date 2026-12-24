"""从 0.4 目录重建或检查默认供货价。仅 --write 写入模组资源，始终保留历史价表。"""
import argparse
import json
from collections import Counter
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
MARKET = ROOT / "outputs/steam-181/grey-trade/data/market.json"
OUTPUT = ROOT / "src/main/resources/supply.tsv"
PERMIT = "greytrade:northern_permit"
RBAPB = "create_armorer:rbapb"

# 每把裸枪独立定额。名称仅用于编写默认组合，生成的配置和结算均使用完整 ID。
RECIPES = {
    # 手枪
    "tacz:taurus943": dict(铁锭=8, 钢锭=4, 黄铜锭=2),
    "tacz:glock_17": dict(铁锭=12, 钢锭=8, 电子管=1),
    "tacz:m9a4": dict(铁锭=12, 钢锭=4, 黄铜锭=4, 坚固板=1),
    "1001:m1911": dict(铁锭=12, 黄铜锭=8, 齿轮=4, 坚固板=2),
    "1001:m1911_a": dict(铁锭=8, 黄铜锭=8, 齿轮=4, 精密构件=1),
    "tacz:m1911": dict(铁锭=8, 钢锭=8, 黄铜锭=3, 坚固板=2),
    "create_armorer:pistol_revolver_torque": dict(铁锭=12, 黄铜锭=6, 齿轮=4, 精密构件=2),
    "tacz:rhino357": dict(铁锭=12, 钢锭=12, 黄铜锭=3, 精密构件=1, 金锭=1),
    "tacz:p320": dict(铁锭=12, 钢锭=12, 电子管=2, 精密构件=2),
    "tacz:hk_mk23": dict(铁锭=16, 钢锭=8, 黄铜锭=4, 精密构件=3),
    "tacz:cz75": dict(铁锭=12, 钢锭=12, 电子管=5, 精密构件=2),
    "tacz:b93r": dict(铁锭=12, 钢锭=8, 黄铜锭=4, 精密构件=4),
    "tacz:deagle_golden": dict(铁锭=8, 钢锭=8, 金锭=8, 精密构件=1),
    "tacz:deagle": dict(铁锭=16, 钢锭=16, 精密构件=3, 坚固板=3, 钻石=1),
    "tacz:timeless50": dict(铁锭=12, 钢锭=16, 电子管=4, 精密构件=4, 金锭=3),
    "tacz:lonetrail": dict(铁锭=12, 钢锭=8, 精密构件=4, 坚固板=8, 钻石=1),
    "create_armorer:pistol_auto_stress": dict(铁锭=16, 黄铜锭=8, 齿轮=8, 精密构件=6, 金锭=7),
    "tacz:taurus500": dict(铁锭=20, 钢锭=24, 精密构件=10, 坚固板=5, 钻石=4),
    # 霰弹枪
    "tacz:db_short": dict(铁锭=16, 钢锭=8, 黄铜锭=4, 坚固板=2),
    "tacz:db_long": dict(铁锭=20, 钢锭=8, 黄铜锭=8, 坚固板=2),
    "create_armorer:shotgun_db_stone": dict(铁锭=16, 黄铜锭=6, 齿轮=8, 精密构件=2, 坚固板=2),
    "create_armorer:shotgun_pump_bearing": dict(铁锭=16, 黄铜锭=8, 齿轮=8, 精密构件=3, 坚固板=3),
    "tacz:m870": dict(铁锭=16, 钢锭=12, 黄铜锭=5, 精密构件=2, 坚固板=4),
    "tacz:m1014": dict(铁锭=16, 钢锭=16, 电子管=6, 精密构件=3, 坚固板=2),
    "1001:m870": dict(铁锭=16, 黄铜锭=13, 齿轮=8, 精密构件=7, 坚固板=8),
    "1001:m870_a": dict(铁锭=24, 黄铜锭=16, 齿轮=8, 精密构件=8, 坚固板=4),
    "tacz:aa12": dict(铁锭=20, 钢锭=24, 黄铜锭=15, 精密构件=5, 坚固板=5),
    "tacz:spas_12": dict(铁锭=24, 钢锭=24, 精密构件=6, 坚固板=8, 钻石=1),
    # 冲锋枪
    "tacz:uzi": dict(铁锭=12, 钢锭=8, 黄铜锭=3, 电子管=4, 精密构件=2),
    "tacz:hk_mp5a5": dict(铁锭=16, 钢锭=12, 电子管=3, 精密构件=3),
    "tacz:ump45": dict(铁锭=16, 钢锭=16, 电子管=6, 精密构件=4),
    "create_armorer:smg_auto_crank": dict(铁锭=16, 黄铜锭=12, 齿轮=12, 电子管=6, 精密构件=7),
    "tacz:vector45": dict(铁锭=16, 钢锭=16, 电子管=7, 精密构件=8, 钻石=2),
    "tacz:p90": dict(铁锭=20, 钢锭=20, 电子管=8, 精密构件=10, 钻石=1),
    # 狙击枪
    "tacz:springfield1873": dict(铁锭=16, 钢锭=8, 黄铜锭=6),
    "create_armorer:sniper_semi_clockwork": dict(铁锭=16, 黄铜锭=11, 齿轮=8, 精密构件=2, 磨制玫瑰石英=8),
    "create_armorer:sniper_semi_m1": dict(铁锭=16, 钢锭=8, 黄铜锭=5, 精密构件=3, 磨制玫瑰石英=8),
    "tacz:kar98": dict(铁锭=20, 钢锭=16, 精密构件=4, 磨制玫瑰石英=8, 金锭=2),
    "tacz:m700": dict(铁锭=24, 钢锭=16, 精密构件=5, 磨制玫瑰石英=8, 坚固板=3),
    "1001:ai_awp": dict(铁锭=24, 齿轮=16, 精密构件=12, 磨制玫瑰石英=8, 坚固板=14),
    "1001:ai_awp_a": dict(铁锭=24, 齿轮=24, 精密构件=10, 磨制玫瑰石英=16, 钻石=4),
    "tacz:ai_awp": dict(铁锭=24, 钢锭=24, 精密构件=10, 磨制玫瑰石英=8, 钻石=3),
    "tacz:m95": dict(铁锭=32, 钢锭=32, 精密构件=18, 坚固板=12, 下界合金碎片=2),
    "tacz:m107": dict(铁锭=32, 钢锭=40, 精密构件=20, 坚固板=14, 下界合金碎片=2),
    # 步枪
    "tacz:sks_tactical": dict(铁锭=16, 钢锭=12, 黄铜锭=6, 精密构件=2, 坚固板=1),
    "tacz:m16a4": dict(铁锭=16, 钢锭=16, 黄铜锭=7, 精密构件=3),
    "tacz:m4a1": dict(铁锭=16, 钢锭=16, 黄铜锭=4, 精密构件=4),
    "1001:scar_l": dict(铁锭=16, 黄铜锭=12, 齿轮=8, 精密构件=6),
    "1001:scar_l_a": dict(铁锭=20, 黄铜锭=8, 齿轮=12, 精密构件=5, 坚固板=3),
    "tacz:scar_l": dict(铁锭=20, 钢锭=16, 黄铜锭=7, 精密构件=4),
    "tacz:type_81": dict(铁锭=20, 钢锭=16, 黄铜锭=6, 精密构件=4, 坚固板=1),
    "tacz:aug": dict(铁锭=16, 钢锭=16, 电子管=3, 精密构件=5),
    "1001:mk18": dict(铁锭=16, 黄铜锭=11, 齿轮=12, 精密构件=6, 电子管=7),
    "1001:mk18_a": dict(铁锭=24, 黄铜锭=10, 齿轮=8, 精密构件=5, 坚固板=7),
    "tacz:ak47": dict(铁锭=24, 钢锭=16, 黄铜锭=8, 精密构件=4, 金锭=3),
    "tacz:g36k": dict(铁锭=16, 钢锭=16, 电子管=4, 精密构件=5, 钻石=1),
    "tacz:m16a1": dict(铁锭=24, 钢锭=20, 黄铜锭=8, 精密构件=6),
    "create_armorer:rifle_assult_crane": dict(铁锭=16, 黄铜锭=10, 齿轮=12, 精密构件=7, 坚固板=6),
    "create_armorer:rifle_assult_roller": dict(铁锭=20, 黄铜锭=8, 齿轮=16, 精密构件=8, 坚固板=5),
    "tacz:qbz_95": dict(铁锭=24, 钢锭=16, 电子管=7, 精密构件=6, 金锭=3),
    "tacz:hk416d": dict(铁锭=24, 钢锭=16, 电子管=4, 精密构件=8, 钻石=1),
    "tacz:qbz_191": dict(铁锭=24, 钢锭=20, 电子管=6, 精密构件=8, 钻石=2),
    "tacz:spr15hb": dict(铁锭=24, 钢锭=24, 精密构件=8, 磨制玫瑰石英=8, 钻石=2),
    "tacz:fn_fal": dict(铁锭=24, 钢锭=24, 黄铜锭=12, 精密构件=10, 金锭=4),
    "tacz:hk_g3": dict(铁锭=24, 钢锭=24, 精密构件=10, 坚固板=8, 钻石=1),
    "1001:scar_h": dict(铁锭=24, 黄铜锭=12, 齿轮=12, 精密构件=15, 坚固板=8),
    "1001:scar_h_a": dict(铁锭=24, 黄铜锭=16, 齿轮=16, 精密构件=12, 钻石=4),
    "tacz:scar_h": dict(铁锭=24, 钢锭=24, 精密构件=12, 坚固板=10),
    "tacz:mk14": dict(铁锭=28, 钢锭=24, 电子管=8, 精密构件=8, 钻石=5),
    # 机枪
    "tacz:rpk": dict(铁锭=24, 钢锭=20, 黄铜锭=8, 精密构件=4, 坚固板=7),
    "tacz:m249": dict(铁锭=28, 钢锭=24, 黄铜锭=12, 精密构件=5, 坚固板=6),
    "create_armorer:mg_platemag_flywheel": dict(铁锭=32, 黄铜锭=24, 齿轮=16, 精密构件=12, 坚固板=12),
    "tacz:fn_evolys": dict(铁锭=32, 钢锭=32, 精密构件=13, 坚固板=10, 钻石=2),
    "tacz:minigun": dict(铁锭=40, 钢锭=48, 精密构件=20, 坚固板=15, 下界合金碎片=5),
    # 重型武器
    "tacz:m320": dict(铁锭=24, 钢锭=24, 精密构件=6, 坚固板=8, 火棉=10),
    "create_armorer:gl_revolver_devastator": dict(铁锭=28, 钢锭=32, 精密构件=10, 坚固板=13, 火棉=14),
    "tacz:rpg7": dict(铁锭=32, 钢锭=36, 精密构件=12, 坚固板=14, 火棉=16),
    "create_armorer:cannon_40mm_salamander": dict(铁锭=32, 钢锭=40, 精密构件=20, 坚固板=24, 下界合金碎片=2),
}


def defaults():
    market = json.loads(MARKET.read_text("utf8"))
    rows = []
    units = {}
    for item in market["goods"]:
        key, batch, price, name = item["id"], item["count"], item["price"], item["name"]
        if key != PERMIT:
            if price % 4 or name in units:
                raise ValueError(f"{key} 需要重新核定批价或名称")
            price //= 4
            if price % batch == 0:
                units[name] = (key, price // batch)
        rows.append(("GOODS", key, batch, price, "", name))

    for ammo in market["ammo"]:
        batch, price = (10, 8) if ammo["id"] == RBAPB else (ammo["count"], (ammo["price"] * 8 + 7) // 15)
        if price * ammo["count"] >= ammo["price"] * batch:
            raise ValueError(f"{ammo['id']} 每发价格未下降")
        rows.append(("AMMO", ammo["id"], batch, price, "", ammo["name"]))

    if set(RECIPES) != {g["id"] for g in market["guns"]}:
        raise ValueError("枪械材料表与北方目录不一致")
    for gun in market["guns"]:
        key = gun["id"]
        recipe = RECIPES[key]
        if not 3 <= len(recipe) <= 5 or not all(1 <= n <= 64 for n in recipe.values()):
            raise ValueError(f"{key} 材料种类或数量越界")
        total = sum(units[name][1] * n for name, n in recipe.items())
        if total != gun["price"]:
            raise ValueError(f"{key} 材料总价 {total} G 与裸枪价格 {gun['price']} G 不一致")
        materials = ",".join(f"{units[name][0]}={n}" for name, n in recipe.items())
        rows.append(("GUN", key, 1, "-", materials, gun["name"]))

    for part in market["attachments"]:
        rows.append(("PART", part["id"], 1, part["price"], "", part["name"]))
    if Counter(r[0] for r in rows) != dict(GOODS=48, AMMO=24, GUN=78, PART=126) or len({r[1] for r in rows}) != 276:
        raise ValueError("商品数量或唯一性检查未通过")
    lines = ["kind\tid\tcount\tprice\tmaterials\tname"]
    for row in rows:
        if any(c in str(field) for field in row for c in "\t\n\r"):
            raise ValueError(f"{row[1]} 含非法分隔符")
        lines.append("\t".join(map(str, row)))
    return ("\n".join(lines) + "\n").encode("utf8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--write", action="store_true", help="重建默认供货价表")
    data = defaults()
    if parser.parse_args().write:
        OUTPUT.write_bytes(data)
    if OUTPUT.read_bytes() != data:
        raise SystemExit("默认供货价表与生成结果不一致")
    print("276 项供货校验通过，78 把裸枪的材料合价均与原价一致。")
