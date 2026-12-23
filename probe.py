"""同一原包分别运行无归航贸易、启用、重启和异常配置的专服。"""
import io
import hashlib
import json
import shutil
import subprocess
from zipfile import ZipFile
from build import ROOT, DEV, WIN_ARGS, archive_data, require


def compare(stage, java, cp, jar, server, *, equipment=False, north_only=False, tech=False):
    require("eula=true" in (stage / "eula.txt").read_text("utf8").splitlines(), "未配置许可")
    mods = stage / "mods"
    mods.mkdir()
    shutil.copyfile(stage / "lootr.jar", mods / "lootr.jar")
    subprocess.run(["javac", "--release", "21", "-encoding", "UTF-8", "-proc:none",
                    "-Xlint:all,-classfile", "-Werror", "-cp", cp, "-d", "probe",
                    ROOT / "src/probe/Probe.java", ROOT / "src/probe/TechProbe.java"], cwd=stage, check=True)
    fixtures = {"data/nova_structures/item_modifier/loot_modifier.json",
                "data/nova_structures/loot_table/chests/dungeon_2.json",
                "data/philipsruins/loot_table/chest/ancient_ruins_loot.json",
                "data/dungeons_arise/loot_table/chests/bathhouse/bathhouse_barrels.json"}
    with ZipFile(mods / "probe.jar", "x") as probe, ZipFile(server) as original:
        probe.writestr("META-INF/neoforge.mods.toml", 'modLoader="javafml"\nloaderVersion="[4,5)"\n'
                       'license="Private"\n[[mods]]\nmodId="openingprobe"\nversion="1"\n')
        for p in (stage / "probe").rglob("*.class"):
            probe.write(p, p.relative_to(stage / "probe"))
        for name in original.namelist():
            if "/mods/" in name and name.endswith(".jar") and any(
                    key in name.lower() for key in ("philips-ruins", "taverns-v4", "arise-1")):
                with ZipFile(io.BytesIO(archive_data(original, name))) as z:
                    for path in fixtures.intersection(z.namelist()):
                        probe.writestr(path, z.read(path))
                        fixtures.remove(path)
        require(not fixtures, str(fixtures))
        probe.writestr("data/philipsruins/loot_table/chest/ancient_ruins.json", json.dumps({
            "type": "minecraft:chest", "pools": [{"rolls": 27, "entries": [
                {"type": "minecraft:item", "name": "minecraft:stone"}]}]}))

    config = stage / "config/lootr-common.toml"
    config.parent.mkdir(exist_ok=True)
    prefix = DEV / (stage.name + "-probe-")

    def launch(world, label, *, team=False, refresh=False, restart=False, extra=()):
        config.write_text("[conversion]\nrandomise_seed = false\n[team]\nteam_loot = "
                          + str(team).lower() + "\n[refresh]\nrefresh_all = " + str(refresh).lower() + "\n")
        (stage / "server.properties").write_text(
            "server-ip=127.0.0.1\nserver-port=0\nonline-mode=true\nwhite-list=true\nenforce-whitelist=true\n"
            "level-seed=1234\nview-distance=2\nsimulation-distance=3\nlevel-type=minecraft:flat\n"
            'generator-settings={"layers":[{"block":"minecraft:bedrock","height":1}],"biome":"minecraft:plains"}\n'
            "level-name=" + world + "\n")
        log = prefix.with_name(prefix.name + label + ".log")
        print("首开对照", log, flush=True)
        with log.open("xb") as out:
            subprocess.run([java, *extra, "-Xmx2g", "-XX:ActiveProcessorCount=4", "-Dfile.encoding=UTF-8",
                            "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8", "@" + WIN_ARGS, "nogui"],
                           cwd=stage, input=b"stop\n", stdout=out, stderr=subprocess.STDOUT, check=True, timeout=150)
        text = log.read_text("utf8", errors="replace")
        errors = [line for line in text.splitlines() if "/ERROR]" in line]
        if tech and len(errors)==1 and "ProtectionEnchantmentMixin from mod tacztweaks" in text and errors[0].strip().endswith(
                "[common.asm.RuntimeDistCleaner/DISTXFORM]: Attempted to load class net/minecraft/client/Minecraft for invalid dist DEDICATED_SERVER"):
            print("Tweaks 客户端 Minecraft 混入报错，仅诊断配件行为，专服兼容性未通过")
            errors.clear()
        if equipment and len(errors)==1 and "legendary_monsters.mixins.json:CameraInvoker" in text and errors[0].strip().endswith(
                "[common.asm.RuntimeDistCleaner/DISTXFORM]: Attempted to load class net/minecraft/client/Camera for invalid dist DEDICATED_SERVER"):
            print("扩展诊断仅核对注册和禁售，传奇怪物客户端 Camera 混入报错，不能判定专服兼容")
            errors.clear()
        require(("PROBE_RESTART" if restart else "PROBE_DONE") in text and "All dimensions are saved" in text
                and not errors and "127.0.0.1:" in text, str(log))
        if extra:
            require(label.upper()+"_OK" in text, str(log))
        return [line for line in text.splitlines() if line.startswith("PROBE ")]

    def orders(world):
        return (stage / world / "greytrade/orders.tsv").read_text("utf8").splitlines()[1:]

    def omit_confirmation(folder):
        # 仅用于本次测试刚生成的世界，模拟已保存玩家数据但还未提交回执。
        path = folder / "greytrade/orders.tsv"
        lines = path.read_bytes().splitlines(keepends=True)
        require(lines[-1].split(b"\t")[3]==b"resolve" and lines[-1].split(b"\t")[5]==b"COMMIT", "末行不是已确认订单")
        data = b"".join(lines[:-1])
        path.write_bytes(data)
        (folder / "greytrade/backup.tsv").write_bytes(data)
        (folder / "greytrade.head").write_text(hashlib.sha256(data).hexdigest())

    if not equipment and not north_only and not tech:
        control = launch("control", "control")
    shutil.copyfile(jar, mods / jar.name)
    with ZipFile(jar) as package:
        for name in ("quotes","membership","attachments","tech"):
            (stage / (name+".tsv")).write_bytes(package.read("greytrade/catalog/"+name+".tsv"))
    with ZipFile(server) as original:
        for name in original.namelist():
            if equipment and name.endswith(".jar") and "/mods/" in name and any(
                    key in name for key in ("legendary_monsters-", "mianbaos_modernwarfare-", "geckolib-neoforge-")):
                (mods / name.rsplit("/",1)[1]).write_bytes(archive_data(original,name))
            if (tech and "/mods/" in name and name.endswith(".jar") and any(
                    key in name for key in ("tacz-tweaks-", "kotlinforforge-", "yet_another_config_lib_v3-"))):
                (mods / name.rsplit("/",1)[1]).write_bytes(archive_data(original,name))
            if name.partition("/")[2] in ("config/tacz-server.toml","config/tacztweaks.json","config/tacz-common.toml"):
                (stage / name.partition("/")[2]).write_bytes(archive_data(original,name))
            if name.endswith("create-1.21.1-6.0.10.jar"):
                (mods / "create.jar").write_bytes(archive_data(original,name))
            if name.partition("/")[2].startswith("tacz/") and not name.endswith("/"):
                target = stage / name.partition("/")[2]
                require(target.resolve().is_relative_to(stage / "tacz"), name)
                target.parent.mkdir(exist_ok=True, parents=True)
                target.write_bytes(archive_data(original,name))
    shutil.copyfile(stage / "tacz.jar", mods / "tacz.jar")
    if tech:
        config_text = (stage / "config/tacztweaks.json").read_text("utf8")
        require('"attachmentCompatibilityCheckFix": true' in config_text and
                '"dynamicAttachmentSlots": false' in config_text and
                "ExplosiveAmmoDestroysBlock = true" in (stage / "config/tacz-common.toml").read_text("utf8"), "原包配置变化")
        shutil.copytree(stage / "colors-DIED",stage / "tech")
        launch("tech","tech",extra=("-Dtech=buy",))
        audit_tech(prefix.with_name(prefix.name+"tech.log"))
        rows = orders("tech")
        require(len(rows)==16 and rows[-1].split("\t")[-1]=="716,0,0,0", "泰克结余")
        omit_confirmation(stage / "tech")
        shutil.copytree(stage / "tech",stage / "refund")
        old, = (stage / "refund/playerdata").glob("*1.dat_old")
        shutil.copyfile(old,old.with_suffix(".dat"))
        launch("refund","refund",extra=("-Dtech=refund",))
        canceled = orders("refund")
        require(canceled[:-1]==rows[:-1] and canceled[-1].split("\t")[5]=="CANCEL" and
                canceled[-1].split("\t")[-1]==rows[-2].split("\t")[-2], "泰克撤销未原样退回 G 和记忆")
        print("泰克交付前存档恢复，原单 G 和红色记忆退还通过")
        launch("tech","restore",extra=("-Dtech=restore",))
        repaired = orders("tech")
        require(rows[:-1]==repaired[:-1] and rows[-1].split("\t")[2:]==repaired[-1].split("\t")[2:], "泰克补回执")
        print("泰克三色交易、四件交付和补确认通过")
        return
    shutil.copytree(stage / "market", stage / "north")
    launch("north","north",extra=("-Dnorthern=north",))
    from checks.north_audit import audit
    audit_tech(prefix.with_name(prefix.name+"north.log"))
    audit(prefix.with_name(prefix.name+"north.log"))
    if equipment:
        log = prefix.with_name(prefix.name+"north.log").read_text("utf8",errors="replace")
        found = [line for line in log.splitlines() if line.startswith("EXTRA ")]
        require(len(found)==9 and all('id:"'+line.split()[1]+'"' in line for line in found), "扩展注册")
        print("九件扩展装备注册与禁售检查通过")
        return
    rows = orders("north")
    trades = [r.split("\t") for r in rows if r.split("\t")[3]=="trade"]
    require([r[5] for r in trades]==["kit:tacz/taurus943","tacz:22wmr","tacz:taurus943"], "北方订单")
    for r, price in zip(trades,(48,12,36),strict=True):
        require(int(r[-2].split(",")[0])-int(r[-1].split(",")[0])==price, "北方扣款")
    pack, = (stage / "tacz").glob("Create Armorer*.zip")
    pack.rename(stage / pack.name)
    if north_only:
        omit_confirmation(stage / "north")
    launch("north","rejoin",extra=("-Dnorthern=rejoin",))
    after = orders("north")
    if north_only:
        # 补回执只有新请求号不同。原订单、扣款、余额及槽位不可变化。
        last, repaired = rows[-1].split("\t"), after[-1].split("\t")
        require(rows[:-1]==after[:-1] and last[0]==repaired[0] and last[2:]==repaired[2:]
                and last[1]!=repaired[1], "北方补回执异常")
        print("北方补确认通过，未重复交付或扣款")
    else:
        require(after==rows, "缺包或重登重复结算")
    print("北方起装、整批、裸枪、空间不足、缺包、重登与装填检查通过")
    if north_only:
        return
    (mods / "create.jar").unlink()
    (mods / "tacz.jar").unlink()
    launch("market","market",extra=("-Dmarket=market",))
    original = orders("market")
    players = {i: [row.split("\t") for row in original if row.split("\t")[0].endswith(i)] for i in ("3","4")}
    require(players["4"][-1][5]=="CONFLICT" and len(players["4"])==34+56+60+2,"存档异常未隔离")
    require([r[3] for r in players["3"][4:]]==["trade","trade","resolve","trade","resolve"],"交易流水")
    for label in ("commit","cancel","conflict","receipt"):
        folder = stage / label
        shutil.copytree(stage / "market",folder)
        if label!="receipt":
            omit_confirmation(folder)
        if label=="cancel":
            old, = (folder / "playerdata").glob("*3.dat_old")
            shutil.copyfile(old, old.with_suffix(".dat"))
        launch(label,label,extra=("-Dmarket="+label,))
        result = orders(label)
        require(len(result)==len(original) and result[-1].split("\t")[5]==
                ("COMMIT" if label=="receipt" else label.upper()),label)
        require(result[-1].split("\t")[-1]==original[-2 if label!="cancel" else -3].split("\t")[-1],label)
    print("实物堆叠、主背包、冷却、重登补确认、撤销、冲突与回执重放通过")
    active = launch("active", "active")
    require(len(control) == 17 and control == active and active[0] == active[1]
            and active[8].count("minecraft:stone") == 27, "逐格对照失败")
    rows = orders("active")
    require(len(rows) == 18, "首开数量错误")
    for i, x in enumerate([101, 101, 104, 107, 110, 113, 116, 131, 137]):
        opened, confirmed = [row.split("\t") for row in rows[i * 2:i * 2 + 2]]
        require(opened[3] == "opened" and confirmed[3] == "confirm" and confirmed[4] == opened[1]
                and confirmed[0] == opened[0] and opened[0].endswith("2" if i == 1 else "1")
                and len(opened[5].split(",")) == (2 if i >= 7 else 1)
                and sorted(int(v) >> 38 for v in opened[6].split(",")) == ([x, x + 1] if i >= 7 else [x]),
                "身份、别名或确认错误")
    require(launch("active", "restart", restart=True) == control[3:5], "重启后原物变化")
    require(orders("active") == rows, "重启后账本变化")
    shutil.copytree(stage / "active",stage / "direct")
    (stage / "active/greytrade-mode.txt").write_text("r2000")
    first = rows[0].split("\t")[-3].split(",")[0].split("/")[-1]
    launch("active", "travel", restart=True, extra=("-Dtravel=true", "-DfirstItem="+first))
    launch("active", "death", restart=True, extra=("-Ddeath=true",))
    history = [row.split("\t") for row in orders("active")]
    require([r[3] for r in history[18:]] == ["finish","sell","sell","finish","sell"]
            and history[18][4] == "EXTRACTED" and history[21][4] == "DIED", "结算重复或遗漏")
    for player, sale in (("1",20),("2",22)):
        goods = [r[-3].split(",") for r in history if r[0].endswith(player) and r[3]=="opened"]
        expected = [sum(int(f[2]) for f in goods), *(sum(f[3]==color for f in goods) for color in "紫金红")]
        require(history[sale][-1] == ",".join(map(str,expected)), "原价或记忆不符")
    print("读条、冷却、重启、连续阵亡、回执重放和逐件全价对照通过")
    launch("direct", "direct", restart=True, extra=("-Ddirect=true",))
    require(orders("direct")[-1].split("\t")[-1] == history[20][-1], "直接结算差异")
    require(launch("control", "old", restart=True) == control[3:5], "旧库存原物变化")
    require(not orders("control"), "旧库存追赠")
    for mode in ("team", "refresh"):
        require(launch(mode, mode, **{mode: True}) == control and not orders(mode), mode)
    (mods / "probe.jar").unlink()
    config.write_text("[conversion]\nrandomise_seed = true\n")
    print("首开对照通过，17 次菜单逐格一致，9 件货物，旧库存和异常配置无发放")


def audit_tech(log):
    source = json.loads((ROOT / "outputs/steam-181/grey-trade/data/attachment_source.json").read_text("utf8"))
    samples = {f[0]: f[1:] for f in (line.split("\t") for line in (ROOT / "src/main/resources/tech.tsv").read_text().splitlines())}
    lines = log.read_text("utf8",errors="replace").splitlines()
    rows = [line.split(" ") for line in lines if line.startswith("TECH ")]
    observed = {key:(slot,n,h,set(guns.split(","))-{""}) for _,key,slot,n,h,guns in rows}
    require(len(rows)==len(observed)==len(samples)==126 and sum(len(v[-1]) for v in observed.values())==2723, "配件关系数量")
    for a in source["attachments"]:
        key = a["id"]
        status = ("SPECIAL" if not a["guns"] else "HIDDEN" if a["hidden"] else
                  "EXPLOSIVE" if "explosion" in a["stats"] else "OPEN")
        slot,n,h,state = samples[key]
        require(state==status and slot==a["type"].upper() and observed[key]==(slot,n,h,set(a["guns"])),key)
    print("126 件组件、槽位与 2723 对装卸核对通过", [l for l in lines if l.startswith("BLAST ")])
