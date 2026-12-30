"""Stage a disc-independent, offline AArch64 Clang/LLD kit for Android.

Only the verified LLVM executable, selected compiler resources, platform stubs
and open headers are included. No code generator or application is extracted.
"""
from __future__ import annotations

import argparse
import hashlib
import io
import json
import os
from pathlib import Path, PurePosixPath
import re
import zipfile

PORT = Path(__file__).resolve().parents[2]
SDK = PORT / "sdk"
LLVM_APK = PORT.parent / "source/recomp-toolchain-v3.apk"
UPSTREAM = "https://github.com/yassinsolim/mw3-recomp/releases/tag/toolchain-v3"
APK_SHA = "319b9a13508bd0fbd5966d213429235e71e17a64ee78cc762496fa798522eeb9"
DATA_SHA = "dd0438435bec7eceeeef409d6bf48643bf362a1ab4f0e4020954821cb50f6bf1"
LLVM_SHA = "c8f5247c556f9f13b7112b3637d7a77bcf144d72cb937d0fc6ffbaaad8b5434f"
LLVM = "lib/arm64-v8a/libllvm.so"
ZIP = "assets/ondevice/compiler.zip"
INFO = "assets/ondevice/compiler.json"
NOTICE = "assets/ondevice/NOTICE.txt"
CRT = "sysroot/usr/lib/aarch64-linux-android/31/"
RT = "lib/clang/19/lib/linux/"
STUBS = ("crtbegin_so.o", "crtend_so.o", "libandroid.so", "liblog.so",
         "libdl.so", "libc.so", "libm.so", "libvulkan.so", "libz.so")
BUILTINS = ("libclang_rt.builtins-aarch64-android.a", "aarch64/libatomic.a",
            "aarch64/libunwind.a")
NOTICES = ("LLVM-LICENSE.TXT", "bionic-libc-NOTICE", "bionic-libm-NOTICE",
           "bionic-libdl-NOTICE")
FLAGS = (
    "--driver-mode=g++", "--target=aarch64-none-linux-android31",
    "--sysroot=${KIT}/compiler/sysroot", "-resource-dir", "${KIT}/compiler/lib/clang/19",
    "-std=gnu++23", "-fexperimental-library", "-DANDROID", "-DREX_PLATFORM_LINUX=1",
    "-DREX_HAS_VULKAN=1", '-DREXGLUE_BUILD_CONFIG="Release"', "-DSPDLOG_COMPILED_LIB",
    "-DSPDLOG_FMT_EXTERNAL", "-DFABLE_CODEGEN_BODY=1", "-DREX_ANDROID_FAST_VECTOR_STORE=1",
    "-fPIC", "-fno-strict-aliasing", "-fno-char8_t", "-ffp-contract=off",
    "-DNDEBUG", "-O2", "-march=armv8.2-a+dotprod", "-fdata-sections", "-ffunction-sections",
    "-funwind-tables", "-fasynchronous-unwind-tables", "-fvisibility=hidden",
    "-fvisibility-inlines-hidden", "-fstack-protector-strong", "-D_FORTIFY_SOURCE=2",
    "-Wformat", "-Werror=format-security", "-no-canonical-prefixes", "-pthread",
    "-w", "-ferror-limit=12", "-fno-caret-diagnostics",
    "-ffile-prefix-map=${KIT}=/kit", "-ffile-prefix-map=${WORK}=/work",
    "-I${WORK}/android/generated/default", "-I${KIT}/compiler/include",
)
PCH_FLAGS = ("-fpch-instantiate-templates",)

