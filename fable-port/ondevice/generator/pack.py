"""Package the Android translator, public templates and support code.

The SDK templates contain no game functions. Their image parameters and address
table are supplied only at installation, from the verified local translation.
"""
from __future__ import annotations

import hashlib
import io
from pathlib import Path
import re
import zipfile

HERE = Path(__file__).resolve().parent
PORT = HERE.parent/"fable-port" if HERE.name=="generator-source" else HERE.parents[1]
SOURCE = PORT.parent / "source"
COMPACT = PORT.parent / "generator-source"
SDK = COMPACT/"rexglue-sdk" if COMPACT.is_dir() else SOURCE / "gct/rexglue-sdk"
TEMPLATES = COMPACT/"templates" if COMPACT.is_dir() else PORT / "sdk/resources/templates/codegen"
ANDROID_BIN = PORT / "private/ondevice/generator/sdk/out/linux-arm64"

INPUTS = {
    "lollipop_manifest.toml": (SOURCE / "title/lollipop_manifest.toml",
       "7988d46e23b1c1f7f455d3ec546b618e637e4d78dc57a2f3fa8693caf1268e6f"),
    "compat.h": (PORT / "title/compat.h",
       "53825c75285f49b7cfff0db7ddc8b78ac3250a6cddc512336c20eeb32e997231"),
    "fpu.h": (SDK / "include/rex/ppc/fpu.h",
       "4f14c0b699ce932c571ea1b07762bde247a8f648bcad1b712c2df060d30f941f"),
    "vmx.h": (SDK / "include/rex/ppc/vmx.h",
       "dabdacb8c278dbf2e486c2ac0618d6b4e6cb45ea590e6761be7e9962aecc217d"),
    "init_cpp.inja": (TEMPLATES / "init_cpp.inja",
       "bb6ef59347bcaf8001a5ac61325ca51c4519ed891ca144f222851e9182ece802"),
    "pch_h.inja": (TEMPLATES / "pch_h.inja",
       "984d9dc79fe81db90cca9b8aa50382d80958de824ae63676051e4187c307237a"),
    "_indirect_call.inja": (TEMPLATES / "_indirect_call.inja",
       "352a80771ca0d209235493d6c9144057ccf60d1f94dfb9e37a7f38a0b1f89bcf"),
}


def check(ok, message):
    if not ok:
        raise ValueError(message)


def once(text, token, replacement):
    check(text.count(token) == 1, "Unexpected SDK token " + token)
    return text.replace(token, replacement)


def templates():
    parts = {}
    for name, (src, expected) in INPUTS.items():
        check(src.resolve() == src and src.is_file(), f"Missing kit input {name}")
        payload = src.read_bytes()
        check(hashlib.sha256(payload).hexdigest() == expected, f"Changed input {name}")
        parts[name] = payload
    pch = parts.pop("pch_h.inja").decode("utf8")
    init = parts.pop("init_cpp.inja").decode("utf8")
    dispatch = parts.pop("_indirect_call.inja").decode("utf8")
    flags = re.findall(r"{{ config_flags\.(\w+) }}", init)
    check(len(flags) == len(set(flags)) == 8, "Invalid SDK register configuration")
    for flag in flags:
        pch, count = re.subn(r"{% if config_flags\." + flag + r" %}.*?{% endif %}", "", pch, flags=re.S)
        check(count == 1, "Invalid header flag")
        init = once(init, "{{ config_flags." + flag + " }}", "false")
    for key in ("image_base", "image_size", "code_base", "code_size", "thunk_reserve_size"):
        pch = once(pch, "{{ " + key + " }}", "@" + key.upper() + "@")
    pch = once(pch, "{% if rexcrt_heap %}1{% else %}0{% endif %}", "0")
    tail = dispatch[dispatch.index("#define REX_CALL_INDIRECT_FUNC"):]
    tail = once(tail, "REX_CALL_INDIRECT_FUNC(x)", "REX_TAIL_INDIRECT_FUNC(x)")
    tail = once(tail, "rex_indirect_func_(ctx, base);", "[[clang::musttail]] return rex_indirect_func_(ctx, base);")
    pch = once(pch, '{% include "codegen/_indirect_call.inja" %}', dispatch + "\n" + tail)
    pch += '\n#ifdef FABLE_CODEGEN_BODY\n#include "compat.h"\n#endif\n'
    init = once(init, "{{ project }}", "lollipop")
    init, count = re.subn(r"{% if has_dll_modules and not is_dll %}.*?{% endif %}", "", init, flags=re.S)
    check(count == 2, "Invalid module profile")
    first = init.index("{% for fn in functions %}")
    last = init.index("{% endfor %}", first) + len("{% endfor %}")
    init = init[:first] + "@FUNCTIONS@" + init[last:]
    check(not any(token in pch + init for token in ("{%", "{{")), "Unresolved SDK template")
    parts["pch.in"] = pch.encode("utf8")
    parts["init.in"] = init.encode("utf8")
    return parts


