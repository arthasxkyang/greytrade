"""在仓库根目录执行 python -B checks/candidate_check.py，核验本地候选包。"""
import csv
import hashlib
import io
import itertools
from pathlib import Path
import sys
from unittest.mock import patch
from zipfile import ZipFile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import candidate as c


def check(ok, message):
    if not ok:
        raise ValueError(message)


def verify():
    target = c.OUT / "greytrade-s09-local-only.zip"
    digest = hashlib.sha256(target.read_bytes()).hexdigest()
    check(target.with_suffix(".zip.sha256").read_text().split() == [digest, target.name], "外部摘要")
    check(digest in (c.ROOT / "docs/greytrade-plan.md").read_text("utf-8"), "阶段计划摘要")
    with ZipFile(target) as archive:
        names = [c.JAR, "操作说明.md", "真人记录.csv"]
        check(archive.namelist() == names + ["SHA256SUMS"], "包内文件")
        sums = [f"{hashlib.sha256(archive.read(k)).hexdigest()}  {k}" for k in names]
        check(archive.read("SHA256SUMS").decode().splitlines() == sums, "内件摘要")
        check(archive.read("操作说明.md").decode() == (c.ROOT / "docs/s09.md").read_text("utf-8"), "说明")
        binary = archive.read(c.JAR)
        check(hashlib.sha256(binary).hexdigest() == c.SHA and binary == (c.OUT / c.JAR).read_bytes(), "交付版本")
        with ZipFile(io.BytesIO(binary)) as jar:
            check(jar.testzip() is None, "JAR 完整性")
            check(not any(n.endswith(("Lab.class", "Probe.class", "Test.class")) for n in jar.namelist()), "测试类")
        rows = list(csv.reader(io.StringIO(archive.read("真人记录.csv").decode("utf-8-sig"))))
        expected = list(itertools.product("ABC", ("补给", "遗迹", "攻坚"), "123"))
        check([tuple(row[:3]) for row in rows[1:]] == expected, "路线覆盖")
        check(all(len(row) == 17 for row in rows) and not any(any(row[3:]) for row in rows[1:]), "表格留空")
    with patch.object(Path, "read_bytes", return_value=b"invalid"), patch.object(Path, "write_bytes") as write:
        try:
            c.package()
        except ValueError:
            write.assert_not_called()
        else:
            raise ValueError("未拒绝异常构建")
    print("候选包、双层摘要、说明、真人记录与异常构建拒绝通过", digest)


if __name__ == "__main__":
    verify()