# Clang 19's transitive SDK dependencies for the Android PCH, including the
# initializer and per-partition include chain shared by the streaming adapter.
# A fixed inventory keeps local headers and CMake timestamps out of the APK.
HEADERS = """
fmt/base.h
fmt/format.h
rex/assert.h
rex/chrono/chrono.h
rex/chrono/clock.h
rex/cvar.h
rex/filesystem.h
rex/filesystem/device.h
rex/filesystem/entry.h
rex/filesystem/file.h
rex/filesystem/vfs.h
rex/filesystem/wildcard.h
rex/hook.h
rex/image_info.h
rex/literals.h
rex/logging.h
rex/logging/api.h
rex/logging/assert.h
rex/logging/format.h
rex/logging/macros.h
rex/logging/types.h
rex/math.h
rex/memory.h
rex/memory/arena.h
rex/memory/mapped_memory.h
rex/memory/ring_buffer.h
rex/memory/utils.h
rex/perf/counter.h
rex/platform.h
rex/platform/dynlib.h
rex/platform/fpscr.h
rex/ppc.h
rex/ppc/context.h
rex/ppc/func.h
rex/ppc/function.h
rex/ppc/intrinsics.h
rex/ppc/stack.h
rex/stream.h
rex/string.h
rex/string/buffer.h
rex/string/key.h
rex/string/numeric.h
rex/string/utf8.h
rex/system/achievement_manager.h
rex/system/achievement_store.h
rex/system/export_resolver.h
rex/system/function_dispatcher.h
rex/system/kernel_state.h
rex/system/mmio_handler.h
rex/system/thread_state.h
rex/system/util/native_list.h
rex/system/util/object_table.h
rex/system/util/xdbf_utils.h
rex/system/xam/app_manager.h
rex/system/xam/content_manager.h
rex/system/xam/user_profile.h
rex/system/xcontent.h
rex/system/xmemory.h
rex/system/xobject.h
rex/system/xtypes.h
rex/thread.h
rex/thread/fiber.h
rex/thread/mutex.h
rex/thread/timer_queue.h
rex/types.h
rex/vec128.h
simde/check.h
simde/debug-trap.h
simde/hedley.h
simde/simde-align.h
simde/simde-arch.h
simde/simde-common.h
simde/simde-constify.h
simde/simde-detect-clang.h
simde/simde-diagnostic.h
simde/simde-f16.h
simde/simde-features.h
simde/simde-math.h
simde/x86/avx.h
simde/x86/avx2.h
simde/x86/fma.h
simde/x86/mmx.h
simde/x86/sse.h
simde/x86/sse2.h
simde/x86/sse3.h
simde/x86/sse4.1.h
simde/x86/sse4.2.h
simde/x86/ssse3.h
spdlog/common.h
spdlog/details/backtracer.h
spdlog/details/circular_q.h
spdlog/details/log_msg.h
spdlog/details/log_msg_buffer.h
spdlog/details/null_mutex.h
spdlog/details/periodic_worker.h
spdlog/details/registry.h
spdlog/details/synchronous_factory.h
spdlog/fmt/fmt.h
spdlog/logger.h
spdlog/spdlog.h
spdlog/tweakme.h
spdlog/version.h
""".split()


def check(condition, reason):
    if not condition:
        raise ValueError(reason)


def sha(content: bytes) -> str:
    return hashlib.sha256(content).hexdigest()


def read_verified(path: Path, expected: str) -> bytes:
    data = path.read_bytes()
    check(sha(data) == expected, f"Unexpected {path.name} digest")
    return data


def toolchain(path: Path):
    check(path.is_file(), f"Set LOLLIPOP_LLVM_APK to the verified toolchain-v3 APK from {UPSTREAM}")
    with zipfile.ZipFile(io.BytesIO(read_verified(path, APK_SHA))) as kit:
        llvm = kit.read(LLVM)
        data = kit.read("assets/toolchain/data.zip")
    check(sha(llvm) == LLVM_SHA and sha(data) == DATA_SHA, "Unexpected LLVM or sysroot identity")
    return llvm, data


def archive(entries: dict[str, bytes]) -> bytes:
    output = io.BytesIO()
    seen = set()
    with zipfile.ZipFile(output, "w", allowZip64=False) as z:
        for name, content in sorted(entries.items()):
            path = PurePosixPath(name)
            check(content and re.fullmatch(r"[A-Za-z0-9_+./-]{1,240}", name)
                  and not path.is_absolute() and ".." not in path.parts
                  and name == path.as_posix() and name.casefold() not in seen, "Invalid path " + name)
            seen.add(name.casefold())
            item = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
            item.create_system = 3
            item.external_attr = 0o100644 << 16
            z.writestr(item, content, compress_type=zipfile.ZIP_DEFLATED, compresslevel=6)
    return output.getvalue()


def sdk_headers():
    third = SDK / "thirdparty"
    roots = {
        "rex": SDK / "include/rex",
        "simde": third / "simde/simde",
        "fmt": third / "fmt/include/fmt",
        "spdlog": third / "spdlog/include/spdlog",
    }
    result = {}
    for name in HEADERS:
        prefix, rel = name.split("/", 1)
        path = roots[prefix] / rel
        check(path.resolve() == path and path.is_file(), "Unexpected header " + name)
        # Ignore line ending differences from Git's handling of the SDK patches.
        header = path.read_bytes()
        result["include/" + name] = header.replace(b"\r\n", b"\n") if prefix == "rex" else header
    for name, expected in {
        "ppc/context.h": "5f84d78c38cf626cf4c8107293cd9824f6e8cf81225f201b608505698273dc36",
        "platform/fpscr.h": "e1f98e71630e8dc9efaae4db831679c64273419d612256d76193fb5bd8930adb",
    }.items():
        check(sha(result["include/rex/" + name]) == expected, "SDK ABI header mismatch " + name)
    return result


