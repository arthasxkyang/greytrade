"""离线交付校验。核对市场、页面、导出表和文档。Java 规则随模组构建测试。"""
import csv
from collections import Counter
import json
from pathlib import Path
import re
import subprocess

from build import make, read, V2
from catalog import OUT, DATA, PERMIT, LEVELS

ROOT=OUT.parents[2]
CODE=Path(__file__).resolve().parent
JAVA=ROOT/"src/main/java/greytrade"
TEST=ROOT/"src/test/java/greytrade"

def checks(model):
    assert (len(model["goods"]),len(model["finds"]))==(48,36)
    assert [sum(r[k] for r in LEVELS) for k in ("iron","diamond","permits")]==[7888,343,20]
    assert sum(g["price"] for g in model["guns"])==29864
    assert read("market")==model and model["version"]=="0.4" and model["lootVersion"]=="0.2"
    parts=model["attachments"]
    source=read("attachment_source")
    index={p["id"]:p for p in source["attachments"]}
    assert len(parts)==len(index)==len(source["attachments"])==126 and {p["id"] for p in parts}==index.keys()
    assert Counter(p["category"] for p in parts)==dict(瞄具=41,枪口=28,握把=16,枪托=15,激光=6,弹匣=15,弹药改装=5)
    assert not set(index)&{v["id"] for k in ("guns","ammo","goods","finds","extended") for v in model[k]}
    assert Counter(p["tier"] for p in parts)=={3:46,2:50,1:26,0:4}
    assert sum(p["price"] for p in parts)==9060
    identifiers={g["id"] for g in model["guns"]}
    prices={}
    for p in parts:
        orig=index[p["id"]]
        assert sorted(set(p["guns"]))==orig["guns"]==p["guns"] and set(p["guns"])<=identifiers
        assert p["dataId"]==orig["data_id"] and p["price"]>0 and p["effect"]
        assert p["memory"]==("红","金","紫","")[p["tier"]]
        assert p["note"] or (p["guns"] and not p["hidden"] and p["recipe"])
        assert p["category"]!="弹药改装" or p["slot"]=="弹匣"
        key=(p["tier"],p["price"])
        assert prices.setdefault(p["dataId"],key)==key
    assert len(prices)==121 and sum(p["recipe"] for p in parts)==116
    assert sum(bool(p["guns"]) for p in parts)==119 and sum(len(p["guns"]) for p in parts)==2723
    assert len({g for p in parts for g in p["guns"]})==72
    assert sum("tacz:m4a1" in p["guns"] for p in parts)==58
    assert sum(p["hidden"] for p in parts)==4
    assert [(p["id"],p["price"]) for p in parts if p["tier"]==0]==[
        ("tacz:scope_mk5hd",320),("tacz:muzzle_silencer_vulture",280),
        ("tacz:stock_militech_b5",240),("tacz:ammo_mod_he",360)]
    assert len(model["memorySupply"])==12
    assert [(x["color"],x["mean"]) for x in model["memorySupply"] if x["group"]=="全图"]==[
        ("紫",96.9855),("金",20.4786),("红",1.1919)]
    assert abs(model["memorySupply"][-1]["hit"]-.69717845)<1e-7
    with (DATA/"attachments.tsv").open(encoding="utf8") as f:
        assert list(csv.DictReader(f,delimiter="\t"))==[
            dict(id=x["id"],tier=str(x["tier"]),price=str(x["price"])) for x in parts]
    assert {k:v["license"] for k,v in model["summary"].items()}=={
        "补给":[17,22,26],"常规":[7,11,15],"攻坚":[3,7,10]}
    assert "profiles" not in model
    b=json.loads((V2/"data/balance.json").read_text("utf8"))
    assert b["settlementVersion"]==model["version"]
    assert b["routes"]==model["routes"] and b["rules"]==model["rules"]
    rows=[x for x in model["rules"] if "ppm" in x]
    assert len(rows)==125 and len({(r["id"],r["structure"]) for r in rows})==125
    assert [sum(r["n"] for r in rows if bool(r["structure"])==flag) for flag in (False,True)]==[1599,213]
    assert [sum(r["n"] for r in rows if r["grade"] in grades) for grades in ["ABC","LD","EFG"]]==[618,1028,166]
    assert sum(r["n"]*sum(v*x["price"] for v,x in zip(r["ppm"],model["finds"],strict=True)) for r in rows)==50207234340
    for j,x in enumerate(model["finds"]):
        assert x["price"]==b["items"][j]["g"] and x["id"]==b["items"][j]["id"]
        assert x["color"]==b["items"][j]["color"]
        assert x["memory"]==(x["color"] if x["color"] in "紫金红" else "")
        assert any(r["place"]+" · "+r["room"]==x["best"] and x["peak"]==r["ppm"][j] for r in rows)
    for route in model["routes"]:
        assert sum(n for j,n in route["combo"])==route["n"]>0
        assert all("ppm" in model["rules"][j] and n>0 for j,n in route["combo"])
    with (DATA/"finds.tsv").open(encoding="utf8") as f:
        assert list(csv.DictReader(f,delimiter="\t"))==[dict(id=x["id"],price=str(x["price"]),color=x["color"]) for x in model["finds"]]
    with (DATA/"rolls.tsv").open(encoding="utf8") as f:
        assert list(csv.DictReader(f,delimiter="\t"))==[dict(table=r["id"],structure=r["structure"],weights=",".join(map(str,r["ppm"]))) for r in rows]
    assert sum(len(g["source"])==1 for g in read("loot_tables")["tables"])==119
    for p,n in zip(sorted(OUT.glob("*.csv")),[121,84,21,78,24,9,126,12],strict=True):
        with p.open(encoding="utf-8-sig",newline="") as f:
            rows=list(csv.reader(f))
        assert len(rows)==n+1 and all(len(r)==len(rows[0]) for r in rows)
        assert not any(c.startswith(("=","+","-","@")) for r in rows for c in r if c)
        if p.name.startswith("07-"):
            assert [(r[4],r[2],int(r[5]),r[6]) for r in rows[1:]]==[
                (x["id"],"T"+str(x["tier"]),x["price"],"外部记忆·"+x["memory"]+" ×1" if x["memory"] else "无")
                for x in parts]
        if p.name.startswith("02-"):
            assert rows[0]=="方向 标签 商品 ID 数量 整批G价 单件G价 用途或高概率地点 每件回收额外获得".split()
            assert [(r[0],r[3],int(r[4]),int(r[5]),int(r[6])) for r in rows[1:37]]==[
                ("回收",x["id"],1,x["price"],x["price"]) for x in model["finds"]]
            assert [r[-1] for r in rows[1:37]]==["外部记忆·"+x["memory"]+" ×1" if x["memory"] else "" for x in model["finds"]]
            assert [(r[0],r[3],int(r[4]),int(r[5]),float(r[6])) for r in rows[37:]]==[
                ("买入",x["id"],x["count"],x["price"],round(x["price"]/x["count"],4)) for x in model["goods"]]
            assert not any(r[-1] for r in rows[37:])
    html=(OUT/"三店试用.html").read_text("utf8")
    assert json.loads(re.search(r"^const D=(.+);$",html,re.M)[1])==model
    assert not re.search(r"<(?:img|script|link)\b[^>]*(?:src|href)=",html)
    text=(ROOT/"docs/steam-grey-trade.md").read_text("utf8")
    for path in re.findall(r"\]\(([^)]+)\)",text):
        if not path.startswith(("https://","#")):
            assert (ROOT/"docs"/path.partition("#")[0]).resolve().exists(), path
    print("八份 CSV、离线页面、设计链接、物品与会员数据一致，已核对 126 项配件及 2,723 对适配。")

if __name__=="__main__":
    checks(make())
    subprocess.run(["node",CODE/"verify_ui.mjs",OUT/"三店试用.html"],check=True)
