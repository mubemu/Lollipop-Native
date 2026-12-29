"""Build all generated AArch64 title objects locally against the patched runtime headers."""
import argparse
import concurrent.futures
import json
import os
from pathlib import Path
import re
import subprocess
import time
from generate import PORT, HERE, PAYLOAD, PRIORITY, SDK_PIN, UNITS, MAPPED
from generate import run_dir, require, sha, write, mappings, command
from adapt import ABI, SDK, pinned


def arguments(ndk, gen):
    include = SDK / "thirdparty"
    paths = [gen, SDK / "include", PORT / "build/include", include, include / "simde",
             include / "fmt/include", include / "spdlog/include"]
    common = ["--target=aarch64-none-linux-android31", "-std=gnu++23", "-DANDROID",
              "-DREX_PLATFORM_LINUX=1", "-DREX_HAS_VULKAN=1", '-DREXGLUE_BUILD_CONFIG="Release"',
              "-DSPDLOG_COMPILED_LIB", "-DSPDLOG_FMT_EXTERNAL", "-DFABLE_CODEGEN_BODY=1",
              "-DREX_ANDROID_FAST_VECTOR_STORE=1", "-fPIC", "-fno-strict-aliasing",
              "-fno-char8_t", "-ffp-contract=off", "-DNDEBUG", "-O2", "-march=armv8.2-a+dotprod",
              "-fdata-sections", "-ffunction-sections", "-funwind-tables", "-fasynchronous-unwind-tables",
              "-fvisibility=hidden", "-fvisibility-inlines-hidden", "-fstack-protector-strong",
              "-D_FORTIFY_SOURCE=2", "-Wformat", "-Werror=format-security", "-no-canonical-prefixes",
              "-pthread", "-w", "-ferror-limit=12", "-fno-caret-diagnostics"]
    for path, mapped in ((PORT, "/port"), (ndk, "/ndk")):
        for plain in dict.fromkeys((str(path), path.as_posix())):
            common.append("-ffile-prefix-map=" + plain + "=" + mapped)
    return [*common, *["-I" + str(path) for path in paths]]


def symbol_audit(bin_dir, archive, gen, work):
    raw = subprocess.check_output([bin_dir / "llvm-nm.exe", "-g", "-P", archive], cwd=work,
                                  creationflags=PRIORITY)
    defined, required = set(), set()
    for line in raw.decode("utf-8").splitlines():
        row = line.split()
        if len(row) < 2 or len(row[1]) != 1:
            continue
        if row[1] == "U":
            required.add(row[0])
        elif row[1] not in ("w", "v"):
            defined.add(row[0])
    rows = mappings(gen)
    names = {name for _, name in rows}
    require({"PPCFuncMappings", "PPCImageConfig"} <= defined, "Missing image symbols")
    require(names <= (defined | required), "Unaccounted function declaration")
    missing = names - defined
    require(all(n.startswith("__imp__") for n in missing), "Unexpected unresolved guest body")
    unresolved = sorted(required - defined)
    write(work / "imports.json", dict(imports=sorted(missing), unresolved=unresolved))
    return dict(mapped=len(rows), local=len(names & defined), imports=len(missing),
                unresolved_count=len(unresolved), exports=len(defined))


