"""Build the public ARM64 bridge without reading a game, generated title or private module."""
from __future__ import annotations

import ast
import hashlib
import importlib.util
import io
from pathlib import Path
import sys
import tempfile
import zipfile

PORT = Path(__file__).resolve().parents[2]
BRIDGE = PORT / "bridge"
SDK = PORT / "sdk"
LIBS = SDK / "out/linux-arm64"
MANIFEST = PORT.parent / "source/title/lollipop_manifest.toml"
SOURCES = (
    BRIDGE / "hooks.cpp",
    BRIDGE / "entry.cpp",
    SDK / "src/ui/windowed_app_main_sdl.cpp",
    SDK / "src/ui/rex_app.cpp",
    BRIDGE / "launch.cpp",
)
DECLARATION = b"#include <rex/image_info.h>\nextern const rex::PPCImageInfo PPCImageConfig;\n"


def _read_bridge_script(name: str):
    spec = importlib.util.spec_from_file_location("ondevice_bridge_" + name, BRIDGE / (name + ".py"))
    if not spec or not spec.loader:
        raise RuntimeError("Missing bridge tools")
    mod = importlib.util.module_from_spec(spec)
    paths = sys.path[:]
    try:
        spec.loader.exec_module(mod)
    finally:
        sys.path[:] = paths
    return mod


def _inserts() -> dict[str, bytes]:
    """Run the shared stream guard against synthetic markers, never a generated function."""
    stream = _read_bridge_script("streaming")
    if stream.PINS.get("82491078") != (179, "4e6d8c477fb0c8d7cd77d6457a8264cbecd5766e80bae96902c1c289d9547072"):
        raise ValueError("Review streaming guard inputs and offsets")
    tree = ast.parse((BRIDGE / "streaming.py").read_text(encoding="utf-8"))
    # Reuse both public insertion points from the desktop adapter. Neither anchor
    # is stored in the ZIP. MobileLink checks the private body before inserting.
    anchors = [ast.literal_eval(call.args[1]) for call in ast.walk(tree)
               if isinstance(call, ast.Call) and isinstance(call.func, ast.Name) and call.func.id == "append"]
    if len(anchors) != 2:
        raise ValueError("Review changed streaming adapter")
    split = "##test_separator##"
    sample = " {\n" + split + anchors[0] + split + anchors[1] + split
    start, first, second, rest = stream.guarded(sample).split(split)
    if rest or not first.startswith(anchors[0]) or not second.startswith(anchors[1]):
        raise ValueError("Unexpected data in guard recipe")
    preamble = ('extern "C" bool thor_stream_hold(unsigned,int,int,unsigned,unsigned) noexcept;\n'
                '#include "lollipop_funcs.179.h"\nREX_EXTERN(__imp__sub_82491078);\n')
    return {"stream.prefix": (preamble + start).encode("ascii"),
            "stream.capture": first[len(anchors[0]):].encode("ascii"),
            "stream.hold": second[len(anchors[1]):].encode("ascii")}


def _bridge_objects(ndk: Path, tmp: Path) -> dict[str, bytes]:
    desktop = _read_bridge_script("build_bridge")
    if "Pkg.Revision = 29." not in (ndk / "source.properties").read_text():
        raise ValueError("The bridge needs NDK r29")
    desktop.check_sdk()
    spec = desktop.hooks(tmp, MANIFEST)
    fixture = tmp / "declarations"
    header = fixture / desktop.INIT
    header.parent.mkdir(parents=True)
    header.write_bytes(DECLARATION)
    bin_dir = ndk / "toolchains/llvm/prebuilt/windows-x86_64/bin"
    opts = desktop.flags(ndk, tmp, fixture)
    for prefix in dict.fromkeys((str(tmp), tmp.as_posix())):
        opts.append("-ffile-prefix-map=" + prefix + "=/port/bridge/mobile")
    objects = {}
    for source in SOURCES:
        out = tmp / (source.stem + ".o")
        extra = ["-DSDL_main=candy_sdk_main"] if source.name == "windowed_app_main_sdl.cpp" else []
        desktop.run(bin_dir / "clang++.exe", *opts, *extra, "-c", source, "-o", out, cwd=tmp)
        obj = out.read_bytes()
        if obj[:6] != b"\x7fELF\x02\x01" or obj[16:20] != b"\x01\x00\xb7\x00":
            raise ValueError("Expected a relocatable AArch64 object")
        objects[out.name] = obj
    nm = bin_dir / "llvm-nm.exe"
    hooks = desktop.run(nm, "--defined-only", "--demangle", tmp / "hooks.o", cwd=tmp, capture=True)
    for name, (_, arity) in spec.items():
        signature = name + "(" + ", ".join(["rex::ppc::Register&"] * arity) + ")"
        if signature not in hooks:
            raise ValueError("Wrong hook prototype for " + name)
    refs = desktop.run(nm, "--undefined-only", tmp / "launch.o", cwd=tmp, capture=True)
    if "PPCImageConfig" not in refs:
        raise ValueError("The image configuration must be supplied by local compilation")
    return objects


def build(ndk: Path) -> dict[str, bytes]:
    """Return the link kit APK entry. Its contents extract under kit/link."""
    parent = PORT / "private/ondevice/link"
    parent.mkdir(parents=True, exist_ok=True)
    if parent.resolve() != parent:
        raise ValueError("Unexpected temporary build path")
    with tempfile.TemporaryDirectory(prefix="bridge-", dir=parent) as td:
        payload = _bridge_objects(Path(ndk).resolve(strict=True), Path(td))
    payload.update(_inserts())
    payload["exports.map"] = (BRIDGE / "exports.map").read_bytes()
    for name in ("libspdlog.a", "libfmt.a"):
        data = (LIBS / name).read_bytes()
        if not data.startswith(b"!<arch>\n"):
            raise ValueError("A static library is missing or thin")
        payload[name] = data
    # The APK NOTICE also covers these components. Keep the relevant licenses
    # next to the objects for anyone inspecting the nested build kit.
    notices = {"SDK": SDK / "LICENSE", "Title integration": BRIDGE / "LICENSE.lollipop",
               "FableDroid": PORT / "upstream/LICENSE.fabledroid", "fmt": SDK / "thirdparty/fmt/LICENSE",
               "spdlog": SDK / "thirdparty/spdlog/LICENSE", "SDL": SDK / "thirdparty/sdl3/LICENSE.txt"}
    payload["NOTICE.txt"] = b"\n\n".join(name.encode() + b"\n" + file.read_bytes() for name, file in notices.items())
    archive = io.BytesIO()
    with zipfile.ZipFile(archive, "w") as out:
        for name, data in sorted(payload.items()):
            if any(part in data.lower() for part in (b"private/title", b"private\\title", b":\\users\\", b":/users/")):
                raise ValueError("Local path in " + name)
            info = zipfile.ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
            info.create_system = 3
            info.external_attr = 0o100644 << 16
            out.writestr(info, data, compress_type=zipfile.ZIP_DEFLATED, compresslevel=9)
    return {"assets/ondevice/link.zip": archive.getvalue()}


if __name__ == "__main__":
    import os
    for key, data in build(Path(os.environ["ANDROID_NDK_ROOT"])).items():
        print(key, len(data), hashlib.sha256(data).hexdigest())
