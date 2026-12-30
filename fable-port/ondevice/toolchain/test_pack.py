"""Host cross-compile smoke tests. All inputs are synthetic or public SDK files."""
from __future__ import annotations

import argparse
import io
import json
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import time
import zipfile

from pack import build, check, sha, archive, PORT, INFO, ZIP, LLVM, NOTICE, CRT, RT

sys.path.insert(0, str(PORT / "title"))
import adapt


def fixture(work: Path):
    """Render a tiny stand-in with an invented memory layout and a single ADD."""
    test = work / "raw"
    test.mkdir()
    gen = work / "android/generated/default"
    (gen / "emitter").mkdir(parents=True)
    fields = "skip_lr ctr_as_local xer_as_local reserved_as_local skip_msr cr_as_local non_argument_as_local non_volatile_as_local".split()
    (test / "lollipop_init.cpp").write_text("".join(f".{name} = false,\n" for name in fields))
    (test / "lollipop_pch.h").write_text(
        "#define REX_SHIM_HEAP 0\n#define REX_IMAGE_BASE 0x10000000ull\n"
        "#define REX_IMAGE_SIZE 0x20000ull\n#define REX_CODE_BASE 0x10001000ull\n"
        "#define REX_CODE_SIZE 0x2000ull\n#define REX_THUNK_RESERVE_SIZE 0x100ull\n")
    adapt.render(test, gen, [("0x10001000", "fixture_add")])
    for header in adapt.SUPPORT:
        shutil.copyfile(adapt.EMITTER / header, gen / "emitter" / header)
    shutil.copyfile(PORT / "title/compat.h", gen / "compat.h")
    (gen / "lollipop_init.h").write_text(
        '#pragma once\n#include "lollipop_pch.h"\nDECLARE_REX_FUNC(fixture_add);\n')
    (gen / "fixture_add.cpp").write_text(
        '#include "lollipop_init.h"\nDEFINE_REX_FUNC(fixture_add) {ctx.r3.u32+=ctx.r4.u32;}\n')
    return gen


def stage(assets, work):
    check(set(assets) == {LLVM, INFO, ZIP, NOTICE}, "Unexpected APK asset")
    meta = json.loads(assets[INFO])
    check(meta["compiler_sha256"] == sha(assets[LLVM]), "Unverified compiler")
    check(meta["zip_sha256"] == sha(assets[ZIP]), "Unverified ZIP")
    folder = work / "kit/compiler"
    with zipfile.ZipFile(io.BytesIO(assets[ZIP])) as z:
        names = z.namelist()
        check(len(names) == meta["files"] == len(set(n.casefold() for n in names)), "ZIP aliases")
        check(sum(f.file_size for f in z.infolist()) == meta["uncompressed_bytes"], "ZIP size mismatch")
        check(not any(k.lower().endswith((".exe", ".apk", ".dll", ".dex", ".iso", ".xex", ".cpp"))
                      or "xenonrecomp" in k.lower() or "private" in Path(k).parts for k in names),
              "Unintended resource in compiler kit")
        z.extractall(folder)
    return folder, meta


def run(cmd, cwd):
    result = subprocess.run(cmd, cwd=cwd, check=True, capture_output=True, text=True,
                            timeout=120, creationflags=getattr(subprocess, "BELOW_NORMAL_PRIORITY_CLASS", 0))
    return result.stdout


