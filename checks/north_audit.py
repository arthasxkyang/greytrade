"""用独立报价 CSV 对照隔离专服逐项输出。"""
import csv
import hashlib
from pathlib import Path
import re
import sys

base = Path(__file__).resolve().parents[1] / "outputs/steam-181/grey-trade"


def table(prefix):
    with next(base.glob(prefix+"-*.csv")).open(encoding="utf-8-sig", newline="") as stream:
        return list(csv.reader(stream))[1:]


def verify(ok, row):
    if not ok:
        raise ValueError(row)


def audit(log):
    lines = log.read_text("utf8", errors="replace").splitlines()
    rows = [line[6:].split("\t") for line in lines if line.startswith("NORTH ")]
    items = {row[1]: row for row in rows}
    verify(len(items)==len(rows)==102 and "NORTH_OK PROBE_DONE" in lines, log)
    with (base.parents[2]/"src/main/resources/north.tsv").open(encoding="utf8") as stream:
        expected = {r["id"]:(r["limit"],r["sha256"]) for r in csv.DictReader(stream,delimiter="\t")}
    verify(expected.keys()==items.keys(), "样本 ID")
    for key,row in items.items():
        limit,saved = row[6].split(" limit=")[1].split(" ",1)
        single = re.sub("count:[0-9]+,id:", "count:1,id:", saved)
        verify(expected[key]==(limit,hashlib.sha256(single.encode()).hexdigest()), key)
    groups = dict(zip("手枪 霰弹枪 冲锋枪 狙击枪 步枪 机枪 重型武器".split(),
                      "pistol shotgun smg sniper rifle mg rpg".split(), strict=True))
    guns, ammo = table("04"), table("05")
    verify(len(guns)==78 and len(ammo)==24, log)
    for g in guns:
        row = items[g[3]]
        verify(row[:6]==["GUN",g[3],g[4],"1",groups[g[0]],g[1][1:]], row)
        saved = row[6]
        verify(saved.startswith(g[6]+" limit=1 ") and 'GunId:"'+g[3]+'"' in saved
               and "GunCurrentAmmoCount:0," in saved and "HasBulletInBarrel:0b" in saved
               and "count:1," in saved and "Attachment" not in saved, row)
        verify('GunFireMode:"'+g[16].split("/")[0].upper()+'"' in saved, row)
        if g[3]=="tacz:minigun":
            verify("HeatAmount:0.0f" in saved and "OverHeated:0b" in saved, row)
        verify(items[g[6]][2:4]==[g[8],g[7]] and int(g[9])==int(g[4])+int(g[8]), g)
    for a in ammo:
        row = items[a[1]]
        verify(row[:6]==["AMMO",a[1],a[3],a[2],"",""], row)
        saved = row[6]
        verify('AmmoId:"'+a[1]+'"' in saved and "count:"+a[2]+"," in saved
               and int(re.search(r"limit=(\d+)", saved)[1])>=int(a[2]), row)
        matches = [g for g in guns if g[6]==a[1]]
        gates = {w+" T"+str(max(int(g[1][1:]) for g in matches if g[0]==w)) for w in {g[0] for g in matches}}
        verify(gates==set(a[5].split("、")) and len(matches)==int(a[6]), a)
    extras = [x for x in lines if x.startswith("EXTRA ")]
    verify(len(extras)==9 and all(x.endswith(" missing") or 'id:"'+x.split()[1]+'"' in x for x in extras), extras)
    verify({x.split()[1] for x in lines if x.startswith("EXTRA ")}=={e[1] for e in table("06")}, log)
    print("独立对照通过，78 枪、24 弹、各线最低档、整批数量与起装合价、9 件扩展 ID")


if __name__ == "__main__":
    audit(Path(sys.argv[1]))
