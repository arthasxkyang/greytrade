"""回读回环日志、候选模组和停服账本。"""
import hashlib
from pathlib import Path
import re
import sys
import uuid
from zipfile import ZipFile

from fixture import candidate, digest, launch, PLAYER, PORT, require


def verify_ledger(folder, award):
    world = folder / "server/world"
    orders = (world / "greytrade/orders.tsv").read_bytes()
    require(orders == (world / "greytrade/backup.tsv").read_bytes() == (folder / "before-restart.tsv").read_bytes(),
            "双份账本或重启前后账本不同")
    sha = hashlib.sha256(orders).hexdigest()
    require((world / "greytrade.head").read_bytes() == sha.encode(), "账本摘要错误")
    head, *rows = [row.split("\t") for row in orders.decode().splitlines()]
    require(head[0] == "GT1" and len(head) == 2, "账本头")
    with ZipFile(folder / "server/mods" / candidate.JAR) as jar:
        auto_pay = "greytrade/WorldLedger$Deliver.class" in jar.namelist()
        catalog = jar.read("greytrade/catalog/finds.tsv").decode("utf8").splitlines()[1:]
    expected = ["opened", "confirm"] + (["deliver"] if auto_pay else ["finish", "sell"])
    require([r[3] for r in rows] == expected, "操作序列")
    player = str(uuid.UUID(launch.offline_id(PLAYER)))
    require(all(r[0] == player and int(r[2]) == i for i, r in enumerate(rows)), "玩家或修订")
    require(rows[1][4] == rows[0][1] and rows[2][4] == ("0.4" if auto_pay else "EXTRACTED"), "首开确认或交货结果")
    item, version, price, color = rows[0][-3].split(",")
    require("\t".join((item, price, color)) in catalog, "货单和内置目录不一致")
    require(rows[0][-3] == rows[1][-3] and version == "0.4" and int(price) > 0 and
            award == f"{item.removeprefix('greytrade:find/')} {color} {price} G", "首开与核销物品")
    require(all(r[-2] == "0,0,0,0" for r in rows) and all(r[-1] == "0,0,0,0" for r in rows[:-1]), "提前入账")
    require(rows[-1][-1].split(",") == [price, *(str(int(color == c)) for c in "紫金红")], "核销金额或记忆")
    return head[1], sha, len(rows)


def verify(folder):
    def log(name):
        return (folder / (name + ".log")).read_text("utf8", errors="replace")

    client, server, restart = map(log, ("client", "server", "restart"))
    require("Server VM 25." in client, "客户端 Java 版本")
    version = candidate.JAR.removeprefix("greytrade-").removesuffix(".jar")
    for data in (client, server, restart):
        for mod in ("0.4.0 (voxy)", "0.3.5-neoforge-1.21.1 (vss)", f"{version} (greytrade)"):
            require(mod in data, mod)
        require("ModMismatchDisconnectedScreen" not in data and "may not be sent to the client!" not in data,
                "模组通道协商失败")
    for data in (server, restart):
        for key in ("Server VM 21.", f"Starting Minecraft server on 127.0.0.1:{PORT}", "Done (",
                    "Saved the game", "All dimensions are saved"):
            require(key in data, key)
    joins = server.split(PLAYER + " joined the game")
    require(len(joins) == 3, "专服未记录两次登录")
    for session in joins[1:]:
        active = session.split(PLAYER + " left the game", 1)[0]
        require("UDP authentication complete with /127.0.0.1" in active and
                f"Player {PLAYER} registered for VSS LOD sync" in active, "会话缺少 UDP 认证或 VSS 注册")
    packed = [int(n) for n in re.findall(r"(\d+) existing chunks packed", server)]
    debug = (folder / "client/logs/debug.log").read_text("utf8", errors="replace")
    sessions = debug.split(f"Connecting to 127.0.0.1, {PORT}")[1:]
    require(len(sessions) == 2, "客户端连接次数不符")
    for session in sessions:
        totals = re.findall(r"LOD columns received: total=([1-9]\d*), bytes=([1-9]\d*)", session)
        require(totals and re.search(r"\bcolumnsAccepted=[1-9]\d*", session), "没有远景收包或入队记录")
        print("远景接收采样（列，字节）", *max((int(n), int(b)) for n, b in totals))
    parts = client.split("INTERRUPT_MS ")
    require(len(parts) == 2 and "LAB_FAIL" not in client, "中断流程异常")
    for data in parts:
        require("Voxy instance: enabled=true rendering=true ingest=true" in data and
                "Voxy render system created" in data, "缺少 Voxy 渲染器初始化记录")
        require("VSS LOD session ready: distance=128 chunks, generation=enabled" in data, "缺少远景同步会话")
    for key in ("SHOP_OK 0 ", "SHOP_OK 1 ", "SHOP_OK 2 ", "CROSS_OK", "CLIENT_OK", "SLOTS_OK", "REJOIN_OK"):
        require(client.count(key) == 1, key)
    delay = int(parts[1].splitlines()[0])
    require(2000 <= delay < 5000, "未在读条中断开")
    award, = re.findall(r"^LAB_OK (.+)$", parts[1], flags=re.M)
    identity, sha, order_count = verify_ledger(folder, award)
    for data in (server, restart):
        require(f"账本 {identity}，账户 1，订单 {order_count}，待核 0" in data, "专服账本状态")
    require(f"账本 {identity}，账户 0，订单 0，待核 0" in server, "初始账本不为空")
    jar = folder / "server/mods" / candidate.JAR
    require(digest(jar) == candidate.SHA, "服务端候选摘要")
    with ZipFile(jar) as prod, ZipFile(folder / "client/mods" / candidate.JAR) as lab:
        if "greytrade/ShopView.class" in prod.namelist():
            require(client.count("NATIVE_UI_OK") == 1, "缺少原生三店检查结果")
        require(lab.namelist() == prod.namelist() + ["greytrade/Lab.class"] and
                all(prod.read(k) == lab.read(k) for k in prod.namelist()), "客户端候选副本内容")
    print("三店、跨店、复开、断线重连、VSS 与 Sable 双次会话通过")
    print("VSS 已有区块打包数（取样）", max(packed, default="无记录"))
    print("OpenGL GL_INVALID_OPERATION 日志条数", client.count("GL_INVALID_OPERATION"),
          "其中帧缓冲绑定", client.count("Framebuffer name must be generated before being bound"))
    print("读条中断毫秒", delay, "全价核销", award, "重启账本 SHA-256", sha)


if __name__ == "__main__":
    verify(Path(sys.argv[1]))
