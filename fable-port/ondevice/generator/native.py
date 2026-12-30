"""Build the private Android code-generator process without installing or running it."""
from __future__ import annotations

import argparse
import hashlib
import os
from pathlib import Path
import subprocess
import sys

HERE = Path(__file__).resolve().parent
PORT = HERE.parent/"fable-port" if HERE.name=="generator-source" else HERE.parents[1]
SOURCE = PORT.parent / "source"
COMPACT = PORT.parent / "generator-source"
SDK = COMPACT/"rexglue-sdk" if COMPACT.is_dir() else SOURCE / "gct/rexglue-sdk"
WORK = PORT / "private/ondevice/generator"
BIN = WORK / "sdk/out/linux-arm64"
STAMP = "1418f479c062524659eb44a41016064de2864654"


def checked(condition, detail):
    if not condition:
        raise ValueError(detail)


def input_tree(sdk):
    for directory, dirs, files in os.walk(sdk):
        base = Path(directory)
        dirs[:] = sorted(d for d in dirs if d not in {".git", "__pycache__"} and
                         not (base == sdk and d == "out"))
        for name in sorted(files):
            if name.endswith((".pyc", ".pyo")) or name == ".git":
                continue
            src = base / name
            checked(not src.is_symlink(), "Unexpected SDK symlink")
            yield src.relative_to(sdk)


def stage():
    # The original SDK sets output directories relative to its source tree.
    # Build from an isolated copy and keep the game runtime checkout untouched.
    checked(SDK.is_dir() and SDK.resolve() == SDK, "Missing generator SDK")
    folder = WORK / "sdk"
    checked(folder.resolve() == folder, "Unexpected build location")
    marker = WORK / "input.sha256"
    digest = hashlib.sha256()
    expected = {}
    if COMPACT.is_dir():
        for line in (COMPACT / "SHA256SUMS.txt").read_text(encoding="utf8").splitlines():
            h, name = line.split("  ",1)
            if name.startswith("rexglue-sdk/"):
                expected[Path(name).relative_to("rexglue-sdk")] = h
        checked(len(expected)>1000,"Missing generator input hashes")
    current = set()
    for rel in input_tree(SDK):
        data = (SDK / rel).read_bytes()
        if COMPACT.is_dir():
            checked(expected.pop(rel,None) == hashlib.sha256(data).hexdigest(), f"Changed source {rel}")
        digest.update(rel.as_posix().encode() + b"\0" + hashlib.sha256(data).digest())
        current.add(rel)
        target = folder / rel
        if target.is_file():
            checked(target.read_bytes() == data, f"Stale SDK stage at {rel}. Use a fresh build folder.")
        else:
            target.parent.mkdir(parents=True, exist_ok=True)
            with target.open("xb") as f:
                f.write(data)
    checked(not expected,"Missing files in the generator source bundle")
    checked(set(input_tree(folder))==current,"Unexpected file in the generator stage")
    identity = digest.hexdigest()
    if marker.is_file():
        checked(marker.read_text().strip() == identity, "SDK stage input changed")
    marker.write_text(identity + "\n", encoding="ascii")
    return folder


def compile_generator(ndk: Path, jobs: int = 2):
    ndk = ndk.resolve()
    checked(1 <= jobs <= 6, "Use 1 to 6 jobs")
    checked("Pkg.Revision = 29." in (ndk / "source.properties").read_text(), "NDK r29 required")
    checked("LC_CG_BASELINE" in (SDK / "src/codegen/function_graph.cpp").read_text(),
            "The generator source must contain the indexed function graph")
    sdk = stage()
    out = WORK / "b"
    vh = (SOURCE / "gct/deps/Vulkan-Headers/include").as_posix()
    vma = (SOURCE / "gct/deps/VulkanMemoryAllocator/include").as_posix()
    prefix = (f'"-ffile-prefix-map={PORT.parent.as_posix()}=/lc" '
              f'"-ffile-prefix-map={ndk.as_posix()}=/ndk" -fdebug-compilation-dir=/lc/generator')
    env = dict(os.environ, PYTHONDONTWRITEBYTECODE="1", SOURCE_DATE_EPOCH="1727740800")
    creation = getattr(subprocess, "BELOW_NORMAL_PRIORITY_CLASS", 0)
    args = [
        "cmake", "-S", sdk, "-B", out, "-G", "Ninja",
        "-DCMAKE_TOOLCHAIN_FILE=" + (ndk / "build/cmake/android.toolchain.cmake").as_posix(),
        "-DANDROID_ABI=arm64-v8a", "-DANDROID_PLATFORM=android-31", "-DANDROID_STL=c++_shared",
        "-DCMAKE_BUILD_TYPE=Release", "-DCMAKE_NINJA_FORCE_RESPONSE_FILE=ON",
        "-DREXGLUE_BUILD_TESTS=OFF", "-DREXGLUE_BUILD_PPC_TESTS=OFF",
        "-DLC_ANDROID_SPIRV_OPT=OFF",
        "-DREXGLUE_ENABLE_TRACY=OFF", "-DREXGLUE_REGISTER_PACKAGE=OFF",
        "-DREXGLUE_ENABLE_PERF_COUNTERS=ON", "-DREXGLUE_VMA_INCLUDE_DIR=" + vma,
        "-DLC_BUILD_REVISION=" + STAMP, "-DVulkan_INCLUDE_DIR=" + vh,
        "-DCMAKE_ASM_FLAGS=" + prefix, "-DCMAKE_C_FLAGS=" + prefix,
        "-DCMAKE_CXX_FLAGS=" + prefix + ' -isystem "' + vh + '"',
        "-DPython3_EXECUTABLE=" + Path(sys.executable).as_posix(),
        "-DPYTHON_EXECUTABLE=" + Path(sys.executable).as_posix(),
        "-DCMAKE_INSTALL_PREFIX=" + (WORK / "install").as_posix(),
    ]
    subprocess.run(args, check=True, cwd=WORK, env=env, creationflags=creation)
    subprocess.run(["cmake", "--build", out, "--parallel", str(jobs), "--target", "rexglue"],
                   check=True, cwd=WORK, env=env, creationflags=creation)
    checked((BIN / "rexglue").is_file(), "No generator output")


if __name__ == "__main__":
    cli = argparse.ArgumentParser(description=__doc__)
    cli.add_argument("--jobs", type=int, default=2)
    cli.add_argument("--ndk", type=Path, default=os.environ.get("ANDROID_NDK_ROOT"))
    options = cli.parse_args()
    compile_generator(options.ndk, options.jobs)
