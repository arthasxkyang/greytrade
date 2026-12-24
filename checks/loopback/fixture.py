"""由本机联机版和已核验的服务端发行文件生成独立的 R2000 测试副本。"""
from hashlib import sha512
import json
from pathlib import Path
import shutil
import stat
import subprocess
import sys
import uuid
from zipfile import ZipFile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
sys.path.insert(0, str(ROOT))
import build
import candidate
import interface
from build import require, digest
from runtimes import LOCAL

sys.path.insert(0, str(LOCAL / "zjvma-181"))
import launch

WORLD = LOCAL / "steam-lab-r2/R2000-private-world.zip"
MAP_SHA = "b7e282ab0e09b7c41571e33b9da8d2ae30756ad70352888d9566524379c62799"
SERVER = Path.home() / "Downloads/你好新蒸程1.8-Server.exe"
NEO = LOCAL / "voxy-20261216/stage" / launch.VOXY
NEO_SHA = "baf6e8db4a35f34576ccfcc0739f2fad6ad12a9931757b3963b761ed3c9b9317"
DISABLED = {"mods/voxy-0.2.16-beta+1.21.11.jar", "mods/Voxy World Gen V2-neoforge-1.21.1-2.4.2.jar"}
PLAYER = "TrialUI"
PORT = 39421
MOD = candidate.OUT / candidate.JAR
EXCLUDE = {"config/fancymenu_data/last_world.fmdata", "config/NoChatReports/NCR-Encryption.json",
           "config/NoChatReports/NCR-ServerPreferences.json", "config/tacztweaks-backup-v1.json",
           "config/ftbquests.zip", "config/almanac-common.toml.migrated"}


def snapshot_client(game):
    src = launch.MULTIPLAYER
    launch.verify_content(src, launch.ROOT / "assets/indexes/17.json")

    def ignore(folder, files):
        skip = shutil.ignore_patterns("*.bak*", "*.old", "*.log", "*.cached", "*History.json",
                                      "chat*.key", "*.pem", "*.key", "servers.dat*", "accounts.json")(folder, files)
        for filename in files:
            path = Path(folder) / filename
            require(not path.lstat().st_file_attributes & stat.FILE_ATTRIBUTE_REPARSE_POINT, "实例目录含链接")
            if path.relative_to(src).as_posix() in EXCLUDE:
                skip.add(filename)
        return skip

    # 只取运行所需目录。不复制账户、服务器列表、世界、地图缓存及历史记录。
    for name in ("mods", "config", "defaultconfigs", "kubejs", "tacz", "ldlib2",
                 "resourcepacks", "shaderpacks"):
        source = src / name
        require(source.resolve() == source and source.is_dir(), name)
        shutil.copytree(source, game / name, ignore=ignore)
    options = (src / "options.txt").read_text("utf8").splitlines()
    filtered = [line for line in options if line.partition(":")[0] not in
                {"lastServer", "fullscreen", "pauseOnLostFocus", "onboardAccessibility", "skipMultiplayerWarning"}]
    filtered += ["fullscreen:false", "pauseOnLostFocus:false", "onboardAccessibility:false", "skipMultiplayerWarning:true"]
    (game / "options.txt").write_text("\n".join(filtered) + "\n", "utf8")
    mods = sorted((game / "mods").glob("*.jar"))
    require(len(mods) == 273 and all(digest(p) == digest(src / "mods" / p.name) for p in mods), "客户端模组差异")
    for name in ("voxy-config.json", "voxy-client.toml", "vss-client-config.json", "iris.properties"):
        require(digest(game / "config" / name) == digest(src / "config" / name), name)
    voxy = launch.read_json(game / "config/voxy-config.json")
    vss = launch.read_json(game / "config/vss-client-config.json")
    require(voxy["enabled"] and voxy["enable_rendering"] and voxy["ingest_enabled"] and vss["receiveServerLods"],
            "当前客户端未开启 Voxy 渲染、记录或 VSS 接收")
    print("联机客户端", len(mods), "Voxy", voxy["section_render_distance"], "VSS", vss["lodDistanceChunks"],
          "预测", vss["enablePrediction"], flush=True)


