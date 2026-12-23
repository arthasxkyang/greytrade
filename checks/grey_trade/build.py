"""从已核对的整合包数据生成定价表和可离线打开的三店样稿。"""
from collections import defaultdict
from fractions import Fraction
import csv
import json
from pathlib import Path

from catalog import DATA, OUT, TYPES, LEVELS, SUPPLY, PERMIT, write_costs, PACKAGED
from weapons import weapons
from attachments import catalog as attachment_catalog, memory_supply, MEMORY

def read(filename):
    return json.loads((DATA/(filename+".json")).read_text("utf8"))

def write_csv(filename, header, rows):
    with (OUT/(filename+".csv")).open("w", encoding="utf-8-sig", newline="") as dest:
        w=csv.writer(dest)
        w.writerow(header.split())
        w.writerows(rows)

V2=OUT/"探索手册" if PACKAGED else OUT.parent/"grey-trade-v2"

def exploration(loot,goods,guns,ammo):
    design=json.loads((V2/"data/balance.json").read_text("utf8"))
    config=json.loads((V2/"data/loot-v2.json").read_text("utf8"))
    assert design["version"]==config["version"]=="0.2"
    assert config["unit"]==1_000_000 and config["rolls"]==1
    assert design["goods"]==goods and design["ammo"]==ammo and design["types"]==TYPES
    assert [{k:r[k] for k in LEVELS[0]} for r in design["levels"]]==LEVELS
    assert [(g["id"],g["price"],g["tier"],g["ammo"]) for g in guns]==[
        (g["id"],g["price"],g["tier"],g["ammoId"]) for g in design["guns"]]
    # 0.1 对照留在历史快照。主目录的来源索引不再参与房间定价。
    for row in loot["tables"]:
        row.pop("profile",None)
    by_table=defaultdict(list)
    for row in design["rules"]:
        by_table[row["id"]].append(row)
    assert set(by_table)=={r["id"] for r in loot["tables"]}
    for raw in loot["tables"]:
        rules=by_table[raw["id"]]
        assert sum(x["n"] for x in rules)==raw["chests"]+raw["barrels"]
        assert (len(raw["source"])==1)==(raw["id"] in config["defaults"])
        assert (raw["id"] in config["disabled"])==("ppm" not in rules[0])
    finds=[dict(id=x["id"],name=x["name"],color=x["color"],category=x["category"],
                price=x["g"],best=x["best"],peak=x["peak"],desc=x["desc"]) for x in design["items"]]
    assert [(x["id"],x["price"]) for x in finds]==[(x["id"],x["g"]) for x in config["items"]]
    valid=[r for r in design["rules"] if "ppm" in r]
    weights={(k,""):w for k,w in config["defaults"].items()}
    weights.update({(x["table"],x["structure"]):x["weights"] for x in config["overrides"]})
    assert len(weights)==len(valid)==125
    for r in valid:
        assert r["ppm"]==weights[r["id"],r["structure"]]
        assert len(r["ppm"])==len(finds)==36 and sum(r["ppm"])==1_000_000
        assert r["ppm"]==[q*c for q in design["grades"][r["grade"]][1] for c in design["themes"][r["theme"]]]
    summary={k:dict(sample=v["n"],ev=v["mean"],ten=v["ten"],ten_hit=round(v["permit10"]*100,2),
                    license=v["target"][str(PERMIT)]) for k,v in design["groups"].items() if k in ("补给","常规","攻坚")}
    (DATA/"loot_tables.json").write_text(json.dumps(loot,ensure_ascii=False,indent=2)+"\n","utf8")
    (DATA/"finds.tsv").write_text("id\tprice\tcolor\n"+"".join(f"{x['id']}\t{x['price']}\t{x['color']}\n" for x in finds),"utf8",newline="")
    (DATA/"rolls.tsv").write_text("table\tstructure\tweights\n"+"".join(
        f"{x['id']}\t{x['structure']}\t"+",".join(map(str,x["ppm"]))+"\n" for x in valid),"utf8",newline="")
    return design,finds,summary,by_table

