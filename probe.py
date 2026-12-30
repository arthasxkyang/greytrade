"""同一原包分别运行无归航贸易、启用、重启和异常配置的专服。"""
import base64
from collections import Counter
import io
import hashlib
import json
import shutil
import subprocess
from zipfile import ZipFile
from build import ROOT, DEV, WIN_ARGS, archive_data, javac_args, require


def compare(stage, java, cp, jar, server, *, equipment=False, north_only=False, tech=False, delivery_only=False):
    require("eula=true" in (stage / "eula.txt").read_text("utf8").splitlines(), "未配置许可")
    mods = stage / "mods"
    mods.mkdir()
    shutil.copyfile(stage / "lootr.jar", mods / "lootr.jar")
    subprocess.run([*javac_args(), "-cp", cp, "-d", "probe",
                    ROOT / "src/probe/Probe.java", ROOT / "src/probe/TechProbe.java"], cwd=stage, check=True)
    fixtures = {"data/integrated_villages/loot_table/chests/pirate_village/pirate_village.json","data/nova_structures/item_modifier/loot_modifier.json",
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
                    key in name.lower() for key in ("philips-ruins", "taverns-v4", "arise-1", "integrated_villages-")):
                with ZipFile(io.BytesIO(archive_data(original, name))) as z:
                    for path in fixtures.intersection(z.namelist()):
                        content = z.read(path)
                        if path.startswith("data/integrated_villages/"):
                            # Small Lootr fixture lacks Create and Supplementaries.
                            for item, vanilla in [(b"create:copper_nugget", b"minecraft:iron_nugget"),
                                                  (b"supplementaries:candle_holder_black", b"minecraft:black_candle"),
                                                  (b"supplementaries:rope", b"minecraft:string"),
                                                  (b"supplementaries:goblet", b"minecraft:glass_bottle")]:
                                content = content.replace(item, vanilla)
                        probe.writestr(path, content)
                        fixtures.remove(path)
        require(not fixtures, str(fixtures))
        for name in ("unknown", "other"):
            probe.writestr(f"data/openingprobe/loot_table/{name}.json", '{"type":"minecraft:chest","pools":[]}')
        probe.writestr("data/philipsruins/loot_table/chest/ancient_ruins.json", json.dumps({
            "type": "minecraft:chest", "pools": [{"rolls": 27, "entries": [
                {"type": "minecraft:item", "name": "minecraft:stone"}]}]}))

    config = stage / "config/lootr-common.toml"
    config.parent.mkdir(exist_ok=True)
    prefix = DEV / (stage.name + "-probe-")

    with ZipFile(jar) as package:
        header, *rows = package.read("greytrade/catalog/supply.tsv").decode("utf8").splitlines()
    ordered = sorted(rows, key=lambda row: row.split("\t")[1])
    wire = ("\n".join([header, *ordered]) + "\n").encode("utf8")
    def revision(table):
        return str(5 + int(hashlib.sha256(table).hexdigest()[:15], 16))

    version = revision(wire)
    prices = {f[1]: int(f[3]) for f in (r.split("\t") for r in rows) if f[0] == "GOODS"}
    require(len(prices)==48 and prices["minecraft:iron_ingot"]==8, "格雷供货配置")

    def supplies(history):
        paid = [r.split("\t") for r in history if r.split("\t")[3]=="supply"]
        require(paid and all(len(r)==17 and r[4]==version for r in paid), "订单报价版本")
        require(base64.b64decode(paid[0][10], validate=True)==wire and all(r[10]=="-" for r in paid[1:]),
                "首单报价快照与后续引用")
        return paid

    def charge(order):
        return int(order[-2].split(",")[0]) - int(order[-1].split(",")[0])

    def launch(world, label, *, team=False, refresh=False, restart=False, extra=(), table=wire):
        (stage / "supply.tsv").write_bytes(table)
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
            subprocess.run([java, *extra, "-DsupplyVersion=" + revision(table), "-Xmx2g", "-XX:ActiveProcessorCount=4", "-Dfile.encoding=UTF-8",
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
        if label == "active":
            require("SEARCH_OK" in text and "RED_RANGE_OK" in text, "搜寻或红色音效对照缺失")
        return [line for line in text.splitlines() if line.startswith("PROBE ")]

    def orders(world):
        return (stage / world / "greytrade/orders.tsv").read_text("utf8").splitlines()[1:]

    def omit_confirmation(folder, expected=b"COMMIT"):
        # 仅用于本次测试刚生成的世界，模拟已保存玩家数据但还未提交回执。
        path = folder / "greytrade/orders.tsv"
        lines = path.read_bytes().splitlines(keepends=True)
        require(lines[-1].split(b"\t")[3]==b"resolve" and lines[-1].split(b"\t")[5]==expected, "末行不是预期的订单回执")
        data = b"".join(lines[:-1])
        path.write_bytes(data)
        (folder / "greytrade/backup.tsv").write_bytes(data)
        (folder / "greytrade.head").write_text(hashlib.sha256(data).hexdigest())

    if not equipment and not north_only and not tech:
        control = launch("control", "control")
    shutil.copyfile(jar, mods / jar.name)
    with ZipFile(jar) as package:
        for name in ("quotes","membership","attachments","tech","finds"):
            (stage / (name+".tsv")).write_bytes(package.read("greytrade/catalog/"+name+".tsv"))
    if delivery_only:
        verify_delivery(stage, launch, orders, control, omit_confirmation)
        return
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
        paid = supplies(rows)
        require(len(rows)==12 and len(paid)==4 and all(r[7:10]==["-","-","g"] for r in paid), "泰克应单步入箱")
        require([r[5] for r in paid]==["tacz:sight_coyote","tacz:laser_compact","tacz:extended_mag_3","tacz:stock_militech_b5"]
                and [r[-1] for r in paid]==["1116,1,1,1","1060,0,1,1","956,0,0,1","716,0,0,0"], "泰克三色扣款")
        launch("tech","restore",extra=("-Dtech=restore",))
        require(orders("tech")==rows, "泰克重登后重复入箱或扣款")
        print("泰克三色交易、满背包入箱、重登及重复回执通过")

        # 旧版配件有背包写入阶段。用历史单测生成的 0.4 订单核验新服处理两种存档证据。
        legacy = orders("colors-EXTRACTED")
        pending = legacy[-2].split("\t")
        require(pending[3:7]==["trade","4","tacz:stock_militech_b5","1"], "缺少历史配件订单")
        for label, outcome in (("refund","CANCEL"), ("commit","COMMIT")):
            folder = stage / label
            shutil.copytree(stage / "colors-EXTRACTED", folder)
            omit_confirmation(folder, b"CANCEL")
            launch(label,label,extra=("-Dtech="+label, "-DlegacyOrder="+pending[1]))
            repaired = orders(label)
            final = repaired[-1].split("\t")
            require(repaired[:-1]==legacy[:-1] and final[3:6]==["resolve",pending[1],outcome]
                    and final[-1]==pending[-2 if outcome=="CANCEL" else -1], "历史配件恢复 "+outcome)
        print("旧版配件订单重登后按交付前、后证据分别退还 G 和红色记忆或补确认，未转入空投箱")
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
    trades = supplies(rows)
    require([r[5] for r in trades]==["kit:tacz/taurus943","tacz:22wmr","tacz:taurus943"], "北方订单")
    require([r[9] for r in trades]==["g","g","mixed"] and [charge(r) for r in trades]==[42,6,28],
            "北方起装、子弹和混合支付扣款")
    require(all(r[7:9]==["-","-"] for r in trades[:2]) and
            trades[2][7].split(",")[2]=="minecraft:iron_ingot=8" and
            trades[2][8].split(",")[2]=="-", "空投箱入账时背包变动")
    require([r.split("\t")[3] for r in rows[-4:]]==["supply","supply","supply","resolve"]
            and rows[-1].split("\t")[5]=="COMMIT", "混合支付提交")
    # 保留原北方世界用于缺包、重登和补回执测试。投放副本使用完整枪包。
    def flight(world, timeout):
        shutil.copytree(stage / "north", stage / world)
        flag = "-Dtimeout=" + str(timeout).lower()
        launch(world,world,extra=("-Dnorthern=flight",flag))
        delivered = orders(world)
        require(delivered[:len(rows)]==rows, "投放覆盖原订单")
        events = [r.split("\t") for r in delivered[len(rows):]]
        require([r[3] for r in events]==["dispatch","land","pickup","resolve"]+
                (["expire"] if timeout else ["pickup","resolve"]), "投放、实际落地、分取和回收流水")
        drop, land, first, partial = events[:4]
        require(drop[4:8]==["minecraft:overworld","120","80","120"] and drop[9:11]==["900","terrain"],
                "投放位置、时长或样式不符")
        ground, duration = (74,960) if timeout else (80,900)
        landed = int(land[6])
        require(land[4]==drop[1] and float(land[5])==ground and landed==int(drop[8])+duration,
                "实际落地点或落地时刻错误")
        require(all(r[0]==trades[0][0] and r[-2]==r[-1]==trades[-1][-1] for r in events[:4]),
                "投放身份或余额异常")
        def pickup(claim, result):
            require(claim[4:6]==[drop[0],drop[1]] and result[4:6]==[claim[1],"COMMIT"]
                    and result[0]==claim[0] and landed<=int(claim[6])<landed+6000,
                    "实际领取者、原箱、时刻或回执异常")
        pickup(first,partial)
        require(first[8].split(",")[2].startswith("@tacz:22wmr~") and first[8].split(",")[2].endswith("=64"),
                "购买者领取弹药数量不符")
        if timeout:
            expired=events[4]
            require(expired[0]==drop[0] and expired[4]==drop[1] and int(expired[5])==landed+6000
                    and expired[-2]==expired[-1]==drop[-1],"超时余货退回身份、金额或时间错误")
        else:
            final,complete=events[4:]
            pickup(final,complete)
            require(int(final[6])==landed+5999 and final[0]!=drop[0] and final[-2]==final[-1]==complete[-1]==complete[-2]
                    and sum(slot.startswith("@tacz:taurus943~") for slot in final[8].split(","))==2,
                    "其他玩家领取枪支或余额异常")
        launch(world,"returned" if timeout else "landed",extra=("-Dnorthern=landed",flag))
        require(orders(world)==delivered, "重启后出现额外空投流水")
        print(f"空投从 Y=170 经 {duration} 刻降至 Y={ground}，落地撤伞、离场清理和重建、分批领取、重启核对通过",
              "挖低地面后按实际落地时刻退回余货" if timeout else "跨玩家领空")
    flight("flight",False)
    if north_only:
        flight("timeout",True)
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
    print("北方满背包下单、混合支付、空投箱隔离与重登、缺包拒绝和样本装填通过")
    if north_only:
        return
    (mods / "create.jar").unlink()
    (mods / "tacz.jar").unlink()
    launch("market","market",extra=("-Dmarket=market",))
    original = orders("market")
    players = {i: [row.split("\t") for row in original if row.split("\t")[0].endswith(i)] for i in ("3","4")}
    require(players["4"][-1][5]=="CONFLICT" and len(players["4"])==34+56+60+2,"存档异常未隔离")
    require([r[3] for r in players["3"][4:]]==["supply","supply","resolve","supply","resolve"],"交易流水")
    transactions = supplies(original)
    require(all(charge(r)==prices.get(r[5], 0) for r in transactions), "格雷批价或会员扣款异常")
    require([charge(r) for r in players["3"][4:] if r[3]=="supply"]==[300,0,8], "许可、升级、铁锭扣款")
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
    # 从有成交记录的世界副本冷启动。只改世界内铁锭批价，模组及客户端基准仍用同一份 JAR。
    changed = wire.replace(b"minecraft:iron_ingot\t8\t8\t", b"minecraft:iron_ingot\t8\t16\t")
    require(revision(changed)!=version, "调价样本未生效")
    folder = stage / "reprice"
    shutil.copytree(stage / "market", folder)
    (folder / "greytrade-prices.tsv").write_bytes(changed)
    launch("reprice","reprice",extra=("-Dmarket=reprice","-DoldVersion="+version),table=changed)
    updated = orders("reprice")
    require(updated[:-2]==original, "冷启动后旧交易变化或重复执行")
    new, done = (row.split("\t") for row in updated[-2:])
    require(new[3:7]==["supply",revision(changed),"minecraft:iron_ingot","1"] and charge(new)==16
            and base64.b64decode(new[10], validate=True)==changed
            and done[3:6]==["resolve",new[1],"COMMIT"], "新报价快照、交付或扣款不符")
    print("冷启动改价通过，8 铁由 8 G 调至 16 G，AKM 联动至 320 G，旧单可查且旧价不能再下单")
    verify_delivery(stage, launch, orders, control, omit_confirmation)
    require(launch("control", "old", restart=True) == control[3:5], "旧库存原物变化")
    require(not orders("control"), "旧库存追赠")
    for mode in ("team", "refresh"):
        require(launch(mode, mode, **{mode: True}) == control and not orders(mode), mode)
    (mods / "probe.jar").unlink()
    config.write_text("[conversion]\nrandomise_seed = true\n")
    print("首开对照通过，17 次菜单逐格一致，9 件货物，旧库存和异常配置无发放")


def verify_delivery(stage, launch, orders, control, omit_confirmation):
    active = launch("active", "active", extra=("-Dphysical=true",))
    require(len(control) == 17 and control == active and active[0] == active[1]
            and active[8].count("minecraft:stone") == 27, "逐格对照失败")
    catalog = {key: (int(price), color) for key, price, color in (
        line.split("\t") for line in (stage / "finds.tsv").read_text("utf8").splitlines()[1:])}

    def records(world):
        return [r.split("\t") for r in orders(world)]

    def contents(snapshot):
        slots = snapshot.split(",")
        require(len(slots) == 36, "主背包快照长度不符")
        result = Counter()
        for token in slots:
            if token.startswith(("greytrade:find/", "!greytrade:find/")):
                tagged, count = token.split("=")
                key = tagged.lstrip("!").split("~")[0]
                require(key in catalog and 0 < int(count) <= 64, "未知物品或超限")
                result[key] += int(count)
        return result

    def payout(items):
        price = sum(catalog[k][0]*n for k, n in items.items())
        return [price, *(sum(n for k, n in items.items() if catalog[k][1] == c) for c in "紫金红")]

    def check_pair(pair, kind, player, expected):
        order, done = pair
        require(order[3] == kind and done[3:6] == ["resolve", order[1], "COMMIT"]
                and order[0] == done[0] == player and int(order[2])+1 == int(done[2]), "实物订单或回执不符")
        before, after = map(contents, order[4:6])
        low, high = (before, after) if kind == "grant" else (after, before)
        require(low + expected == high, "实物发放或回收数量不符")
        delta = payout(expected) if kind == "salvage" else [0]*4
        credited = [int(y)-int(x) for x, y in zip(done[-2].split(","), done[-1].split(","), strict=True)]
        require(order[-2] == order[-1] == done[-2] and credited == delta, "回执金额、记忆或入账时点不符")

    rows = records("active")
    require(len(rows) == 36, "首开数量错误")
    owner, other = rows[0][0], rows[4][0]
    bags = {owner: Counter(), other: Counter()}
    for i, x in enumerate([101, 101, 104, 107, 110, 113, 116, 131, 137]):
        opened, confirmed, grant, done = rows[i * 4:i * 4 + 4]
        player = opened[0]
        require(opened[3] == "opened" and confirmed[3:5] == ["confirm", opened[1]]
                and confirmed[0] == player and player.endswith("2" if i == 1 else "1")
                and len(opened[5].split(",")) == (2 if i >= 7 else 1)
                and sorted(int(v) >> 38 for v in opened[6].split(",")) == ([x, x + 1] if i >= 7 else [x]),
                "身份、别名或确认错误")
        item = opened[-3].split(",")[0]
        require(contents(grant[4]) == bags[player], "首开前的背包不符")
        check_pair((grant, done), "grant", player, Counter([item]))
        bags[player][item] += 1
    print("首开预记、到时揭晓、搜寻中原物取放、提前关箱、断线补发、复开防重与红色近场发包通过")
    require(launch("active", "restart", restart=True) == control[3:5], "重启后原物变化")
    require(records("active") == rows, "重启后账本变化")
    shutil.copytree(stage / "active", stage / "transfer")
    launch("transfer", "transfer", restart=True, extra=("-Dtransfer=true",))
    gifted = records("transfer")
    require(gifted[:-2] == rows and gifted[-2][0].endswith("5") and "!greytrade:find/" in gifted[-2][4],
            "存箱、赠送、改名或副手触发额外回收")
    check_pair(gifted[-2:], "salvage", gifted[-2][0], bags[other])

    def repaired(actual, original):
        # 已有玩家存档，唯独最后的确认记录缺失。重登只应替换这条回执的请求号。
        end = len(original)-1
        require(actual[:end] == original[:end] and actual[end][0] == original[end][0]
                and actual[end][2:] == original[end][2:] and actual[end][1] != original[end][1],
                "恢复时未按背包证据补回执")

    (stage / "active/greytrade-mode.txt").write_text("r2000")
    omit_confirmation(stage / "active")
    launch("active", "travel", restart=True, extra=("-Dtravel=true", "-Dvalue="+str(payout(bags[owner])[0])))
    paid = records("active")
    repaired(paid, rows)
    require(len(paid) == len(rows)+2, "冷却、容器、非生存或重复回收产生额外流水")
    check_pair(paid[-2:], "salvage", owner, bags[owner])
    omit_confirmation(stage / "active")
    launch("active", "death", restart=True, extra=("-Ddeath=true",))
    sold = records("active")
    repaired(sold, paid)
    require(len(sold) == len(paid)+2, "连续阵亡后出现额外流水")
    check_pair(sold[-2:], "salvage", other, bags[other])
    print("实物入包、存箱转赠、改名、跨维度、冷却、异地即收、缺回执重启恢复、两次保留背包重生通过")

    launch("full", "full", extra=("-DsavedCargo=full",))
    full = records("full")
    require(len(full) == 6 and full[0][3] == "opened" and full[1][3:5] == ["confirm",full[0][1]]
            and full[2][4].split(",") == ["minecraft:stone=64"]*35+["-"], "满包重开或补发异常")
    item = Counter([full[0][-3].split(",")[0]])
    check_pair(full[2:4], "grant", full[0][0], item)
    check_pair(full[4:], "salvage", full[0][0], item)

    # 从旧账本分别恢复第三件尚未确认、已经撤离但尚未出售的三色货单。
    colors = Counter("greytrade:find/"+name for name in ("spindle","recorder","dossier"))
    for label, keep in (("colored",5), ("prior",7)):
        folder = stage / label
        shutil.copytree(stage / "colors-EXTRACTED",folder)
        path = folder / "greytrade/orders.tsv"
        data = b"".join(path.read_bytes().splitlines(keepends=True)[:keep+1])
        path.write_bytes(data)
        (folder / "greytrade/backup.tsv").write_bytes(data)
        (folder / "greytrade.head").write_text(hashlib.sha256(data).hexdigest())
        prefix = records(label)
        launch(label,label,extra=("-DsavedCargo="+label,))
        result = records(label)
        require(result[:keep] == prefix, "旧账单被改写")
        added = result[keep:]
        player = prefix[0][0]
        if label == "colored":
            require(added[0][3:5] == ["confirm", prefix[-1][1]] and added[-1][-1] == "1136,1,1,1",
                    "迟到确认、三色金额或记忆错误")
            check_pair(added[1:3], "grant", player, colors)
            check_pair(added[3:], "salvage", player, colors)
        else:
            require(prefix[5][3:5] == ["finish","EXTRACTED"] and added[2][3] == "opened"
                    and added[3][3:5] == ["confirm",added[2][1]], "旧存货或新首开错误")
            current = Counter([added[2][-3].split(",")[0]])
            one = Counter(["greytrade:find/spindle"])
            check_pair(added[:2], "grant", player, colors)
            check_pair(added[4:6], "grant", player, current)
            check_pair(added[6:8], "salvage", player, one)
            check_pair(added[8:], "salvage", player, colors+current-one)
    print("满包补发、旧版待确认与已撤离存货转实物、单件和整单回收通过")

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
