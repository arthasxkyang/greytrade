"""将设计、试算、汇总数据和规则源码打包。排除原包、账号、地图和部署文档。"""
from pathlib import PurePosixPath
import re
from zipfile import ZipFile, ZIP_DEFLATED

from verify import checks, read, ROOT, JAVA, TEST, OUT, V2

def package():
    checks(read("market"))
    doc=(ROOT/"docs/steam-grey-trade.md").read_text("utf8")
    doc=doc.replace("../outputs/steam-181/grey-trade/","")
    doc=doc.replace("../src/main/java/greytrade/","java/").replace("../src/test/java/greytrade/","java/")
    doc=doc.replace("../outputs/steam-181/grey-trade-v2/","探索手册/")
    before,rest=doc.split("### 复核方法")
    rest=rest.partition("### 进入开发后的通过条件")[2]
    assert rest
    doc=before+"""### 离线复核

解压后直接打开「三店试用.html」。八张 CSV 表可使用 Excel 打开。[探索手册](探索手册/设计说明.md)保留 0.2 的房间掉率与基础经济分析。0.4 的阵亡与撤离全价回收见第二节，配件费用见第六节。data 目录含规则输入、报价和核查记录。原服文档、模组与存档不随包提供。

进入解压目录后，可用 Python 3.11 以上重新生成三店页面与价格表，用 Node.js 22 以上检查页面交易，用 JDK 21 复核两个 Java 规则模块。只浏览手册和试算时无需安装这些工具。

~~~powershell
python -B source/build.py
node source/verify_ui.mjs 三店试用.html
javac --release 21 -encoding UTF-8 -Xlint:all -Werror -d classes java/TradeRules.java java/TradeRulesTest.java java/FindRules.java java/FindRulesTest.java
java -ea -cp classes greytrade.TradeRulesTest data/membership.tsv
java -ea -cp classes greytrade.FindRulesTest data
~~~

### 进入开发后的通过条件"""+rest
    files={"设计说明.md":doc.encode("utf8")}
    for file in [OUT/"三店试用.html",*sorted(OUT.glob("*.csv")),*(OUT/"data"/n for n in
                ("attachments.tsv","attachment_source.json","finds.tsv","rolls.tsv","gun_source.json",
                 "loot_tables.json","market.json","membership.tsv","shop_source.json","world_sample.json"))]:
        files[file.relative_to(OUT).as_posix()]=file.read_bytes()
    for name in ("FindRules", "TradeRules"):
        for folder, suffix in [(JAVA, ".java"), (TEST, "Test.java")]:
            file=folder/(name+suffix)
            files["java/"+file.name]=file.read_bytes()
    for name in ("build.py","attachments.py","catalog.py","weapons.py","shop.html","verify_ui.mjs"):
        files["source/"+name]=(ROOT/"checks/grey_trade"/name).read_bytes()
    assert len(files)==30
    for file in [V2/"设计说明.md",V2/"归航贸易·搜获物与经济.html",*sorted(V2.glob("[01][0-9]-*.csv")),
                 *(V2/"data"/f"{n}.json" for n in ("balance","loot-v2","baseline","clusters","index"))]:
        files["探索手册/"+file.relative_to(V2).as_posix()]=file.read_bytes()
    for name in ("balance.py","catalog.py","verify.py","release.py","explore.html","design.md"):
        files["探索手册/source/"+name]=(ROOT/"checks/grey_trade_v2"/name).read_bytes()
    assert len(files)==54
    for link in re.findall(r"\]\(([^)]+)\)",files["探索手册/设计说明.md"].decode("utf8")):
        assert "探索手册/"+link in files,link
    for link in re.findall(r"\]\(([^)]+)\)",doc):
        assert link.startswith("https://") or link in files, link
    for name,data in files.items():
        assert not PurePosixPath(name).is_absolute() and ".." not in PurePosixPath(name).parts
        assert not re.search(r"(?i)(?:C:[\\/]+(?:Users|Devs)|password(?!\\s\*=)|credential|secret|bearer |token=|(?:\d{1,3}\.){3}\d{1,3}:\d{2,5})",data.decode("utf-8-sig")),name
    path=OUT.parent/"归航贸易-三店设计-0.4.zip"
    with ZipFile(path,"w",compression=ZIP_DEFLATED,compresslevel=9) as z:
        for name,data in files.items():
            z.writestr(name,data)
    with ZipFile(path) as z:
        assert z.testzip() is None
        assert {n:z.read(n) for n in z.namelist()}==files
    print(path, path.stat().st_size, len(files))

if __name__=="__main__":
    package()
