"""同一原包分别运行无归航贸易、启用、重启和异常配置的专服。"""
import io
import json
import shutil
import subprocess
from zipfile import ZipFile
from build import ROOT, DEV, WIN_ARGS, archive_data, require


def compare(stage, java, cp, jar, server):
    require("eula=true" in (stage / "eula.txt").read_text("utf8").splitlines(), "未配置许可")
    mods = stage / "mods"
    mods.mkdir()
    shutil.copyfile(stage / "lootr.jar", mods / "lootr.jar")
    subprocess.run(["javac", "--release", "21", "-encoding", "UTF-8", "-proc:none",
                    "-Xlint:all,-classfile", "-Werror", "-cp", cp, "-d", "probe",
                    ROOT / "src/probe/Probe.java"], cwd=stage, check=True)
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

    def launch(world, label, *, team=False, refresh=False, restart=False):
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
            subprocess.run([java, "-Xmx2g", "-XX:ActiveProcessorCount=4", "-Dfile.encoding=UTF-8",
                            "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8", "@" + WIN_ARGS, "nogui"],
                           cwd=stage, input=b"stop\n", stdout=out, stderr=subprocess.STDOUT, check=True, timeout=150)
        text = log.read_text("utf8", errors="replace")
        require(("PROBE_RESTART" if restart else "PROBE_DONE") in text and "All dimensions are saved" in text
                and "/ERROR]" not in text and "127.0.0.1:" in text, str(log))
        return [line for line in text.splitlines() if line.startswith("PROBE ")]

    def orders(world):
        return (stage / world / "greytrade/orders.tsv").read_text("utf8").splitlines()[1:]

    control = launch("control", "control")
    shutil.copyfile(jar, mods / jar.name)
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
    require(launch("control", "old", restart=True) == control[3:5], "旧库存原物变化")
    require(not orders("control"), "旧库存追赠")
    for mode in ("team", "refresh"):
        require(launch(mode, mode, **{mode: True}) == control and not orders(mode), mode)
    (mods / "probe.jar").unlink()
    config.write_text("[conversion]\nrandomise_seed = true\n")
    print("首开对照通过，17 次菜单逐格一致，9 件货物，旧库存和异常配置无发放")
