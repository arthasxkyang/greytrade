"""从 OFL.txt 所列的原始 OTF 重建预览字体，依赖 fonttools[woff]。"""
from hashlib import sha256
from pathlib import Path
import sys

from fontTools import subset
from fontTools.ttLib import TTFont

ROOT = Path(__file__).resolve().parent
DIGEST = "0e3981ab552231b5a2a870f2b61741903a4bf25c23ef5aeb05fdced1b3c7af4d"


def build(source):
    if sha256(source.read_bytes()).hexdigest() != DIGEST:
        raise ValueError("需要未经修改的 unifont-16.0.04.otf")
    chars = set("×÷±—…·、“”‘’《》【】「」￥％？！。，：；（）－＋→←↑↓★☆✓✗　")
    chars.update(chr(i) for i in range(32, 127))
    for path in ROOT.parent.iterdir():
        if path.suffix in {".js", ".css", ".html"}:
            chars.update(c for c in path.read_text("utf8") if ord(c) >= 32)
    points = set(map(ord, chars))
    font = TTFont(source, recalcTimestamp=False)
    opts = subset.Options()
    opts.name_IDs = ["*"]
    selection = subset.Subsetter(options=opts)
    selection.populate(unicodes=points)
    selection.subset(font)
    family, name = "Greytrade Pixel", "GreytradePixel"
    changes = {
        1: family, 3: name + "-16.0.04", 4: family, 6: name,
        13: (ROOT / "OFL.txt").read_text("utf8"), 14: "https://openfontlicense.org/",
    }
    for key, text in changes.items():
        font["name"].setName(text, key, 3, 1, 0x409)
    font["CFF "].cff.fontNames = [name]
    out = ROOT / "pixel.woff2"
    font.flavor = "woff2"
    font.save(out)
    check = TTFont(out)
    missing = points.difference(check.getBestCmap())
    if missing:
        raise ValueError("缺字 " + "".join(map(chr, sorted(missing))))
    print(out.name, len(points), out.stat().st_size, sha256(out.read_bytes()).hexdigest())


if __name__ == "__main__":
    build(Path(sys.argv[1]))
