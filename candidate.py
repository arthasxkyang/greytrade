"""将固定版本的本地构建、操作说明和空白记录表打入本地测试包。"""
import csv
import hashlib
import io
from pathlib import Path
from zipfile import ZipFile, ZipInfo, ZIP_DEFLATED

ROOT = Path(__file__).resolve().parent
OUT = ROOT / "outputs/steam-181/greytrade-mod"
JAR = "greytrade-0.4.0-dev.8.jar"
SHA = "13341566c43cdfec04cdbf01e0501fb2bf757ad86b05348e02026100ea926155"


def package():
    binary = (OUT / JAR).read_bytes()
    if hashlib.sha256(binary).hexdigest() != SHA:
        raise ValueError("构建与 S09 固定样本不符")
    sheet = io.StringIO()
    writer = csv.writer(sheet)
    writer.writerow("匿名编号 路线 趟次 合格首开数 毛收入G 核销G 弹耗发 补弹成本G 其他成本G 净收益G 阵亡次数 结束方式 返程或复活秒 总秒 首证累计箱数 前十箱毛收入G 备注".split())
    for player in "ABC":
        for route in ("补给", "遗迹", "攻坚"):
            for run in range(1, 4):
                writer.writerow([player, route, run] + [""] * 14)
    files = {JAR: binary, "操作说明.md": (ROOT / "docs/s09.md").read_text(encoding="utf-8").encode("utf-8"),
             "真人记录.csv": sheet.getvalue().encode("utf-8-sig")}
    files["SHA256SUMS"] = "".join(
        f"{hashlib.sha256(data).hexdigest()}  {name}\n" for name, data in files.items()
    ).encode()
    buf = io.BytesIO()
    with ZipFile(buf, "w") as archive:
        for name, data in files.items():
            archive.writestr(ZipInfo(name), data, compress_type=ZIP_DEFLATED)
    with ZipFile(buf) as archive:
        if archive.namelist() != list(files) or any(archive.read(k) != v for k, v in files.items()):
            raise ValueError("候选包回读失败")
    target = OUT / "greytrade-s09-local-only.zip"
    target.write_bytes(buf.getvalue())
    if target.read_bytes() != buf.getvalue():
        raise IOError(target)
    checksum = hashlib.sha256(buf.getvalue()).hexdigest()
    target.with_suffix(".zip.sha256").write_text(f"{checksum}  {target.name}\n", encoding="ascii")
    print(target.name, checksum)


if __name__ == "__main__":
    package()
