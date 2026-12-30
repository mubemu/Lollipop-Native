"""Static host check. Neither the linked output nor any game or driver is executed.

The default check needs only the public SDK build and the NDK. With the
explicit --owner-reference option, it also uses local f100 inputs. It never
includes title material in the public link kit.
"""
from __future__ import annotations

import argparse
import hashlib
import importlib.util
import io
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import zipfile

HERE = Path(__file__).resolve().parent
PORT = HERE.parents[2]
LINK = HERE.parent
sys.path.insert(0, str(LINK))
import prepare


def run(*args, cwd):
    subprocess.run(args, cwd=cwd, check=True, creationflags=getattr(subprocess, "BELOW_NORMAL_PRIORITY_CLASS", 0),
                   env=dict(os.environ, TEMP=str(cwd), TMP=str(cwd), TMPDIR=str(cwd)))


def require(ok, why):
    if not ok:
        raise ValueError(why)


def unpack(data, target):
    target.mkdir(parents=True)
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        for member in z.infolist():
            dest = target / member.filename
            require(not member.is_dir() and dest.resolve().is_relative_to(target), "Bad archive member")
            dest.parent.mkdir(parents=True, exist_ok=True)
            with dest.open("xb") as f:
                f.write(z.read(member))


def public_kit(ndk, destination):
    data = prepare.build(ndk)["assets/ondevice/link.zip"]
    unpack(data, destination)
    names = {p.name for p in destination.iterdir()}
    require(names == {"libfmt.a", "libspdlog.a", "stream.prefix", "stream.capture", "stream.hold",
                      "exports.map", "NOTICE.txt", "hooks.o", "entry.o", "windowed_app_main_sdl.o",
                      "rex_app.o", "launch.o"}, "Unexpected bridge kit contents")
    print("PASS public kit", len(data), hashlib.sha256(data).hexdigest(), flush=True)