def build(ndk: Path) -> dict[str, bytes]:
    """Return exact unsigned APK entry names and bytes, with no disk writes."""
    ndk = Path(ndk).resolve(strict=True)
    check("Pkg.Revision = 29.0.14206865" in (ndk / "source.properties").read_text(), "Use NDK r29")
    hosts = [path for path in (ndk / "toolchains/llvm/prebuilt").iterdir()
             if (path / CRT).is_dir()]
    check(len(hosts) == 1, "Expected one NDK LLVM sysroot")
    llvm, data = toolchain(Path(os.environ.get("LOLLIPOP_LLVM_APK", LLVM_APK)))
    entries = sdk_headers()
    notices = [
        "On-device AArch64 compiler and linker",
        "Clang, LLD, libunwind and compiler runtime 19.1.7",
        UPSTREAM, "https://github.com/llvm/llvm-project/releases/tag/llvmorg-19.1.7",
        "Android C headers from the compact v3 toolchain",
        "Linux UAPI headers retain their per-file licenses. For GPL-2.0 WITH Linux-syscall-note "
        "see the GPL and Linux-syscall-note texts in assets/drivers/LICENSES.txt.",
        "See compiler.zip for individual header notices, including SIMDe MIT and CC0 credits.",
        "https://android.googlesource.com/platform/bionic/+/94f46d493251dc776d0da6b914824a21aac1bde4",
        "Android libc++ headers, platform startup objects and linker stubs from NDK r29",
        "ReXGlue Android runtime headers, SIMDe, fmt and spdlog",
    ]
    with zipfile.ZipFile(io.BytesIO(data)) as kit:
        for name in kit.namelist():
            # Exclude netfilter headers with case-colliding paths on FAT and Windows.
            if name.startswith(("lib/clang/19/include/", "sysroot/usr/include/")) and (
                    not name.startswith(("sysroot/usr/include/linux/netfilter", "sysroot/usr/include/c++/"))):
                entries[name] = kit.read(name)
        for name in BUILTINS:
            entries[RT + name] = kit.read(RT + name)
        for name in NOTICES:
            notices.extend((name, kit.read("licences/" + name).decode("utf-8-sig")))
    for name in STUBS:
        stub = (hosts[0] / CRT / name).read_bytes()
        check(stub[:6] == b"\x7fELF\x02\x01" and stub[18:20] == b"\xb7\x00", "Bad stub " + name)
        entries[CRT + name] = stub
    for name in ("jni.h", "android/log.h"):
        rel = "sysroot/usr/include/" + name
        entries[rel] = (hosts[0] / rel).read_bytes()
    # The patched runtime uses floating-point std::from_chars, absent in the
    # compact v3 libc++ headers. Match the app's libc++_shared.so from NDK r29.
    libcxx = hosts[0] / "sysroot/usr/include/c++/v1"
    check((libcxx / "__config_site").is_file(), "Missing Android libc++ headers")
    for header in libcxx.rglob("*"):
        if header.is_file():
            entries[header.relative_to(hosts[0]).as_posix()] = header.read_bytes()
    for label, file in (
        ("Android NDK", ndk / "NOTICE"), ("NDK toolchain", ndk / "NOTICE.toolchain"),
        ("ReXGlue SDK", SDK / "LICENSE"),
        ("SIMDe", SDK / "thirdparty/simde/COPYING"), ("fmt", SDK / "thirdparty/fmt/LICENSE"),
        ("spdlog", SDK / "thirdparty/spdlog/LICENSE"),
    ):
        notices.extend((label, file.read_text(encoding="utf-8-sig")))
    payload = archive(entries)
    info = {
        "schema": 1, "clang": "19.1.7", "abi": "arm64-v8a", "api": 31,
        "compiler_sha256": LLVM_SHA, "zip_sha256": sha(payload),
        "uncompressed_bytes": sum(map(len, entries.values())), "files": len(entries),
        "cflags": FLAGS, "pchflags": PCH_FLAGS,
    }
    return {
        LLVM: llvm, ZIP: payload,
        INFO: (json.dumps(info, sort_keys=True, separators=(",", ":")) + "\n").encode("utf8"),
        NOTICE: ("\n\n".join(notices).rstrip() + "\n").encode("utf8"),
    }


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ndk", required=True, type=Path)
    parser.add_argument("--out", type=Path, help="Write only to a new directory")
    args = parser.parse_args()
    files = build(args.ndk)
    print(files[INFO].decode())
    if args.out is not None:
        args.out.mkdir(parents=True, exist_ok=False)
        for filename, data in files.items():
            dest = args.out / filename
            dest.parent.mkdir(exist_ok=True, parents=True)
            dest.write_bytes(data)