def compile_title(label, ndk, jobs, attempt, check, *, legacy_pch=False):
    require(1 <= jobs <= 5 and re.fullmatch("[a-z][a-z0-9]{0,10}", attempt), "Invalid attempt")
    run = run_dir(label)
    gen = run / "android/generated/default"
    require(gen.resolve(strict=True) == gen, "Unexpected adaptation")
    receipt = json.loads((run / "adaptation.json").read_text())
    require(receipt["sdk"] == SDK_PIN and receipt["mapped"] == MAPPED and receipt["runtime"] == ABI and
            receipt["raw_sha256"] == sha(run / "generation.json"), "Unverified adaptation")
    pinned(SDK / "include/rex", ABI)
    pinned(gen, receipt["generated"])
    require(sha(HERE / "compat.h") == sha(gen / "compat.h"), "Changed arithmetic shim. Recreate stage.")
    bin_dir = ndk / "toolchains/llvm/prebuilt/windows-x86_64/bin"
    cxx = bin_dir / "clang++.exe"
    require("Pkg.Revision = 29." in (ndk / "source.properties").read_text(), "Expected NDK r29")
    mode = "syntax" if check else "objects"
    work = run / (mode + "-" + attempt)
    require(not (run / PAYLOAD).exists(), "Refusing to replace a finished title archive")
    work.mkdir()
    begin = time.perf_counter()
    flags = arguments(ndk, gen)
    pch = work / "guest.pch"
    # Let Clang instantiate pending shared templates once per fresh header.
    # Consumers retain the exact release flags. Never reuse a PCH between runs.
    pch_flags = [] if legacy_pch else ["-fpch-instantiate-templates"]
    seconds = {"header": command([cxx, *flags, *pch_flags, "-x", "c++-header", gen / "lollipop_pch.h",
                                   "-o", pch], work, work / "header.log")}
    inputs = [gen / "lollipop_init.cpp"] + [gen / f"lollipop_recomp.{n}.cpp" for n in range(UNITS)]
    inputs.sort(key=lambda f: -f.stat().st_size)
    print(f"ARM64 {mode} starts with {jobs} workers and {len(inputs)} units", flush=True)
    object_begin = time.perf_counter()

    def build(unit):
        args = [cxx, *flags, "-include-pch", pch]
        if check:
            args += ["-fsyntax-only", unit]
        else:
            args += ["-c", unit, "-o", work / (unit.name + ".o")]
        return command(args, work, work / (unit.name + ".log"))

    times, failures = {}, []
    with concurrent.futures.ThreadPoolExecutor(max_workers=jobs) as pool:
        tasks = {pool.submit(build, x): x for x in inputs}
        for n, future in enumerate(concurrent.futures.as_completed(tasks), 1):
            unit = tasks[future]
            try:
                times[unit.name] = future.result()
            except RuntimeError:
                failures.append(unit.name)
                print("Failed " + unit.name, flush=True)
                if not check and len(failures) >= 2:
                    for fut in tasks:
                        fut.cancel()
                    break
            if n % 12 == 0 or n in (1, 2, 3):
                print(f"{n}/{len(inputs)} after {time.perf_counter()-begin:.1f}s", flush=True)
    seconds["units"] = round(time.perf_counter() - object_begin, 3)
    write(work / "units.json", dict(times=times, failures=failures))
    require(len(times) == len(inputs) and not failures, f"{len(failures)} failed units")
    if check:
        print("All AArch64 units passed", flush=True)
        return
    archive = work / PAYLOAD
    names = sorted(x.name + ".o" for x in inputs)
    for name in names:
        with (work / name).open("rb") as f:
            elf = f.read(20)
        require(elf[:6] == b"\x7fELF\x02\x01" and elf[16:20] == b"\x01\x00\xb7\x00",
                "Expected AArch64 relocatable objects")
    seconds["archive"] = command([bin_dir / "llvm-ar.exe", "rcsD", archive, *names], work, work / "ar.log")
    inventory = subprocess.check_output([bin_dir / "llvm-ar.exe", "t", archive], cwd=work,
                                        creationflags=PRIORITY).decode("utf-8").splitlines()
    require(inventory == names, "Damaged archive inventory")
    symbols = symbol_audit(bin_dir, archive, gen, work)
    pinned(gen, receipt["generated"])
    pinned(SDK / "include/rex", ABI)
    seconds["all"] = round(time.perf_counter()-begin, 3)
    info = dict(schema=1, sdk=SDK_PIN, adaptation_sha256=sha(run / "adaptation.json"), label=label,
                jobs=jobs, attempt=attempt, ndk=sha(ndk / "source.properties"), pch_flags=pch_flags,
                sdk_header=sha(SDK / "include/rex/hook.h"),
                abi="arm64-v8a", api=31, archive=PAYLOAD, bytes=archive.stat().st_size,
                sha256=sha(archive), symbols=symbols, seconds=seconds, count=len(inventory),
                flags=[x for x in flags if not x.startswith(("-I", "-ffile-prefix-map"))])
    archive.rename(run / PAYLOAD)
    write(run / "archive.json", info)
    print(json.dumps({k: info[k] for k in ("archive", "count", "bytes", "symbols", "seconds")}), flush=True)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("label")
    parser.add_argument("--ndk", type=Path, default=Path(os.environ["ANDROID_NDK_ROOT"]))
    parser.add_argument("--jobs", type=int, default=3)
    parser.add_argument("--attempt", default="a")
    parser.add_argument("--check", action="store_true")
    parser.add_argument("--legacy-pch", action="store_true",
                        help="Reproduce the original f01 PCH recipe for a separate clean comparison")
    args = parser.parse_args()
    compile_title(args.label, args.ndk, args.jobs, args.attempt, args.check, legacy_pch=args.legacy_pch)
