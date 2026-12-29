"""Build the Android ARM64 title library against the project's pinned, already built SDK."""
from __future__ import annotations
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import tomllib

HERE = Path(__file__).resolve().parent
PORT = HERE.parent
SDK = PORT / "sdk"
BUILD = PORT / "build"
THIRD = SDK / "thirdparty"
SDK_LIB = SDK / "out/linux-arm64"
LEGACY = PORT.parent / "source/title/src"
TARGET = "--target=aarch64-none-linux-android31"
INIT = Path("generated/default/lollipop_init.h")
MODULE = "liblollipop.so"
PRIORITY = getattr(subprocess, "BELOW_NORMAL_PRIORITY_CLASS", 0)


def require(ok, reason):
    if not ok:
        raise ValueError(reason)


def digest(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def run(*cmd, cwd, capture=False):
    result = subprocess.run(cmd, cwd=cwd, env=dict(os.environ, TEMP=str(cwd), TMP=str(cwd), TMPDIR=str(cwd)),
                            text=True, check=True, stdout=subprocess.PIPE if capture else None,
                            creationflags=PRIORITY)
    return result.stdout or ""


def hooks(out, manifest):
    # Preserve the title-specific combat logic from the user's local project.
    src = (LEGACY / "combat_timing.cpp").read_text()
    start = "namespace {\nusing lollipop::guest_memory::named;"
    end = "\nvoid lollipop_finisher_multiply("
    require(src.count(start) == src.count(end) == 1, "Review the local combat source")
    helper = src[src.index(start):src.index(end)]
    require(helper.count("void correct_") == 2 and "ThreadState" not in helper,
            "Unexpected legacy dependencies")
    (out / "local_timing.inc").write_text(helper)
    entries = tomllib.loads(manifest.read_text())["entrypoint"]["midasm_hook"]
    spec = {}
    for row in entries:
        kind = "bool" if "jump_address_on_true" in row else "void"
        name, arity = row["name"], len(row["registers"])
        require(spec.setdefault(name, (kind, arity)) == (kind, arity), "Conflicting hook prototype")
    code = (HERE / "hooks.cpp").read_text()
    found = {}
    for kind, name, params in re.findall(r"^(void|bool) (lollipop_[a-z_]+)\(([^)]*)\) \{", code, re.M):
        require(name not in found, "Duplicate hook")
        found[name] = (kind, params.count("PPCRegister&"))
    require(found == spec and len(spec) == 13 and len(entries) == 15,
            "Hook inventory mismatch " + str(spec.keys() ^ found.keys()))
    print("PASS 15 manifest sites and 13 typed hook definitions", flush=True)
    return spec


def check_sdk():
    cache = (BUILD / "CMakeCache.txt").read_text()
    for key, value in [("ANDROID_PLATFORM", "android-31"), ("ANDROID_STL", "c++_shared"),
                       ("ANDROID_ABI", "arm64-v8a"), ("CMAKE_BUILD_TYPE", "Release"),
                       ("REXGLUE_USE_VULKAN", "ON")]:
        require(re.search(r"(?m)^" + key + r":\w+=" + re.escape(value) + "$", cache), "Expected " + key + "=" + value)
    db = json.loads((BUILD / "compile_commands.json").read_text())
    cmd, = [r["command"] for r in db if Path(r["file"]).resolve() == SDK / "src/system/runtime.cpp"]
    for arg in (TARGET, "-DREX_HAS_VULKAN=1", "-DSPDLOG_COMPILED_LIB", "-DSPDLOG_FMT_EXTERNAL",
                "-std=c++23", "-fno-strict-aliasing", "-ffp-model=strict", "-fno-char8_t", "-fPIC"):
        require(arg in cmd, "SDK ABI flags changed, check " + arg)
    sdk_app = (SDK / "src/ui/rex_app.cpp").read_text()
    require(sdk_app.index("OnPreLaunchModule();") <
            sdk_app.index("InitializeShaderStorage(runtime_->cache_root(), title_id, true);") <
            sdk_app.index("OnPostLaunchModule(main_thread.get());") < sdk_app.index("main_thread->Resume();"),
            "Shader preparation no longer precedes main thread resume")
    entry = (SDK / "src/ui/windowed_app_main_sdl.cpp").read_text()
    require("int SDL_main(int argc, char* argv[])" in entry and "rex::memory::AndroidInitialize();" in entry,
            "Missing Android SDL entry")
    print("PASS Android SDK ABI and cached-shader launch order", flush=True)


def flags(ndk, out, generated):
    include = [out, generated, generated / "generated/default", LEGACY, SDK / "include",
               BUILD / "include", THIRD / "imgui", THIRD, THIRD / "simde", THIRD / "simde/simde",
               THIRD / "fmt/include", THIRD / "spdlog/include", BUILD / "thirdparty/sdl3/include-revision",
               THIRD / "sdl3/include", THIRD / "vulkan-headers/include", THIRD / "vulkan-memory-allocator/include",
               THIRD / "tomlplusplus/include", THIRD / "spirv-tools/include"]
    options = [TARGET, "-std=c++23", "-fPIC", "-fno-strict-aliasing", "-fno-char8_t",
               "-ffp-model=strict", "-O3", "-DNDEBUG", "-DANDROID", "-DREX_PLATFORM_LINUX=1",
               "-DREX_HAS_VULKAN=1", '-DREXGLUE_BUILD_CONFIG="Release"',
               "-DSPDLOG_COMPILED_LIB", "-DSPDLOG_FMT_EXTERNAL", "-pthread", "-mcmodel=small",
               "-fvisibility=hidden", "-fvisibility-inlines-hidden", "-ffunction-sections",
               "-fdata-sections", "-funwind-tables", "-fstack-protector-strong", "-D_FORTIFY_SOURCE=2",
               "-Wformat", "-Werror=format-security", "-Wno-unused-parameter", "-Wno-unused-function",
               "-Wno-unused-variable", "-fdebug-compilation-dir=/port/bridge"]
    for folder, name in ((PORT.parent, "/workspace"), (PORT, "/port"), (ndk, "/ndk")):
        for p in dict.fromkeys((str(folder), folder.as_posix())):
            options.append("-ffile-prefix-map=" + p + "=" + name)
    return options + ["-I" + i.as_posix() for i in include]


def check_elf(bin_dir, lib, out):
    info = run(bin_dir / "llvm-readelf.exe", "--file-header", "--program-headers", "--dynamic", "-W",
               lib, cwd=out, capture=True)
    require("AArch64" in info and "ELF64" in info and "DYN (" in info and
            f"Library soname: [{MODULE}]" in info, "Wrong module type")
    needed = re.findall(r"Shared library: \[([^\]]+)\]", info)
    require(set(("librexruntime.so", "libSDL3.so", "libc++_shared.so")) <= set(needed),
            "Incomplete shared SDK linkage " + str(needed))
    allowed = {"librexruntime.so", "libSDL3.so", "libc++_shared.so", "libandroid.so", "liblog.so",
               "libdl.so", "libm.so", "libc.so", "libvulkan.so", "libz.so"}
    require(set(needed) <= allowed and "TEXTREL" not in info and "RPATH" not in info and "RUNPATH" not in info,
            "Unexpected shared dependencies or runtime search path")
    loads = [line.split()[-1] for line in info.splitlines() if line.strip().startswith("LOAD ")]
    require(loads and all(int(v, 16) >= 16384 for v in loads), "Missing 16 KiB load alignment")
    exports = run(bin_dir / "llvm-nm.exe", "--dynamic", "--defined-only", "--extern-only", lib,
                  cwd=out, capture=True)
    names = sorted(s.split()[-1] for s in exports.splitlines() if s.strip())
    require(names == sorted(["SDL_main", "Java_io_candy_fableport_GameActivity_nativeFrames",
        "Java_io_candy_fableport_GameActivity_generatedFrames",
        "Java_io_candy_fableport_GameActivity_setFrameOptions",
        "Java_io_candy_fableport_GameActivity_frameStatus",
        "Java_io_candy_fableport_GameActivity_frameRepair",
        "Java_io_candy_fableport_GameActivity_readRadar", "Java_io_candy_fableport_GameActivity_enableRadar"]), "Wrong exports " + str(names[:8]))
    return {"needed": needed, "exports": names, "load_alignments": loads}


def build(args):
    require(re.fullmatch(r"f[a-z0-9]{2,14}", args.tag), "Use a simple build tag")
    out = HERE / "out" / args.tag
    out.mkdir(exist_ok=True, parents=True)
    ndk = Path(os.environ["ANDROID_NDK_ROOT"]).resolve()
    bin_dir = ndk / "toolchains/llvm/prebuilt/windows-x86_64/bin"
    cc = bin_dir / "clang++.exe"
    code = PORT / "private/title" / args.tag
    generated = code / "android"
    archive = code / "liblollipop_codegen.a"
    manifest = code / "lollipop_manifest.toml"
    require("Pkg.Revision = 29." in (ndk / "source.properties").read_text(), "Android NDK r29 required")
    check_sdk()
    spec = hooks(out, manifest)
    sources = [HERE / "hooks.cpp", HERE / "entry.cpp", SDK / "src/ui/windowed_app_main_sdl.cpp",
               SDK / "src/ui/rex_app.cpp", HERE / "launch.cpp"]
    objects = []
    with tempfile.TemporaryDirectory(dir=out, prefix="probe_") as work:
        fixture = False
        if not (generated / INIT).is_file():
            require(args.check, "Awaiting the adapted ARM64 generated header")
            generated = Path(work)
            (generated / INIT).parent.mkdir(parents=True)
            (generated / INIT).write_text("#include <rex/image_info.h>\nextern const rex::PPCImageInfo PPCImageConfig;\n")
            fixture = True
            print("INFO declaration-only launch syntax check, no linked or runnable title", flush=True)
        options = flags(ndk, out, generated)
        for unit in sources:
            print("Checking" if args.check else "Compiling", unit.name, flush=True)
            local = ["-DSDL_main=candy_sdk_main"] if unit.name == "windowed_app_main_sdl.cpp" else []
            if args.check:
                run(cc, *options, *local, "-fsyntax-only", unit, cwd=out)
            else:
                obj = out / (unit.stem + ".o")
                run(cc, *options, *local, "-c", unit, "-o", obj, cwd=out)
                objects.append(obj)
        if not fixture:
            import streaming
            objects.append(streaming.compile_unit(ndk,code,out,args.check))
        if args.check:
            print("PASS ARM64 Android API31 SDK and bridge syntax", "with declaration fixture" if fixture else "with title header")
            return
    symbols = run(bin_dir / "llvm-nm.exe", "--defined-only", "--demangle", objects[0], cwd=out, capture=True)
    for name, (_, arity) in spec.items():
        full = name + "(" + ", ".join("rex::ppc::Register&" for _ in range(arity)) + ")"
        require(full in symbols, "Wrong compiled hook signature " + name)
    if args.objects:
        print("PASS ARM64 compiled objects and hook ABI")
        return
    runtime = SDK_LIB / "librexruntime.so"
    sdl = SDK_LIB / "libSDL3.so"
    static = [SDK_LIB / "libspdlog.a", SDK_LIB / "libfmt.a"]
    for source in [archive, runtime, sdl, *static]:
        require(source.is_file() and source.stat().st_size, "Missing link input " + source.name)
    temporary = out / ("pending-" + MODULE)
    print("Linking ARM64 title", flush=True)
    run(cc, TARGET, "-shared", "-Wl,-soname," + MODULE,
        "-Wl,-z,defs", "-Wl,-z,now", "-Wl,-z,relro", "-Wl,-z,max-page-size=16384",
        "-Wl,--gc-sections", "-Wl,--no-undefined-version", "-Wl,--pack-dyn-relocs=android+relr",
        "-Wl,--version-script=" + (HERE / "exports.map").as_posix(),
        *objects, "-Wl,--whole-archive", archive, "-Wl,--no-whole-archive",
        runtime, sdl, *static, "-landroid", "-llog", "-ldl", "-lm", "-o", temporary, cwd=out)
    run(bin_dir / "llvm-strip.exe", "--strip-unneeded", temporary, cwd=out)
    details = check_elf(bin_dir, temporary, out)
    details.update(tag=args.tag, name=MODULE, abi="arm64-v8a", api=31,
                   sha256=digest(temporary), bytes=temporary.stat().st_size,
                   inputs={p.name: digest(p) for p in [*sources, HERE / "launch_config.h", HERE / "exports.map",
                                                        out / "local_timing.inc", archive, generated / INIT,
                                                        HERE/"streaming.h", HERE/"streaming.py",
                                                        runtime, sdl, *static, manifest]})
    temporary.replace(out / MODULE)
    (out / "bridge.json").write_text(json.dumps(details, indent=2, sort_keys=True) + "\n")
    print("PASS", MODULE, details["bytes"], details["sha256"])
    print("NEEDED", ", ".join(details["needed"]))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tag", default="f01")
    modes = parser.add_mutually_exclusive_group()
    modes.add_argument("--check", action="store_true", help="Check syntax only while the title is being generated")
    modes.add_argument("--objects", action="store_true", help="Compile without linking while SDK or archive is building")
    build(parser.parse_args())
