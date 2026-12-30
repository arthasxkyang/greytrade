"""从新蒸程的现有库离线构建 Java 21 模组，验证通过后才发布本地构建产物。"""
from argparse import ArgumentParser
from hashlib import file_digest
import csv
import io
import json
import lzma
import os
from pathlib import Path
import re
import shutil
import subprocess
import struct
from tempfile import TemporaryDirectory
import tomllib
import zlib
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

from runtimes import JAVA_HASH, client_java, server_java

ROOT = Path(__file__).resolve().parent
DATA = ROOT / "outputs/steam-181/grey-trade/data"
OUT = ROOT / "outputs/steam-181/greytrade-mod"
DEV = ROOT / "build"
MODS = ROOT / "src/main/resources/META-INF/neoforge.mods.toml"
VERSION = tomllib.loads(MODS.read_text("utf8"))["mods"][0]["version"]
WIN_ARGS = "libraries/net/neoforged/neoforge/21.1.264/win_args.txt"
SERVER_HASH = "15c8de0a7ff21aa1a704f68f1dbb0a7e83f7ee87e0264ce1c2c30202273d37b2"


def require(ok, reason):
    if not ok:
        raise ValueError(reason)


def archive_data(archive, key):
    """V1.8 自解压归档使用 ZIP 方法 95。只从已核对的归档读取指定条目。"""
    meta = archive.getinfo(key)
    require(meta.file_size <= 256 * 1024**2, key)
    if meta.compress_type != 95:
        return archive.read(meta)
    f = archive.fp
    f.seek(meta.header_offset)
    header = f.read(30)
    require(header[:4] == b'PK\x03\x04', key)
    f.seek(sum(struct.unpack('<HH', header[26:30])), 1)
    data = lzma.decompress(f.read(meta.compress_size), memlimit=320 * 1024**2)
    require(len(data) == meta.file_size and zlib.crc32(data) == meta.CRC, key)
    return data


def default_runtime():
    for parent in ROOT.parents:
        local = parent / "local-only"
        if local.is_dir():
            for jre in local.glob("*/friends-win/deps/jre.zip"):
                if digest(jre) == JAVA_HASH:
                    return jre
    return ROOT / "local-only/jre.zip"


def digest(path):
    with path.open("rb") as f:
        return file_digest(f, "sha256").hexdigest()


def prepare(server, runtime, stage, smoke):
    require(digest(server) == SERVER_HASH, "服务端归档与新蒸程 V1.8 基准不符")
    java = server_java(runtime)
    print("专服与单元测试", java, flush=True)
    with ZipFile(server) as z:
        names = {n.partition("/")[2]: n for n in z.namelist() if not n.endswith("/")}
        args = archive_data(z, names[WIN_ARGS]).decode("utf8")
        libraries = next(s for s in args.splitlines() if s.startswith("-DlegacyClassPath="))
        cp = libraries.partition("=")[2].split(";")
        cp += [Path(WIN_ARGS).parent.as_posix() + f"/neoforge-21.1.264-{side}.jar"
               for side in ("server", "universal")]
        # NeoForge 服务端补丁只含已改写的类，其余类取自同一版本的重映射游戏库。
        cp.append("libraries/net/minecraft/server/1.21.1-20240808.144430/server-1.21.1-20240808.144430-srg.jar")
        lootr = "mods/lootr-neoforge-1.21.1-1.11.38.127.jar"
        (stage / "lootr.jar").write_bytes(archive_data(z, names[lootr]))
        cp.append("lootr.jar")
        selected = set(cp[:-1])
        tacz = "mods/tacz-neoforge-1.21.1-1.1.8-hotfix-r7.jar"
        (stage / "tacz.jar").write_bytes(archive_data(z, names[tacz]))
        cp.append("tacz.jar")
        if smoke:
            selected.update(n for n in names if n.startswith("libraries/") and n.endswith(".jar"))
            selected.update((WIN_ARGS, "eula.txt"))
        for n in sorted(selected):
            require(n == "eula.txt" or (re.fullmatch(r"libraries/[a-zA-Z0-9_+./-]+", n)
                                        and ".." not in n.split("/")), n)
            p = stage / n
            p.parent.mkdir(parents=True, exist_ok=True)
            p.write_bytes(archive_data(z, names[n]))
    return java, os.pathsep.join(cp)