def identity(parts):
    h = hashlib.sha256()
    for key, value in sorted(parts.items()):
        h.update(key.encode("utf8") + b"\0" + hashlib.sha256(value).digest())
    return h.hexdigest()


def kit() -> bytes:
    parts = templates()
    body = io.BytesIO()
    with zipfile.ZipFile(body, "w") as z:
        for name, payload in sorted(parts.items()):
            item = zipfile.ZipInfo(name, date_time=(2000, 1, 1, 0, 0, 0))
            item.create_system = 3
            item.external_attr = 0o100644 << 16
            z.writestr(item, payload, compress_type=zipfile.ZIP_DEFLATED, compresslevel=9)
    return body.getvalue()


# ReXGlue loads several modules by name from the generator executable's directory.
# These are distinct from the Fable runtime, whose app process never links them.
MODULES = tuple("librex" + part + ".so" for part in
                ("app","apu","base","filesystem","gpu","hid","kernel","ppc","ui","xam","xbdm"))
CLI = "librexglue_cli.so"
SHARED = {"libc.so","libdl.so","liblog.so","libandroid.so","libm.so","libc++_shared.so"}
EXPECTED_KIT = "0c7f9ca9c54fa5470c5e5c22b96758e285c6e37c25611042542f8c9c3c4d68ef"


def notices():
    third = SDK / "thirdparty"
    fable = COMPACT/"templates/LICENSE.fabledroid" if COMPACT.is_dir() else PORT/"upstream/LICENSE.fabledroid"
    records = ["On-device game translator\nThis separate program uses the ReXGlue 0.11 generator, "
               "the GNU binutils disassembler and the support libraries identified below.",
               "This software is based in part on the work of the Independent JPEG Group."]
    for title, path in [
        ("ReXGlue and Xenia", SDK / "LICENSE"),
        ("FableDroid templates", fable),
        ("CLI11", third / "cli11/LICENSE"),
        ("excrypt", third / "excrypt/LICENSE"),
        ("FFmpeg", third / "FFmpeg/LICENSE.md"),
        ("FFmpeg LGPLv2.1", third / "FFmpeg/COPYING.LGPLv2.1"),
        ("GNU binutils GPLv2", third / "FFmpeg/COPYING.GPLv2"),
        ("ImGui", third / "imgui/LICENSE.txt"),
        ("Inja", third / "inja/LICENSE"),
        ("nlohmann JSON", third / "inja/third_party/include/nlohmann/LICENSE.MIT"),
        ("libmspack", third / "libmspack/libmspack/COPYING.LIB"),
        ("SIMDe", third / "simde/COPYING"),
        ("spdlog", third / "spdlog/LICENSE"),
        ("toml++", third / "tomlplusplus/LICENSE"),
        ("xxHash", third / "xxHash/LICENSE"),
    ]:
        records.append(title + "\n" + path.read_text(encoding="utf-8-sig").strip())
    for title, file in [("GNU binutils disassembler", "disasm/ppc-dis.c"),
                        ("fmt", "spdlog/include/spdlog/fmt/bundled/format.h"),
                        ("TLSF", "tlsf/tlsf.h"),
                        ("FFmpeg avsscanf", "FFmpeg/libavutil/avsscanf.c"),
                        ("Independent JPEG Group, jfdctfst", "FFmpeg/libavcodec/jfdctfst.c"),
                        ("Independent JPEG Group, jfdctint", "FFmpeg/libavcodec/jfdctint_template.c"),
                        ("Independent JPEG Group, jrevdct", "FFmpeg/libavcodec/jrevdct.c")]:
        text = (third / file).read_text(encoding="utf-8-sig")
        records.append(title + "\n" + text[text.index("/*"):text.index("*/")+2])
    # Some upstream source headers identify additional authors beyond the project licenses.
    ucode = (SDK/"include/rex/xenos/ucode.h").read_text(encoding="utf-8-sig")
    marker = ucode.index("Parts of this code come from the freedreno project")
    records.append("Freedreno\n" + ucode[ucode.rindex("/*",0,marker):ucode.index("*/",marker)+2])
    header = (third/"inja/third_party/include/nlohmann/json.hpp").read_text(encoding="utf-8-sig")
    credits = list(dict.fromkeys(re.findall(r"^// (SPDX-FileCopyrightText: .+)$",header,re.M)))
    check(len(credits)==5, "Review the nlohmann JSON notices")
    records.append("nlohmann JSON embedded components\n" + "\n".join(credits) + "\nSPDX-License-Identifier: MIT")
    decoder = (third/"tomlplusplus/include/toml++/impl/unicode.hpp").read_text(encoding="utf-8-sig")
    credit = next(line.split("//",1)[1].strip() for line in decoder.splitlines() if "Copyright" in line and "Hoehrmann" in line)
    records.append("toml++ UTF-8 decoder\nhttps://bjoern.hoehrmann.de/utf-8/decoder/dfa/\n" +
                   credit + "\nSPDX-License-Identifier: MIT")
    stb = (third / "stb/stb_image.h").read_text(encoding="utf-8-sig")
    records.append("stb_image\n" + stb[stb.index("This software is available under 2 licenses"):].strip())
    return ("\n\n".join(records)+"\n").encode("utf8")


