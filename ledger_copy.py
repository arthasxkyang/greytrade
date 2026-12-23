"""停服后按世界提交摘要导出或恢复至全新目录，保留原件。"""
import argparse
import hashlib
from pathlib import Path


def copy_ledger(world, target, archive=None):
    head = (world / "greytrade.head").read_bytes()
    for root in [world] + ([archive] if archive else []):
        for name in ("orders.tsv", "backup.tsv"):
            path = root / "greytrade" / name
            if not path.is_file() or path.stat().st_size > 64 * 1024 * 1024:
                continue
            raw = path.read_bytes()
            # 中断可能留下已写入但没有提交的尾行。只接受与提交点相同的完整前缀。
            candidates = [raw, raw[:raw.rfind(b"\n", 0, -1) + 1]]
            for data in candidates:
                if not data.startswith(b"GT1\t") or hashlib.sha256(data).hexdigest().encode() != head:
                    continue
                target.mkdir()
                folder = target / "greytrade"
                folder.mkdir()
                for filename in ("orders.tsv", "backup.tsv"):
                    (folder / filename).write_bytes(data)
                    assert (folder / filename).read_bytes() == data
                (target / "greytrade.head").write_bytes(head)
                return
    raise ValueError("没有匹配世界提交摘要的副本，请保留原件待核")


if __name__ == "__main__":
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("world", type=Path)
    p.add_argument("target", type=Path)
    p.add_argument("--archive", type=Path)
    copy_ledger(**vars(p.parse_args()))
