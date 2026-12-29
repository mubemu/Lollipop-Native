"""Build and check an isolated paired LSFG bridge with bounded cache persistence."""
import argparse
from pathlib import Path
import difflib
import hashlib
import os
import platform
import shutil
import sys
import subprocess
from tempfile import TemporaryDirectory

HERE=Path(__file__).resolve().parent
PORT=HERE.parents[3]
STORE=PORT/"sdk/include/rex/graphics/vulkan/thor_pipe_store.h"
ROOT=PORT/"private/lsfg/cache-review"
UP=PORT.parent/"thor-native/private/lsfg/pinned/ext/lsfg-vk/lsfg-vk-common/src/vulkan/vulkan.cpp"

def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

def replace(s,key,text,n=1):
    if s.count(key)!=n:raise RuntimeError("Unexpected overlay site "+key)
    return s.replace(key,text)

def staged():
    if digest(UP)!="0475e6ac89698c845cb5316359f3df504770a8be0352cd692d14a04a949e689f":
        raise RuntimeError("Unexpected upstream snapshot")
    # The release SDK selects its renderer cache slots by driver. The LSFG
    # cache uses the same checked blob format independently of these slots.
    if digest(STORE)!="5ccdd945c758d064e354d51e87db2c864063e6f1d83db053abfaafeb6a26f686":
        raise RuntimeError("Review changed SDK cache format first")
    old=UP.read_text(encoding="utf8")
    s=replace(old,"#include <fstream>",'#include "lsfg_store.h"')
    a=s.index("    /// try to read the pipeline cache")
    b=s.index("        if (res != VK_SUCCESS)\n            throw ls::vulkan_error(res, \"vkCreatePipelineCache()",a)
    s=s[:a]+"""    /// Only validated application cache data may be offered to Vulkan.
    ls::owned_ptr<VkPipelineCache> createPipelineCache(
            const VulkanDeviceFuncs& fd, VkDevice device,
            const thor_lsfg_store::Target& target) {
        VkPipelineCache handle{};
        auto res = thor_lsfg_store::Open(target, device, fd.CreatePipelineCache, handle);
"""+s[b:]
    s=replace(s,"*this->device, cachefile\n    )),",
              """*this->device, thor_lsfg_store::Identify(cachefile,
            this->instance_funcs.GetPhysicalDeviceProperties2, this->phys_dev, this->fp16)
    )),""",2)
    a=s.index("void Vulkan::persistPipelineCache() const noexcept {")
    b=s.index("\n}",a)
    s=s[:a]+"""void Vulkan::persistPipelineCache() const noexcept {
    const auto target = thor_lsfg_store::Identify(this->cachefile,
        this->instance_funcs.GetPhysicalDeviceProperties2, this->phys_dev, this->fp16);
    thor_lsfg_store::Save(target, *this->device, *this->pipelineCache,
        this->device_funcs.GetPipelineCacheData);"""+s[b:]
    rel="ext/lsfg-vk/lsfg-vk-common/src/vulkan/vulkan.cpp"
    diff="".join(difflib.unified_diff(old.splitlines(True),s.splitlines(True),"a/"+rel,"b/"+rel))
    return s,diff

def executable(name):
    result = shutil.which(str(name))
    if not result:
        raise SystemExit(f"Build tool unavailable: {name}")
    return Path(result).resolve()