def inspect(file, reader):
    import subprocess
    report = subprocess.check_output([reader, "-h", "-l", "-d", "--wide", file], encoding="utf8")
    loads = [line.split() for line in report.splitlines() if line.strip().startswith("LOAD ")]
    check(loads and all(int(row[-1],0)>=16384 and not ("W" in "".join(row[6:-1]) and
          "E" in "".join(row[6:-1])) for row in loads), "Bad segment settings for "+file.name)
    check(not any(s in report for s in ("TEXTREL","RPATH","RUNPATH")), "Unexpected loader paths")
    linked = set(re.findall(r"Shared library: \[([^]]+)\]", report))
    check(linked and linked <= SHARED.union(MODULES), "Unknown generator dependencies")
    data = file.read_bytes()
    check(data[:7]==b"\x7fELF\x02\x01\x01" and data[16:20]==b"\x03\x00\xb7\x00", "Wrong generator ABI")
    check(not re.search(rb"[A-Za-z]:[/\\]Users[/\\]",data,re.I), "Development path in translator")
    if file.name == CLI:
        check("/system/bin/linker64" in report and "PIE" in report and
              b"LC_CG_BASELINE" in data and b"LC_BUILD_PULSE" in data, "Unrecognized translator")
    else:
        check(re.findall(r"Library soname: \[([^]]+)\]",report)==[file.name], "Generator soname mismatch")
    return data


def build(ndk: Path) -> dict[str,bytes]:
    import subprocess
    import sys
    import tempfile
    ndk = Path(ndk).resolve()
    check("Pkg.Revision = 29." in (ndk/"source.properties").read_text(), "Expected Android NDK r29")
    check(identity(templates()) == EXPECTED_KIT, "Unexpected generator profile")
    if not (ANDROID_BIN / "rexglue").is_file():
        subprocess.run([sys.executable, "-B", HERE/"native.py", "--ndk", ndk], check=True)
    llvm = ndk/"toolchains/llvm/prebuilt/windows-x86_64/bin"
    result = {"assets/ondevice/generator.zip":kit(), "assets/ondevice/GENERATOR-NOTICE.txt":notices()}
    with tempfile.TemporaryDirectory(dir=PORT/"private/ondevice/generator", prefix="strip-") as tmp:
        for name in (*MODULES, CLI):
            original = ANDROID_BIN / ("rexglue" if name==CLI else name)
            check(original.is_file() and original.resolve()==original, "Missing generator module "+name)
            target = Path(tmp)/name
            subprocess.run([llvm/"llvm-strip.exe", "--strip-unneeded", "-o", target, original], check=True)
            result["lib/arm64-v8a/"+name] = inspect(target,llvm/"llvm-readelf.exe")
    return result
