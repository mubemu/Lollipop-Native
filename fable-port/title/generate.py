"""Fresh owner-only generation. No generated file is written into the source tree."""
from pathlib import Path
import argparse
import hashlib
import json
import os
import re
import shutil
import subprocess
import sys
import tempfile
import time

HERE = Path(__file__).resolve().parent
PORT = HERE.parent
ROOT = PORT.parent
SOURCE = ROOT / "source"
PRIVATE = PORT / "private/title"
MANIFEST = SOURCE / "title/lollipop_manifest.toml"
DISC = SOURCE / "app/src/io/candy/nativegame/Disc.java"
GEN = ROOT / "local/cli-next/reviewed/bin/rexglue.exe"
MANIFEST_SHA = "7988d46e23b1c1f7f455d3ec546b618e637e4d78dc57a2f3fa8693caf1268e6f"
DISC_SHA = "2214a25bbd15a5a1152c533975b4d05f659783d4e4e07f37d80a93921db3220e"
XEX_SHA = "a687f47d537b011600146c665e59f5d2b4d4243284799d84fee7da45cdd2df26"
SDK_PIN = "cc5f03dd0488720a0f277412d7c36b63964d5b18"
PAYLOAD = "liblollipop_codegen.a"
PRIORITY = getattr(subprocess, "BELOW_NORMAL_PRIORITY_CLASS", 0)
UNITS = 215
MAPPED = 51385


def require(ok, message):
    if not ok:
        raise ValueError(message)


def sha(path):
    h = hashlib.sha256()
    with path.open("rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            h.update(block)
    return h.hexdigest()


def run_dir(label, new=False):
    require(re.fullmatch(r"[a-z][a-z0-9_-]{1,23}", label), "Unexpected build label")
    require(PRIVATE.parent.resolve(strict=True) == PRIVATE.parent, "Redirected private root")
    if new:
        PRIVATE.mkdir(exist_ok=True)
    require(PRIVATE.resolve(strict=True) == PRIVATE, "Redirected output root")
    run = PRIVATE / label
    if new:
        run.mkdir()
    require(run.resolve(strict=True) == run and run.is_dir(), "Unexpected build directory")
    return run


def command(argv, cwd, logfile, env=None):
    start = time.perf_counter()
    with logfile.open("xb") as log:
        job = subprocess.run(argv, cwd=cwd, env=env, check=False, stdin=subprocess.DEVNULL,
                             stdout=log, stderr=subprocess.STDOUT, creationflags=PRIORITY)
    if job.returncode:
        raise RuntimeError(f"{Path(argv[0]).name} returned {job.returncode} in {logfile.name}")
    return round(time.perf_counter() - start, 3)


def write(path, record):
    with path.open("x", encoding="utf-8", newline="\n") as f:
        json.dump(record, f, sort_keys=True, indent=2)
        f.write("\n")


def mappings(target):
    header = (target / "lollipop_funcs.h").read_text(encoding="utf-8")
    decls = re.findall(r"^DECLARE_REX_FUNC\((\w+)\);", header, re.M)
    text = (target / "lollipop_init.cpp").read_text(encoding="utf-8")
    rows = re.findall(r"^\s*\{\s*(0x[0-9a-fA-F]+),\s*(\w+)\s*\},", text.split("kPPCCallUsage[]")[0], re.M)
    addresses = [int(v, 16) for v, _ in rows]
    names = [v for _, v in rows]
    require(len(rows) == len(set(addresses)) == len(decls) == MAPPED, "Unexpected mapping coverage")
    require(sorted(decls) == sorted(names) and all(v % 4 == 0 for v in addresses),
            "Mapping and declaration mismatch")
    return rows


def generation(label, iso, jdk):
    sys.path.insert(0, str(SOURCE))
    try:
        from desktop_generator.generator_identity import verify_integrated, stage_integrated
    finally:
        sys.path.pop(0)
    require(sha(MANIFEST) == MANIFEST_SHA and sha(DISC) == DISC_SHA, "Changed source import")
    require(iso.is_file() and iso.resolve(strict=True) == iso.absolute() and iso.stat().st_size == 8738846720,
            "Expected the verified owner disc")
    before = iso.stat()
    cli = verify_integrated(GEN)
    run = run_dir(label, new=True)
    shutil.copyfile(MANIFEST, run / MANIFEST.name)
    seconds = {}
    with tempfile.TemporaryDirectory(prefix="tools-", dir=run) as folder:
        classes = Path(folder)
        seconds["javac"] = command([jdk / "javac.exe", "-encoding", "UTF-8", "--release", "11",
                                     "-d", classes, DISC, HERE / "ReadDisc.java"], run, run / "import-compile.log")
        seconds["import"] = command([jdk / "java.exe", "-Xmx128m", "-XX:ActiveProcessorCount=2",
                                      "-cp", classes, "io.candy.nativegame.ReadDisc", iso], run, run / "import.log")
        xex = run / "game/default.xex"
        after = iso.stat()
        require((before.st_ino, before.st_size, before.st_mtime_ns) == (after.st_ino, after.st_size, after.st_mtime_ns),
                "Disc changed during verification")
        require(xex.stat().st_size == 20561920 and sha(xex) == XEX_SHA, "Unsupported disc executable")
        print("Verified existing disc import and executable fingerprint", flush=True)
        child = stage_integrated(cli, classes / "bin")
        env = dict(os.environ, PATH=str(child.parent) + os.pathsep + os.environ["PATH"])
        env.pop("LC_CG_BASELINE", None)
        verify_integrated(child)
        seconds["generation"] = command([child, "codegen", run / MANIFEST.name], run,
                                          run / "codegen.log", env=env)
    target = run / "generated/default"
    require(target.resolve(strict=True) == target and sha(run / MANIFEST.name) == MANIFEST_SHA,
            "Generation changed source provenance")
    log = (run / "codegen.log").read_text(encoding="utf-8", errors="replace")
    require("438 written, 0 unchanged, 0 deleted, 0 module(s) up to date" in log,
            "Unexpected generation summary")
    expected = {f"lollipop_recomp.{i}.cpp" for i in range(UNITS)}
    expected.update(f"lollipop_funcs.{i}.h" for i in range(UNITS))
    expected.update(("lollipop_init.cpp", "lollipop_register.cpp", "lollipop_init.h",
                     "lollipop_pch.h", "lollipop_funcs.h"))
    require(expected == {p.name for p in target.glob("lollipop*")}, "Unexpected translation units")
    rows = mappings(target)
    stats = dict(schema=1, source="indexed-0.11.0", sdk=SDK_PIN, cli_sha256=sha(cli),
                 xex_sha256=XEX_SHA, xex_bytes=xex.stat().st_size, manifest_sha256=MANIFEST_SHA,
                 generated={n: sha(target / n) for n in sorted(expected)}, units=UNITS,
                 mapped=len(rows), seconds=seconds)
    write(run / "generation.json", stats)
    print(json.dumps(dict(label=label, seconds=seconds, units=UNITS, mapped=len(rows))), flush=True)


if __name__ == "__main__":
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument("label")
    args.add_argument("--iso", type=Path, required=True)
    args.add_argument("--jdk", type=Path, default=Path(os.environ["JAVA_HOME"]) / "bin")
    opt = args.parse_args()
    generation(opt.label, opt.iso, opt.jdk)