def cross(ndk, work, assets, host_clang=None):
    folder, meta = stage(assets, work)
    gen = fixture(work)
    tc = ndk / "toolchains/llvm/prebuilt/windows-x86_64/bin"
    flags = [s.replace("${WORK}", work.as_posix()).replace("${KIT}", folder.parent.as_posix())
             for s in meta["cflags"]]
    check(not any("${" in s for s in flags), "Unresolved variable")
    clang = host_clang or tc / "clang++.exe"
    version = run([clang, "--version"], work).splitlines()[0]
    print(version, flush=True)
    if "clang version 19." not in version:
        # Clang's built-in NEON signatures change across releases. A host
        # front end must use its own intrinsic headers, as mobile Clang does.
        flags[flags.index("-resource-dir") + 1] = run(
            [clang, "-print-resource-dir"], work).strip()
        print("Using host intrinsic headers for the cross-check", flush=True)
    compiler = [clang, *flags]
    header = work / "test.pch"
    run([*compiler, *meta["pchflags"], "-x", "c++-header", gen / "lollipop_pch.h",
         "-MD", "-MF", work / "test.d", "-o", header], work)
    check(header.read_bytes()[:4] == b"CPCH", "PCH expected")
    for source in ("fixture_add.cpp", "lollipop_init.cpp"):
        obj = work / (source + ".o")
        run([*compiler, "-include-pch", header, "-c", gen / source, "-o", obj], work)
        data = obj.read_bytes()
        check(data[:6] == b"\x7fELF\x02\x01" and data[16:20] == b"\x01\x00\xb7\x00", "AArch64 object expected")
        names = run([tc / "llvm-nm.exe", "-P", obj], work)
        check(("fixture_add" if source == "fixture_add.cpp" else "PPCFuncMappings") in names, "Missing symbol")
    print("PASS cross-compiled two synthetic AArch64 objects with one shared PCH", header.stat().st_size)
    # The SDK test objects require the actual Android runtime. Use a separate,
    # freestanding symbol for a controlled check of the packaged platform stubs.
    test = work / "plain.cpp"
    test.write_text('#include <android/log.h>\nextern "C" __attribute__((visibility("default")))\n'
                    'int smoke() { return __android_log_write(4, "Offline", "test"); }\n')
    run([*compiler, "-c", test, "-o", work / "plain.o"], work)
    crt, rt = folder / CRT, folder / RT
    lld = clang.parent / "ld.lld.exe"
    if not lld.exists():
        lld = tc / "ld.lld.exe"
    product = work / "liboffline_test.so"
    run([lld, "-m", "aarch64linux", "-shared", "--no-undefined", "-z", "max-page-size=16384",
         "-soname", product.name, "-o", product, crt / "crtbegin_so.o", work / "plain.o",
         "-L" + str(crt), "-L" + str(rt / "aarch64"), "-llog", "-lm",
         rt / "libclang_rt.builtins-aarch64-android.a", "-latomic", "-l:libunwind.a", "-ldl",
         "-lc", crt / "crtend_so.o"], work)
    report = run([tc / "llvm-readelf.exe", "-l", "-d", "-W", product], work)
    loads = [line.split()[-1] for line in report.splitlines() if line.lstrip().startswith("LOAD ")]
    check(loads and all(int(value, 0) >= 16384 for value in loads), "Invalid ARM64 segment alignment")
    check("Shared library: [liblog.so]" in report and "TEXTREL" not in report, "Invalid Android linkage")
    print("PASS linked a synthetic 16 KiB-aligned shared library with packaged stubs")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ndk", type=Path, required=True)
    parser.add_argument("--clang", type=Path, help="Path to a host Clang 19 for exact intrinsic flags")
    parser.add_argument("--repeat", action="store_true")
    args = parser.parse_args()
    begin = time.perf_counter()
    for bad in [{"../escape": b"x"}, {"/root": b"x"}, {"a": b"x", "A": b"y"}, {"a/b": b""}]:
        try:
            archive(bad)
        except ValueError:
            continue
        raise AssertionError("Accepted invalid archive")
    assets = build(args.ndk)
    if args.repeat:
        check(assets == build(args.ndk), "Unstable asset build")
    temp = PORT / "private/ondevice/toolchain"
    temp.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=temp) as directory:
        try:
            cross(args.ndk, Path(directory), assets, args.clang)
        except subprocess.CalledProcessError as error:
            print(error.stderr[:4000], file=sys.stderr)
            raise
    print("PASS", len(assets[ZIP]), "compressed bytes,", round(time.perf_counter() - begin, 2), "seconds")


if __name__ == "__main__":
    main()