def verify_tables(model, tables):
    """以同一版市场目录为准，拒绝只更新了部分表的构建。"""
    def check(name, header, rows):
        actual = list(csv.reader(io.StringIO(tables[name].decode("utf8")), delimiter="\t"))
        expected = [header.split(), *[[str(v) for v in row] for row in rows]]
        require(actual == expected, f"{name}.tsv 与 market.json 不一致")

    check("finds", "id price color", ((x["id"], x["price"], x["color"]) for x in model["finds"]))
    check("rolls", "table structure weights", ((x["id"], x["structure"], ",".join(map(str, x["ppm"])))
          for x in model["rules"] if "ppm" in x))
    check("membership", "type tier iron diamond permits", ((x["type"], x["tier"], x["iron"], x["diamond"],
          x["permits"]) for x in model["levels"]))
    check("attachments", "id tier price", ((x["id"], x["tier"], x["price"]) for x in model["attachments"]))


def resources():
    model = json.loads((DATA / "market.json").read_text("utf8"))
    require((model["version"], model["lootVersion"]) == ("0.4", "0.2"), "目录版本不符")
    quotes = io.StringIO()
    writer = csv.writer(quotes, delimiter="\t", lineterminator="\n")
    writer.writerow(["kind", "id", "price", "count", "type", "tier", "ammo"])
    for group, kind in [("goods", "GOODS"), ("guns", "GUN"), ("ammo", "AMMO"), ("extended", "EXTRA")]:
        for q in model[group]:
            writer.writerow([kind, q["id"], q["price"], q.get("count", 1),
                             q.get("type", ""), q.get("tier", ""), q.get("ammo", "")])
    files = {
        "greytrade.mixins.json": (ROOT / "src/main/resources/greytrade.mixins.json").read_text("utf8").encode("utf8"),
        "META-INF/LICENSE": (ROOT / "LICENSE").read_text("utf8").encode("utf8"),
        "META-INF/MANIFEST.MF": b"Manifest-Version: 1.0\r\nFMLModType: MOD\r\n\r\n",
        "META-INF/neoforge.mods.toml": MODS.read_text("utf8").encode("utf8"),
        "greytrade/catalog/loot_aliases.tsv": (ROOT / "src/main/resources/loot_aliases.tsv").read_bytes(),
        "greytrade/catalog/tech.tsv": (ROOT / "src/main/resources/tech.tsv").read_text("utf8").encode("utf8"),
        "greytrade/catalog/north.tsv": (ROOT / "src/main/resources/north.tsv").read_text("utf8").encode("utf8"),
        "greytrade/catalog/supply.tsv": (ROOT / "src/main/resources/supply.tsv").read_text("utf8").encode("utf8"),
        "greytrade/catalog/quotes.tsv": quotes.getvalue().encode("utf8"),
    }
    tables = {name: (DATA / f"{name}.tsv").read_bytes()
              for name in ("finds", "rolls", "membership", "attachments")}
    verify_tables(model, tables)
    for name, content in tables.items():
        files[f"greytrade/catalog/{name}.tsv"] = content
    from interface import resources as ui_resources
    files.update(ui_resources(model))
    return files


def javac_args():
    return [client_java().with_name("javac.exe"), "--release", "21", "-encoding", "UTF-8", "-proc:none",
            "-Xlint:all,-classfile", "-Werror"]