def owner_check(tmp, ndk, host_bin):
    spec = importlib.util.spec_from_file_location("mobile_compiler", LINK.parent / "toolchain/pack.py")
    compiler = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(compiler)
    owner = PORT / "private/title/f100"
    bridge = PORT / "bridge/out/f100"
    kit, work, native = tmp / "kit", tmp / "build", tmp / "lib"
    objects = work / "objects"
    generated = work / "android/generated/default"
    for folder in (objects, generated, native):
        folder.mkdir(parents=True)
    for obj in (kit / "link").glob("*.o"):
        require(obj.read_bytes() == (bridge / obj.name).read_bytes(), "Desktop bridge changed at " + obj.name)
    assets = compiler.build(ndk)
    unpack(assets[compiler.ZIP], kit / "compiler")
    info = json.loads(assets[compiler.INFO])
    with zipfile.ZipFile(PORT / "private/f100/LollipopNative.apk") as z:
        for name in ("libSDL3.so", "librexruntime.so", "libc++_shared.so"):
            (native / name).write_bytes(z.read("lib/arm64-v8a/" + name))
    # The host LLD below consumes the same arguments after the multi-tool prefix.
    (native / "libllvm.so").write_bytes(assets[compiler.LLVM])
    java = Path(os.environ["JAVA_HOME"]) / "bin"
    classes = tmp / "classes"
    classes.mkdir()
    run(java / "javac.exe", "-encoding", "UTF-8", "--release", "11", "-d", classes,
        LINK / "src/io/candy/fableport/MobileLink.java", HERE / "LinkFixture.java", cwd=tmp)

    def fixture(*args):
        run(java / "java.exe", "-cp", classes, "io.candy.fableport.LinkFixture", *args, cwd=tmp)

    fixture("validate", bridge / "liblollipop.so")
    source = owner / "android/generated/default"
    for header in source.rglob("*.h"):
        dest = generated / header.relative_to(source)
        dest.parent.mkdir(exist_ok=True, parents=True)
        shutil.copyfile(header, dest)
    sample = ["lollipop_init.cpp", "lollipop_recomp.0.cpp", "lollipop_recomp.179.cpp"]
    for name in sample:
        shutil.copyfile(source / name, generated / name)
    for obj in (owner / "objects-a").glob("*.cpp.o"):
        if obj.name[:-2] not in sample:
            shutil.copyfile(obj, objects / obj.name)
    fixture("prepare", work, kit)
    stream = work / "stream_budget.cpp"
    unit = generated / sample[-1]
    good = unit.read_text(encoding="utf8")
    marker = "DEFINE_REX_FUNC(sub_82491078)"
    require(good.count(marker) == 1, "Wrong reference body")
    unit.write_text(good.replace(marker, marker + " "), encoding="utf8")
    fixture("wrong-adapter", work, kit)
    unit.write_text(good, encoding="utf8", newline="\r\n")
    fixture("prepare", work, kit)

    clang, ld = host_bin / "clang-19.exe", host_bin / "ld.lld.exe"
    for tool in (clang, ld):
        require(b"19.1.7" in subprocess.check_output([tool, "--version"], cwd=tmp), "Expected LLVM 19.1.7")
    def resolved(arg):
        for key, folder in (("KIT", kit), ("WORK", work)):
            arg = arg.replace("$" + "{" + key + "}", folder.as_posix())
        return arg
    flags = [resolved(arg) for arg in info["cflags"]]
    pch = work / "guest.pch"
    run(clang, *flags, *info["pchflags"], "-x", "c++-header", generated / "lollipop_pch.h", "-o", pch, cwd=work)
    for source_file in [stream] + [generated / name for name in sample]:
        run(clang, *flags, "-include-pch", pch, "-c", source_file, "-o", objects / (source_file.name + ".o"), cwd=work)
    fixture("args", work, kit, native)
    command = (work / "argv.txt").read_text(encoding="utf8").splitlines()
    require(command[:2] == [str(native / "libllvm.so"), "ld.lld"], "Wrong linker prefix")
    rsp = work / "link.rsp"
    rsp.write_text("".join('"' + value.replace("\\", "/") + '"\n' for value in command[2:]), encoding="utf8")
    module = work / "liblollipop.so"
    run(ld, "@" + str(rsp), cwd=work)
    fixture("validate", module)
    result = module.read_bytes()
    module.unlink()
    run(ld, "@" + str(rsp), cwd=work)
    require(module.read_bytes() == result, "LLD output was not stable")
    print("PASS 217-object mixed compatibility link", len(result), hashlib.sha256(result).hexdigest(), flush=True)

    # Each changed file stays inside this temporary fixture and is opened
    # exclusively by the Java static inspector.
    damaged = work / "incomplete"
    for token in (b"SDL_main", b"librexruntime.so", b"rex_thor_radar_enable", b"__imp__DbgPrint"):
        offset = result.index(token + b"\0")
        damaged.write_bytes(result[:offset] + b"!" + result[offset + 1:])
        fixture("reject", damaged)
    damaged.write_bytes(result[:len(result) // 2])
    fixture("reject", damaged)
    print("PASS private transfer, ordering, missing-unit, adapter and ABI checks")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ndk", type=Path, default=os.getenv("ANDROID_NDK_ROOT"))
    parser.add_argument("--owner-reference", action="store_true")
    parser.add_argument("--host-bin", type=Path, help="Windows LLVM 19.1.7 clang-19.exe and ld.lld.exe directory")
    args = parser.parse_args()
    if args.ndk is None or (args.owner_reference and args.host_bin is None):
        parser.error("Provide the NDK and, for --owner-reference, --host-bin.")
    private = PORT / "private/ondevice/link"
    private.mkdir(parents=True, exist_ok=True)
    require(private.resolve() == private, "Unexpected private work directory")
    with tempfile.TemporaryDirectory(dir=private, prefix="test-") as directory:
        tmp = Path(directory)
        public_kit(args.ndk, tmp / "kit/link")
        if args.owner_reference:
            owner_check(tmp, args.ndk, args.host_bin.resolve(strict=True))


if __name__ == "__main__":
    main()
