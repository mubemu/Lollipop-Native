"""Run with Python 3 and a JDK 11+ as an ordinary user. Uses only a fresh temporary directory."""
import os
from pathlib import Path
import stat
import subprocess
import tempfile


def test_receipts():
    here = Path(__file__).resolve().parent
    mobile = here.parent
    port = mobile.parent
    package = Path("io/candy/fableport")
    sources = [here / "ReceiptTests.java"]
    for directory, names in (
        (port / "app/src", ["AtomicRecord", "BuildReceipt", "SessionFiles"]),
        (port / "importer/src", ["Disc", "IsoIndex", "IsoImport"]),
        (mobile / "java", ["BuildKit", "BuildSession", "MobileBuilder"]),
        (mobile / "generator/java", ["MobileGenerator"]),
        (mobile / "link/src", ["MobileLink"]),
    ):
        sources.extend(directory / package / (name + ".java") for name in names)

    home = os.environ.get("JAVA_HOME")
    jdk = Path(home) / "bin" if home else Path()
    with tempfile.TemporaryDirectory(prefix="lcn-receipts-") as folder:
        root = Path(folder).resolve()
        classes = root / "classes"
        classes.mkdir()
        # APK packaging normally generates this file. These tests never start a native tool.
        profile = root / "MobileProfile.java"
        profile.write_text(
            "package io.candy.fableport;\n"
            "final class MobileProfile {\n"
            "    static final String[] FLAGS={}, PCH_FLAGS={}, FILES={}, HASHES={};\n"
            "}\n",
            encoding="ascii",
        )
        subprocess.run([jdk / "javac", "--release", "11", "-encoding", "UTF-8",
                        "-d", classes, profile, *sources], check=True, cwd=root, timeout=90)
        try:
            subprocess.run([jdk / "java", "-Xmx96m", "-XX:ActiveProcessorCount=1", "-cp", classes,
                            "io.candy.fableport.ReceiptTests", root / "work"],
                           check=True, cwd=root, timeout=60)
        finally:
            if os.name == "nt":
                for staged in root.rglob("liblollipop.so"):
                    if not staged.is_symlink():
                        staged.chmod(stat.S_IREAD | stat.S_IWRITE)


if __name__ == "__main__":
    test_receipts()
