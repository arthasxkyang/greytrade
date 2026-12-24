"""固定 Java 25 客户端与 Java 21 专服，执行本机联机版回环回归。"""
from contextlib import contextmanager
import subprocess
import time
import uuid

from fixture import build, launch, PLAYER, PORT, prepare, require
from verify import verify

FLAGS = ["-Dhttps.proxyHost=127.0.0.1", "-Dhttps.proxyPort=1", "-Dhttp.proxyHost=127.0.0.1",
         "-Dhttp.proxyPort=1", "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-XX:ActiveProcessorCount=8"]


def command(proc, text):
    proc.stdin.write((text + "\n").encode("utf8"))
    proc.stdin.flush()


def wait(proc, log, key, seconds, client=None):
    until = time.monotonic() + seconds
    while time.monotonic() < until:
        if proc.poll() is not None or (client and client.poll() is not None):
            raise RuntimeError(f"进程在 {key} 前退出")
        if key.encode() in log.read_bytes():
            return
        time.sleep(0.5)
    raise TimeoutError(key)


@contextmanager
def dedicated(server, log):
    cmd = [build.server_java(build.default_runtime()), "-Xms1G", "-Xmx16G", *FLAGS,
           "-Dterminal.jline=false", "-Dterminal.ansi=false", "@" + build.WIN_ARGS, "nogui"]
    require("server-ip=127.0.0.1" in (server / "server.properties").read_text("utf8").splitlines(), "地址不符")
    with log.open("xb") as out:
        proc = subprocess.Popen(cmd, cwd=server, stdin=subprocess.PIPE, stdout=out, stderr=subprocess.STDOUT)
        try:
            yield proc
        finally:
            if proc.poll() is None:
                try:
                    proc.communicate(b"stop\n", timeout=150)
                except subprocess.TimeoutExpired:
                    proc.kill()
                    proc.wait()
                    raise
        require(proc.returncode == 0, "专服退出异常")


def connect(folder):
    game, server = folder / "client", folder / "server"
    log = folder / "server.log"
    cmd = launch.command(build.client_java(), game, PLAYER, 12, False)
    cmd[1:1] = [*FLAGS, "-Dgreytrade.testPort=" + str(PORT)]
    cmd += ["--width", "960", "--height", "720", "--quickPlayMultiplayer", f"127.0.0.1:{PORT}"]
    with dedicated(server, log) as proc, (folder / "client.log").open("xb") as out:
        wait(proc, log, "Done (", 360)
        require(f"Starting Minecraft server on 127.0.0.1:{PORT}" in log.read_text("utf8", errors="replace"),
                "没有在指定回环地址启动")
        client = subprocess.Popen(cmd, cwd=game, stdout=out, stderr=subprocess.STDOUT)
        try:
            command(proc, "greytrade status\ngreytrade ledger\ngamerule keepInventory true\n"
                          "gamerule doMobSpawning false\ntime set day\nweather clear")
            wait(proc, log, PLAYER + " joined the game", 420, client)
            command(proc, f"tp {PLAYER} 209.5 69 76.5\nsetblock 209 70 78 air\nsetblock 209 69 78 air\n"
                          'setblock 209 69 78 lootr:lootr_chest{LootTable:"minecraft:chests/simple_dungeon",LootTableSeed:12345L}')
            print("合成账号首连，开始三店及货单检查", flush=True)
            command(proc, "vss generation get")
            pending = [b"CLIENT_OK", b"REJOIN_OK"]
            until = time.monotonic() + 280
            while client.poll() is None:
                if proc.poll() is not None or time.monotonic() >= until:
                    raise RuntimeError("联机操作超时或专服退出")
                if pending and pending[0] in (folder / "client.log").read_bytes():
                    command(proc, "vss generation stats")
                    pending.pop(0)
                time.sleep(1)
            require(client.returncode == 0, "客户端退出异常")
        finally:
            if client.poll() is None:
                client.kill()
                client.wait()
        command(proc, "greytrade ledger\nsave-all flush")
        wait(proc, log, "Saved the game", 90)
    require(b"LAB_OK " in (folder / "client.log").read_bytes(), "联机流程未完成")


def restart(folder):
    log = folder / "restart.log"
    server = folder / "server"
    orders = server / "world/greytrade/orders.tsv"
    (folder / "before-restart.tsv").write_bytes(orders.read_bytes())
    with dedicated(server, log) as proc:
        wait(proc, log, "Done (", 360)
        command(proc, "greytrade ledger\nsave-all flush")
        wait(proc, log, "Saved the game", 90)


def main():
    build.DEV.mkdir(exist_ok=True)
    folder = build.DEV / ("paired-" + uuid.uuid4().hex[:8])
    folder.mkdir()
    print("隔离目录", folder, flush=True)
    prepare(folder, PORT)
    connect(folder)
    restart(folder)
    verify(folder)


if __name__ == "__main__":
    main()
