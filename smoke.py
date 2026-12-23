"""在新建的回环专服中验证模组入口。沿用本地原包的许可文件和加载参数。"""
import shutil
import subprocess
import time


def verify(stage, java, jar, args, evidence):
    if "eula=true" not in (stage / "eula.txt").read_text("utf8").splitlines():
        raise RuntimeError("本地服务端未配置许可，无法进行启动检查")
    mods = stage / "mods"
    mods.mkdir()
    shutil.copyfile(jar, mods / jar.name)
    (stage / "server.properties").write_text(
        "server-ip=127.0.0.1\nserver-port=0\nonline-mode=true\nwhite-list=true\nenforce-whitelist=true\n"
        "enable-query=false\nenable-rcon=false\nenable-status=false\nmax-players=1\n"
        "view-distance=2\nsimulation-distance=3\nlevel-type=minecraft\\:flat\n"
        "generator-settings={\"layers\":[{\"block\":\"minecraft:bedrock\",\"height\":1}],\"biome\":\"minecraft:plains\"}\n"
        "generate-structures=false\nlevel-name=smoke\nlevel-seed=1234\n", encoding="ascii")
    log = evidence / f"{jar.stem}-{stage.name}.log"

    def send(line):
        server.stdin.write((line + "\n").encode("ascii"))
        server.stdin.flush()

    def wait_for(marker, timeout):
        deadline = time.monotonic() + timeout
        while time.monotonic() < deadline and server.poll() is None:
            if marker in log.read_text("utf8", errors="replace"):
                return
            time.sleep(0.25)
        raise RuntimeError(f"未检测到 {marker!r}，请查看 {log}")

    print("隔离服记录", log, flush=True)
    with log.open("xb") as out:
        server = subprocess.Popen([java, "-Xms512m", "-Xmx2g", "-XX:ActiveProcessorCount=4",
                                   "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Dstderr.encoding=UTF-8",
                                   "-Dterminal.jline=false", "-Dterminal.ansi=false", "@" + args, "nogui"],
                                  stdin=subprocess.PIPE, stdout=out, stderr=subprocess.STDOUT, cwd=stage)
        try:
            wait_for("Done (", 150)
            send("greytrade status")
            wait_for("搜获物 36，房间 125，供货 48，会员 21，枪械 78，弹药 24，扩展 9，配件 126", 15)
            for path, label in [("extract", "撤离"), ("death", "阵亡")]:
                send("greytrade preview " + path)
                wait_for(label + "试算 | 三色货单 1136 G，外部记忆紫 1、金 1、红 1。未写入账户。", 15)
        finally:
            if server.poll() is None:
                try:
                    send("stop")
                    server.wait(timeout=60)
                except (BrokenPipeError, subprocess.TimeoutExpired):
                    server.kill()
                    server.wait()
            server.stdin.close()
    text = log.read_text("utf8", errors="replace")
    if server.returncode or "All dimensions are saved" not in text or "127.0.0.1:" not in text:
        raise RuntimeError(f"未确认隔离服正常启动并保存退出，详见 {log}")
    print("NeoForge 专服启动、目录、双路径回收试算及保存退出通过")