def compile_jar(stage, java, cp):
    javac = javac_args()
    from interface import client_path
    cp = client_path(ROOT) + os.pathsep + cp
    sources = sorted((ROOT / "src/main/java").rglob("*.java"))
    subprocess.run([*javac, "-cp", cp, "-d", "classes", *sources], check=True, cwd=stage)
    jar = stage / f"greytrade-{VERSION}.jar"
    files = resources()
    for path in sorted((stage / "classes").rglob("*.class")):
        name = path.relative_to(stage / "classes").as_posix()
        data = path.read_bytes()
        require(name.startswith("greytrade/") and "Test" not in name and data[:8] == b"\xca\xfe\xba\xbe\0\0\0A", name)
        files[name] = data
    require("greytrade/GreyTrade.class" in files, "缺失模组入口")
    with ZipFile(jar, "x") as z:
        for name, data in files.items():
            z.writestr(ZipInfo(name), data, compress_type=ZIP_DEFLATED, compresslevel=9)
    with ZipFile(jar) as z:
        require(z.testzip() is None and {n: z.read(n) for n in z.namelist()} == files, "JAR 校验失败")
    tests = sorted((ROOT / "src/test/java").rglob("*.java"))
    subprocess.run([*javac, "-cp", jar.name, "-d", "tests", *tests], cwd=stage, check=True)
    for test, params in [("BundledCatalogTest", []), ("TradeRulesTest", [DATA / "membership.tsv"]),
                         ("FindRulesTest", [DATA]), ("LedgerTest", []), ("LedgerAudit", []), ("MarketTest", []),
                         ("InterfaceTest", []), ("ShopViewTest", []), ("ShopLinkTest", []),
                         ("RevealTest", []), ("RevealLayoutTest", []),
                         ("SupplyPricesTest", []), ("SupplyMarketTest", []), ("SupplyDeliveryTest", []), ("DeliverTest", [])]:
        subprocess.run([java, "-Dstdout.encoding=UTF-8", "-ea", "-cp", jar.name + os.pathsep + "tests",
                        "greytrade." + test, *params], cwd=stage, check=True)
    return jar


def main():
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("--server", type=Path, default=Path.home() / "Downloads/你好新蒸程1.8-Server.exe")
    parser.add_argument("--runtime", type=Path, default=default_runtime())
    parser.add_argument("--tech", action="store_true", help="单独诊断 TaCZ Tweaks 配件和交易恢复")
    parser.add_argument("--north", action="store_true", help="只运行北方交易与重启检查")
    parser.add_argument("--equipment", action="store_true", help="隔离核验九件扩展装备")
    parser.add_argument("--delivery", action="store_true", help="单独核对搜获物入包、旧货补发和随地回收")
    parser.add_argument("--probe", action="store_true", help="隔离对照 Lootr 原物和首开记录")
    parser.add_argument("--smoke", action="store_true", help="使用临时空世界验证加载与只读命令")
    opts = parser.parse_args()
    DEV.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=DEV, prefix="build-") as folder:
        stage = Path(folder)
        java, cp = prepare(opts.server, opts.runtime, stage, opts.smoke or opts.probe or opts.equipment or opts.north or opts.tech or opts.delivery)
        jar = compile_jar(stage, java, cp)
        if opts.delivery:
            from probe import compare
            require(not (opts.probe or opts.smoke or opts.equipment or opts.north or opts.tech), "交货专项使用独立实例")
            compare(stage, java, cp, jar, opts.server, delivery_only=True)
            return
        if opts.tech:
            from probe import compare
            require(not (opts.probe or opts.smoke or opts.equipment or opts.north), "泰克诊断使用独立实例")
            compare(stage, java, cp, jar, opts.server, tech=True)
            return
        if opts.north:
            from probe import compare
            require(not (opts.probe or opts.smoke or opts.equipment), "北方单测使用独立实例")
            compare(stage, java, cp, jar, opts.server, north_only=True)
            return
        if opts.equipment:
            from probe import compare
            require(not (opts.probe or opts.smoke), "扩展装备使用独立实例")
            compare(stage, java, cp, jar, opts.server, equipment=True)
            return
        if opts.probe:
            from probe import compare
            compare(stage, java, cp, jar, opts.server)
        if opts.smoke:
            from smoke import verify
            verify(stage, java, jar, WIN_ARGS, DEV)
        OUT.mkdir(parents=True, exist_ok=True)
        output = OUT / jar.name
        shutil.copyfile(jar, output)
        require(digest(output) == digest(jar), "输出校验失败")
        checksum = digest(output)
        output.with_suffix(".jar.sha256").write_text(f"{checksum}  {output.name}\n", encoding="ascii")
        print(output, checksum)


if __name__ == "__main__":
    main()