def toolchain(args):
    host = {"Windows": "windows", "Linux": "linux", "Darwin": "darwin"}.get(platform.system())
    if not host:
        raise SystemExit("Use a host supported by Android NDK r29")
    tools = args.tools.resolve() if args.tools else None
    ndk = args.ndk or os.environ.get("ANDROID_NDK_HOME") or os.environ.get("ANDROID_NDK_ROOT")
    if not ndk and not tools:
        raise SystemExit("Pass --ndk or set ANDROID_NDK_HOME")
    ndk = Path(ndk).resolve() if ndk else tools / "android-ndk-r29"
    bin_dir = ndk / "toolchains/llvm/prebuilt" / (host + "-x86_64") / "bin"
    if tools and host == "windows":
        cmake = tools / "tools/cmake-3.31.6-windows-x86_64/bin/cmake.exe"
        ninja = tools / "tools/ninja.exe"
    else:
        cmake, ninja = "cmake", "ninja"
    return (ndk, executable(args.cmake or cmake), executable(args.ninja or ninja),
            executable(bin_dir / "clang++"), executable(bin_dir / "llvm-readelf"),
            executable(bin_dir / "llvm-nm"))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--tools", type=Path, help="optional Windows bundle containing NDK, CMake and Ninja")
    parser.add_argument("--ndk", type=Path, help="Android NDK r29 root")
    parser.add_argument("--cmake", type=Path)
    parser.add_argument("--ninja", type=Path)
    parser.add_argument("--build-only", action="store_true", help="compatibility flag, build only is the sole mode")
    parser.add_argument("--jobs", type=int, default=2)
    args = parser.parse_args()
    if args.jobs < 1:
        parser.error("--jobs must be positive")
    subprocess.run([sys.executable, "-B", PORT.parent / "thor-native/src/interpolation/prepare.py",
                    "--check"], check=True)
    for required in [STORE, PORT / "sdk/include/rex/hash.h", PORT / "sdk/thirdparty/xxHash/xxhash.h"]:
        if not required.is_file():
            raise SystemExit(f"Prepare the patched SDK and submodules first. Missing {required}")
    ndk, cmake, ninja, cc, elf, nm = toolchain(args)
    source, diff = staged()
    if diff != (HERE / "lsfg-cache.patch").read_text(encoding="utf8"):
        raise SystemExit("Overlay and reviewed patch differ")
    ROOT.mkdir(exist_ok=True, parents=True)
    (ROOT / "vulkan_store.cpp").write_bytes(source.encode())
    with TemporaryDirectory(dir=ROOT) as folder:
        def run(*cmd):
            subprocess.run(cmd, cwd=folder, check=True,
                           env=dict(os.environ, TMP=folder, TEMP=folder, TMPDIR=folder))

        run(cmake, "-S", HERE, "-B", ROOT, "-G", "Ninja",
            f"-DCMAKE_MAKE_PROGRAM={ninja.as_posix()}",
            f"-DCMAKE_TOOLCHAIN_FILE={ndk.as_posix()}/build/cmake/android.toolchain.cmake",
            "-DANDROID_ABI=arm64-v8a", "-DANDROID_PLATFORM=android-31",
            "-DANDROID_STL=c++_shared", "-DCMAKE_BUILD_TYPE=Release")
        run(cmake, "--build", ROOT, "--target", "thor_lsfg", "-j", str(args.jobs))
        archive = ROOT / "libthor_lsfg_guarded.a"
        # The whole-archive link and static symbol inspection never run the output.
        linked = Path(folder) / "link.so"
        run(cc, "--target=aarch64-linux-android31", "-std=c++20", "-shared", "-Wl,--no-undefined",
            "-Wl,--whole-archive", archive, "-Wl,--no-whole-archive", "-llog", "-o", linked)
        info = subprocess.check_output([elf, "-h", "-d", linked], text=True)
        if "AArch64" not in info or "libc++_shared.so" not in info or "libvulkan.so" in info:
            raise SystemExit("Unexpected linked ABI")
        symbols = subprocess.check_output([nm, "-g", "--defined-only", archive], text=True)
        required = {"thor_lsfg_" + name for name in
                    ("create", "create_profile", "reset", "destroy", "repair_set", "repair_get",
                     "present", "present_paced", "present_timed", "present_tuned")}
        required.add("thor_pair_probe_swap")
        missing = required - {line.split()[-1] for line in symbols.splitlines() if line.strip()}
        if missing:
            raise SystemExit(f"Missing adapter definitions: {sorted(missing)}")
        print("Verified API 31 AArch64 link and", len(required), "entry points")
        print("Generated", archive, digest(archive))


if __name__ == "__main__":
    main()
