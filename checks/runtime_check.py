"""只在临时目录检验运行时安装和拒绝条件，不启动游戏或专服。"""
from concurrent.futures import ThreadPoolExecutor
import os
from pathlib import Path
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch
from zipfile import ZipFile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import build
import runtimes


class RuntimeCheck(unittest.TestCase):
    def setUp(self):
        build.DEV.mkdir(exist_ok=True)
        self.temp = Path(self.enterContext(TemporaryDirectory(dir=build.DEV, prefix="runtime-check-")))
        self.enterContext(patch.object(runtimes, "LOCAL", self.temp))

    def test_server(self):
        archive = build.default_runtime()
        with patch.object(ZipFile, "extractall", autospec=True, side_effect=ZipFile.extractall) as extract:
            with ThreadPoolExecutor(2) as pool:
                first, other = pool.map(build.server_java, [archive, archive])
            self.assertEqual(first, other)
            self.assertEqual(first, self.temp / "greytrade-dev/runtimes" / runtimes.ZULU / "bin/java.exe")
            self.assertEqual(build.server_java(archive), first)
            extract.assert_called_once()

        bad = self.temp / "invalid.zip"
        bad.write_bytes(b"invalid")
        with self.assertRaisesRegex(ValueError, "基准"):
            build.server_java(bad)
        extra = first.with_name("extra.dll")
        extra.write_bytes(b"extra")
        with self.assertRaisesRegex(ValueError, "原包不符"):
            build.server_java(archive)
        extra.unlink()
        extra.hardlink_to(first)
        with self.assertRaisesRegex(ValueError, "链接数"):
            build.server_java(archive)
        extra.unlink()
        config = first.parents[1] / "conf/security/java.security"
        config.write_bytes(b"changed")
        with self.assertRaisesRegex(ValueError, "原包不符"):
            build.server_java(archive)
        self.assertEqual(config.read_bytes(), b"changed")

    def test_client(self):
        with patch.dict(os.environ, PATH=str(self.temp), JAVA_HOME=str(self.temp)):
            java = build.client_java()
            self.assertEqual(build.javac_args()[:3], [java.with_name("javac.exe"), "--release", "21"])
        with patch.dict(os.environ, APPDATA=str(self.temp)):
            jdk = self.temp / "PrismLauncher/java/java-runtime-epsilon"
            (jdk / "bin").mkdir(parents=True)
            (jdk / "release").write_text('JAVA_VERSION="21"', "utf8")
            with self.assertRaisesRegex(ValueError, "JDK 25"):
                build.client_java()
            (jdk / "release").write_text('JAVA_VERSION="25.1"', "utf8")
            (jdk / "bin/java.exe").write_bytes(b"invalid")
            with self.assertRaisesRegex(ValueError, "x64"):
                build.client_java()


if __name__ == "__main__":
    unittest.main()