def make():
    write_costs()
    world, loot, source, shop = map(read,["world_sample","loot_tables","gun_source","shop_source"])
    guns, ammo, ext = weapons(source,shop)
    guns.sort(key=lambda g:(list(TYPES).index(g["type"]),-g["tier"],g["price"],g["id"]))
    goods=[dict(id=id if ":" in id else "minecraft:"+id,name=name,category=cat,count=n,price=p,note=note)
           for cat,items in SUPPLY.items() for id,name,n,p,note in items]
    design,finds,summary,by_table=exploration(loot,goods,guns,ammo)
    rows=loot["tables"]
    ammo_map={a["id"]:a for a in ammo}
    prices={r["id"]:r for r in goods}
    sell={q["id"]:q["price"]/q["count"] for s in shop["shops"] for q in s["quotes"] if q["side"]=="sell"}
    overlap={k:round(p*prices[k]["count"]/prices[k]["price"],4) for k,p in sell.items() if k in prices}
    assert max(overlap.values())<=8
    def unit(k):
        return Fraction(prices[k]["price"],prices[k]["count"])
    assert 2*sell["create:brass_ingot"] <= 8*(unit("minecraft:copper_ingot")+unit("create:zinc_ingot"))
    assert sell["minecraft:charcoal"]<=8*unit("minecraft:oak_log")
    assert len({r["id"] for r in goods})==len(goods)
    assert len(guns)==78 and len(ext)==9 and len(ammo)==24
    assert {g["ammo"] for g in guns}==set(ammo_map)
    assert len({r["id"] for r in guns})==len(guns)
    assert {(g["type"],g["tier"]) for g in guns}=={(t,i) for t in TYPES for i in range(1,4)}
    assert all((r["permits"]==0)==(r["type"]=="pistol" and r["tier"]==3) for r in LEVELS)
    assert len(LEVELS)==len({(r["type"],r["tier"]) for r in LEVELS})==21
    for t in TYPES:
        a=[r for r in LEVELS if r["type"]==t]
        for k in ["iron","diamond"]:
            assert a[0][k]<a[1][k]<a[2][k]
    for i in (3,2,1):
        for k in ["iron","diamond"]:
            a=[r[k] for r in LEVELS if r["tier"]==i]
            assert all(x<y for x,y in zip(a,a[1:]))
    assert len({r["id"] for r in rows})==121 and sum(s["sample"] for s in summary.values())==1812
    assert world["full_chunks"]==63001
    groups=defaultdict(set)
    original={g["id"]:g for g in source["guns"]}
    for g in guns:
        groups[original[g["id"]]["data_id"]].add((g["tier"],g["price"]))
    assert len(groups)==72 and all(len(v)==1 for v in groups.values())
    parts=attachment_catalog(read("attachment_source"))
    supply=memory_supply(design["rules"],finds)
    for x in finds:
        x["memory"]=x["color"] if x["color"] in MEMORY.values() else ""
    model=dict(version="0.4",lootVersion=design["version"],types=TYPES,goods=goods,guns=guns,ammo=ammo,extended=ext,
               attachments=parts,memorySupply=supply,
               levels=LEVELS,finds=finds,summary=summary,
               rules=design["rules"],routes=design["routes"],grades=design["grades"],colors=design["colors"],categories=design["categories"],
               old_coin_per_G=overlap,permit=PERMIT)
    (DATA/"market.json").write_text(json.dumps(model,ensure_ascii=False,indent=2)+"\n","utf8")
    def location(r):
        options=by_table[r["id"]]
        base,extra=options[0],options[1:]
        fields=[r["id"],r["chests"],r["barrels"],r["converted"]]
        if "ppm" not in base:
            return fields+["待核","停发",0,0,"","",0,"无同名静态表，暂不纳入"]
        avg=sum(x["mean"]*x["n"] for x in options)/(r["chests"]+r["barrels"])
        return fields+[base["place"]+"·"+base["room"],base["grade"]+" "+base["theme"],base["n"],base["mean"],
                       "、".join(x["place"]+"·"+x["room"]+" "+x["grade"]+" "+x["theme"] for x in extra),
                       sum(x["n"] for x in extra),round(avg,5),"、".join(r["source"])]
    write_csv("01-箱桶与掉落表","原表ID 箱数 桶数 其中已转Lootr 默认房间 默认档位与主题 按默认规则计数 默认单箱G 限定结构覆盖 按例外规则计数 样本加权单箱G 来源归档",
              [location(r) for r in rows])
    def memory(x):
        return "外部记忆·"+x["memory"]+" ×1" if x["memory"] else ""
    write_csv("02-格雷商行","方向 标签 商品 ID 数量 整批G价 单件G价 用途或高概率地点 每件回收额外获得",
              [["回收",f["color"]+"·"+f["category"],f["name"],f["id"],1,f["price"],f["price"],
                f["best"]+f"（{f['peak']/10000:g}%）",memory(f)] for f in finds]+
              [["买入",g["category"],g["name"],g["id"],g["count"],g["price"],round(g["price"]/g["count"],4),g["note"],""] for g in goods])
    def pathway(t,tier):
        route=[l for l in LEVELS if l["type"]==t and l["tier"]>=tier]
        return [sum(l[k] for l in route) for k in ["iron","diamond","permits"]]
    write_csv("03-北方会员","枪种 档位 前置 铁锭 钻石 许可 单线累计铁 单线累计钻 单线累计许可 新增枪数",
              [[TYPES[r["type"]],"T"+str(r["tier"]),("默认" if not r["permits"] else "无") if r["tier"]==3 else "T"+str(r["tier"]+1),
                r["iron"],r["diamond"],r["permits"],*pathway(r["type"],r["tier"]),
                sum((g["type"],g["tier"])==(r["type"],r["tier"]) for g in guns)] for r in LEVELS])
    write_csv("04-北方枪械","枪种 档位 商品 GunId 裸枪G 配套弹药 AmmoId 一批发数 弹药G 枪加一批G 首段伤害 穿甲率 首段上界格 基础RPM 弹容 弹丸数 模式 爆炸伤害 爆炸半径 空仓冷却秒 数据组 判断依据",
              [[TYPES[g["type"]],"T"+str(g["tier"]),g["name"],g["id"],g["price"],a["name"],a["id"],a["count"],a["price"],
                g["price"]+a["price"],g["near_damage"],f'{100*g["armor_ignore"]:g}%',g["first"],g["rpm"],g["capacity"] or "背包",
                g["pellets"],"/".join(g["modes"]), (g["explosion"] or {}).get("damage"),(g["explosion"] or {}).get("radius"),
                g["reload"],original[g["id"]]["data_id"],g["note"]] for g in guns for a in [ammo_map[g["ammo"]]]])
    write_csv("05-弹药","弹药 AmmoId 发数 整批G价 每发折算G 可用枪种最低要求（满足任一） 适用枪数",
              [[a["name"],a["id"],a["count"],a["price"],round(a["price"]/a["count"],3),
                "、".join(f"{TYPES[t]} T{max(g['tier'] for g in gs if g['type']==t)}" for t in TYPES if any(g["type"]==t for g in gs)),
                len(gs)] for a in ammo for gs in [[g for g in guns if g["ammo"]==a["id"]]]])
    write_csv("06-扩展单兵","商品 ID 枪种 档位 G价 关联物品 状态",
              [[g["name"],g["id"],"重型武器","T"+str(g["tier"]),g["price"],
                "、".join(f'{q["name"]}（{q["role"]}）' for q in g["parts"]),g["status"]] for g in ext])
    gun_names={g["id"]:g["name"] for g in guns}
    write_csv("07-泰克改枪店","分类 槽位 档位 改装件 AttachmentId 单件G价 额外消耗 配置特点 适配枪数 适配枪械（静态） 独立配方 核查提示 性能数据ID 适配GunId",
              [[p["category"],p["slot"],"T"+str(p["tier"]),p["name"],p["id"],p["price"],memory(p) or "无",
                p["effect"],len(p["guns"]),"、".join(gun_names[g] for g in p["guns"]),
                "有" if p["recipe"] else "无",p["note"],p["dataId"],"、".join(p["guns"])] for p in parts])
    (DATA/"attachments.tsv").write_text("id\ttier\tprice\n"+"".join(
        f"{p['id']}\t{p['tier']}\t{p['price']}\n" for p in parts),"utf8",newline="")
    write_csv("08-外部记忆供给","范围 回收奖励 样本箱桶 单箱概率 同类独立十箱至少一点 样本全部回收期望点数 样本至少一点概率",
              [[s["group"],"外部记忆·"+s["color"],s["count"],f'{s["rate"]:.5%}',f'{s["ten"]:.5%}',
                s["mean"],f'{s["hit"]:.5%}'] for s in supply])
    print(summary, "加权均值", round(sum(s["sample"]*s["ev"] for s in summary.values())/1812,4))
    print("每G最多换回旧币",overlap,"格雷商品",len(goods))
    print("各档武器数",[[sum(g["tier"]==i and g["type"]==t for g in guns) for i in (3,2,1)] for t in TYPES])
    template=Path(__file__).with_name("shop.html")
    if template.exists():
        html=template.read_text("utf8")
        assert html.count("__CATALOG__")==1
        (OUT/"三店试用.html").write_text(html.replace("__CATALOG__",json.dumps(model,ensure_ascii=False,separators=(",",":")).replace("</","<\\/")),"utf8")
    return model

if __name__=="__main__":
    make()