def snapshot_server(server, port):
    require(digest(SERVER) == build.SERVER_HASH and digest(NEO) == NEO_SHA, "专服或 Neo-Voxy 校验失败")
    require(digest(WORLD) == MAP_SHA, "R2000 初始副本校验失败")
    # 固定原包，移除未加载的 Fabric JAR 和另一套地形同步。只取原包必要文件。
    with ZipFile(SERVER) as z:
        for item in z.namelist():
            key = item.partition("/")[2]
            if key.endswith("/") or key in DISABLED or key in EXCLUDE or key.startswith("config/chunky/tasks/"):
                continue
            if key.partition("/")[0] not in ("mods", "config", "defaultconfigs", "kubejs", "tacz",
                                             "ldlib2", "libraries", "eula.txt"):
                continue
            if key == "mods/" + launch.VSS + ".disabled":
                key = key.removesuffix(".disabled")
            path = server / key
            require(path.resolve().is_relative_to(server), "归档路径异常")
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(build.archive_data(z, item))
    mods = server / "mods"
    shutil.copyfile(NEO, mods / NEO.name)
    require(sha512((mods / launch.VSS).read_bytes()).hexdigest() == launch.VSS_SHA512, "VSS 校验失败")
    require(len(list(mods.glob("*.jar"))) == 246, "专服模组数不符")
    with ZipFile(WORLD) as z:
        z.extractall(server)
    require((server / "world/level.dat").is_file() and not (server / "world/playerdata").exists(), "地图含玩家档")
    path = server / "config/vss-server-config.json"
    settings = launch.read_json(path)
    for field in ("serverIdentity", "nodeIdentity"):
        settings[field] = str(uuid.uuid4())
    require(settings["enabled"] and settings["enableChunkGeneration"] and settings["lodDistanceChunks"] == 128
            and settings["totalBandwidthBytesPerSecond"] == 1000000, "专服 VSS 参数不符")
    path.write_text(json.dumps(settings, ensure_ascii=False, indent=2), "utf8")
    (server / "server.properties").write_text(
        f"server-ip=127.0.0.1\nserver-port={port}\nwhite-list=true\nenforce-whitelist=true\n"
        "online-mode=false\nenforce-secure-profile=false\nenable-status=false\nenable-rcon=false\nenable-query=false\n"
        "view-distance=10\nsimulation-distance=8\ndifficulty=normal\ngamemode=survival\nallow-flight=true\n"
        "spawn-protection=0\n", "ascii")
    (server / "whitelist.json").write_text(json.dumps([dict(name=PLAYER, uuid=str(uuid.UUID(launch.offline_id(PLAYER))))]), "ascii")
    print("R2000 专服 246 模组，含 Neo-Voxy、VSS，视距 10，模拟 8", flush=True)


def prepare(folder, port):
    game, server = folder / "client", folder / "server"
    snapshot_client(game)
    snapshot_server(server, port)
    require(digest(MOD) == candidate.SHA, "请先构建并核对 S09 候选")
    shutil.copyfile(MOD, server / "mods" / MOD.name)
    jar = game / "mods" / MOD.name
    shutil.copyfile(MOD, jar)
    args = (server / build.WIN_ARGS).read_text("utf8").splitlines()
    cp = next(line.split("=", 1)[1] for line in args if line.startswith("-DlegacyClassPath="))
    paths = [interface.client_path(ROOT), jar, *(server / p for p in cp.split(";")),
             server / Path(build.WIN_ARGS).parent / "neoforge-21.1.264-universal.jar"]
    subprocess.run([*build.javac_args(), "-cp", ";".join(map(str, paths)), "-d", folder / "classes",
                    HERE / "Lab.java"], check=True, cwd=folder)
    with ZipFile(jar, "a") as z:
        z.write(folder / "classes/greytrade/Lab.class", "greytrade/Lab.class")
    require(digest(server / "mods" / MOD.name) == digest(MOD) == candidate.SHA, "专服模组副本错误")
    return game, server
