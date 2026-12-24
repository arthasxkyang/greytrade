"""各工作树共用固定 Java 路径。临时实例只保存本次测试数据。"""
import hashlib
import os
from pathlib import Path
import re
import stat
from tempfile import TemporaryDirectory
from zipfile import ZipFile


ROOT = Path(__file__).resolve().parent
REPO = ROOT.parent.parent if ROOT.parent.name == ".worktrees" else ROOT
LOCAL = REPO.parent / "local-only"
ZULU = "zulu21.54.201-ca-jre21.0.13.1-win_x64"
JAVA_HASH = "888995f738298e22c34c3e4bf72230573360e4b63a19455ec76c0bf59235a972"
# 原 ZIP 根目录以下的相对路径和文件摘要，含空目录，按路径排序。
TREE_HASH = "74aeb6ca40fbc953e4d189e27e26aabede5bf7dc6ec61b3d6ce96a477e5487d4"


def _directory(path):
    info = path.lstat()
    if info.st_file_attributes & stat.FILE_ATTRIBUTE_REPARSE_POINT:
        raise ValueError(f"运行时路径不允许重解析点：{path}")
    if stat.S_ISDIR(info.st_mode):
        return True
    if not stat.S_ISREG(info.st_mode) or info.st_nlink != 1:
        raise ValueError(f"运行时文件类型或链接数异常：{path}")
    return False


def _check_zulu(home):
    def entries(parent):
        for child in parent.iterdir():
            name = child.relative_to(home).as_posix()
            if _directory(child):
                yield name + "/", None
                yield from entries(child)
            else:
                yield name, child

    if not _directory(home):
        raise ValueError(f"缺少运行时目录：{home}")
    tree = hashlib.sha256()
    for name, path in sorted(entries(home)):
        tree.update(name.encode() + b"\0")
        if path:
            with path.open("rb") as stream:
                tree.update(hashlib.file_digest(stream, "sha256").digest())
    if tree.hexdigest() != TREE_HASH:
        raise ValueError(f"Zulu 21 文件与原包不符，请检查并移出异常目录后重试：{home}")


def server_java(runtime):
    """核验指定 ZIP 和已安装文件。首次使用时在同一卷内安装，绝不覆盖已有目录。"""
    import msvcrt

    with runtime.open("rb") as stream:
        if hashlib.file_digest(stream, "sha256").hexdigest() != JAVA_HASH:
            raise ValueError("测试运行时与 Zulu 21 基准不符")
        base = LOCAL / "greytrade-dev/runtimes"
        for parent in (LOCAL, base.parent, base):
            if parent != LOCAL:
                parent.mkdir(exist_ok=True)
            if not _directory(parent):
                raise ValueError(f"运行时父目录异常：{parent}")
        home = base / ZULU
        if not os.path.lexists(home):
            lock = base / "install.lock"
            if os.path.lexists(lock) and _directory(lock):
                raise ValueError(f"运行时锁路径异常：{lock}")
            with lock.open("a+b") as handle:
                handle.seek(0)
                msvcrt.locking(handle.fileno(), msvcrt.LK_LOCK, 1)
                if not os.path.lexists(home):
                    with TemporaryDirectory(dir=base, prefix="install-") as tmp:
                        stream.seek(0)
                        with ZipFile(stream) as archive:
                            archive.extractall(tmp)
                        staged = Path(tmp) / ZULU
                        _check_zulu(staged)
                        staged.rename(home)
    _check_zulu(home)
    return home / "bin/java.exe"


def client_java():
    """客户端与编译器必须来自同一份 PrismLauncher x64 JDK 25。"""
    home = Path(os.environ["APPDATA"]) / "PrismLauncher/java/java-runtime-epsilon"
    if not home.is_absolute() or home.resolve(strict=True) != home:
        raise ValueError(f"PrismLauncher JDK 路径异常：{home}")
    release = home / "release"
    if _directory(release):
        raise ValueError(f"JDK 版本文件异常：{release}")
    version = re.search(r'^JAVA_VERSION="(25(?:\.[0-9]+)*)"$', release.read_text("utf8"), re.M)
    if not version:
        raise ValueError(f"需要 PrismLauncher JDK 25：{home}")
    for exe in (home / "bin/java.exe", home / "bin/javac.exe", home / "bin/server/jvm.dll"):
        if exe.resolve(strict=True) != exe or _directory(exe):
            raise ValueError(f"JDK 文件路径异常：{exe}")
        with exe.open("rb") as stream:
            stream.seek(60)
            stream.seek(int.from_bytes(stream.read(4), "little"))
            if stream.read(6) != b"PE\0\0\x64\x86":
                raise ValueError(f"需要 Windows x64 版 JDK：{exe}")
    print(f"PrismLauncher JDK {version[1]}  {home}", flush=True)
    return home / "bin/java.exe"
