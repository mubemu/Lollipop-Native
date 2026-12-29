"""Render the matching Fable runtime interface around the verified Windows emitter output."""
from collections import Counter
import argparse
import json
import re
import shutil
from generate import HERE, PORT, SOURCE, SDK_PIN, XEX_SHA, MANIFEST_SHA, UNITS, MAPPED
from generate import require, sha, run_dir, write, mappings


SDK = PORT / "sdk"
TEMPLATES = SDK / "resources/templates/codegen"
EMITTER = SOURCE / "gct/rexglue-sdk/include/rex/ppc"
SUPPORT = {
    "fpu.h": "4f14c0b699ce932c571ea1b07762bde247a8f648bcad1b712c2df060d30f941f",
    "vmx.h": "dabdacb8c278dbf2e486c2ac0618d6b4e6cb45ea590e6761be7e9962aecc217d",
}
EXPECTED = {
    "pch_h.inja": "984d9dc79fe81db90cca9b8aa50382d80958de824ae63676051e4187c307237a",
    "_indirect_call.inja": "352a80771ca0d209235493d6c9144057ccf60d1f94dfb9e37a7f38a0b1f89bcf",
    "init_cpp.inja": "bb6ef59347bcaf8001a5ac61325ca51c4519ed891ca144f222851e9182ece802",
}
ABI = {
    "ppc/context.h": "5f84d78c38cf626cf4c8107293cd9824f6e8cf81225f201b608505698273dc36",
    "platform/fpscr.h": "e1f98e71630e8dc9efaae4db831679c64273419d612256d76193fb5bd8930adb",
}
CHANGES = (
    (b".Compare<", b".compare<", 217534),
    (b".Compare(", b".compare(", 17715),
    (b".SetFromMask(", b".setFromMask(", 602),
    (b"ctx.fpscr.DisableFlushMode()", b"ctx.fpscr.disableFlushMode()", 36788),
    (b"ctx.fpscr.DisableFlushModeUnconditional()", b"title_abi::clear_flush(ctx.fpscr)", 586),
    (b"ctx.fpscr.LoadFromHost()", b"title_abi::from_host(ctx.fpscr)", 5),
    (b"ctx.fpscr.StoreToHost(", b"ctx.fpscr.storeFromGuest(", 4),
    (b"ctx.fpscr.SetFlushMode(ctx.vscr.nj)", b"title_abi::set_flush(ctx.fpscr,title_abi::vector_nj(ctx))", 1347),
    (b"ctx.vscr.nj)", b"title_abi::vector_nj(ctx))", 1),
    (b"ctx.vscr.sat |=", b"ctx.vscr_sat |=", 248),
)


def pinned(path, table):
    require(all(sha(path / name) == value for name, value in table.items()), "Changed dependency " + str(path.name))


def once(s, before, after):
    require(s.count(before) == 1, "Unexpected template token")
    return s.replace(before, after)


def render(source, target, rows):
    hdr = (source / "lollipop_pch.h").read_text()
    rec = (source / "lollipop_init.cpp").read_text()
    flags = dict(re.findall(r"^\s*\.(\w+) = (true|false),", rec, re.M))
    require(len(flags) == 8 and set(flags.values()) == {"false"}, "Unknown guest register profile")
    require("#define REX_SHIM_HEAP 0" in hdr and "RegisterRecompiledModules" not in rec,
            "Unexpected heap or additional executable")
    pch = (TEMPLATES / "pch_h.inja").read_text()
    for flag in flags:
        pch, count = re.subn(r"{% if config_flags\." + flag + r" %}.*?{% endif %}", "", pch, flags=re.S)
        require(count == 1, "Unexpected codegen flags")
    for key in ("image_base", "image_size", "code_base", "code_size", "thunk_reserve_size"):
        token = re.findall(r"^#define REX_" + key.upper() + r" (0x[0-9A-Fa-f]+)ull$", hdr, re.M)
        require(len(token) == 1, "Missing image layout")
        pch = once(pch, "{{ " + key + " }}", token[0])
    pch = once(pch, "{% if rexcrt_heap %}1{% else %}0{% endif %}", "0")
    dispatch = (TEMPLATES / "_indirect_call.inja").read_text()
    tail = dispatch[dispatch.index("#define REX_CALL_INDIRECT_FUNC"):]
    tail = once(tail, "REX_CALL_INDIRECT_FUNC(x)", "REX_TAIL_INDIRECT_FUNC(x)")
    tail = once(tail, "rex_indirect_func_(ctx, base);", "[[clang::musttail]] return rex_indirect_func_(ctx, base);")
    pch = once(pch, '{% include "codegen/_indirect_call.inja" %}', dispatch + "\n" + tail)
    pch += '\n#ifdef FABLE_CODEGEN_BODY\n#include "compat.h"\n#endif\n'
    init = (TEMPLATES / "init_cpp.inja").read_text()
    init = once(init, "{{ project }}", "lollipop")
    init, removed = re.subn(r"{% if has_dll_modules and not is_dll %}.*?{% endif %}", "", init, flags=re.S)
    require(removed == 2, "Unexpected module profile")
    for flag in flags:
        init = once(init, "{{ config_flags." + flag + " }}", "false")
    initializers = "".join("\t{ " + addr + ", " + name + " },\n" for addr, name in rows)
    begin, end = init.index("{% for fn in functions %}"), init.index("{% endfor %}") + len("{% endfor %}")
    init = init[:begin] + initializers + init[end:]
    for name, value in (("lollipop_pch.h", pch), ("lollipop_init.cpp", init)):
        require("{%" not in value and "{{" not in value, "Unresolved SDK token")
        (target / name).write_text(value, encoding="utf-8", newline="\n")


def adapt(label):
    run = run_dir(label)
    raw = run / "generated/default"
    rec = json.loads((run / "generation.json").read_text())
    require(rec["schema"] == 1 and rec["sdk"] == SDK_PIN and rec["xex_sha256"] == XEX_SHA and
            rec["manifest_sha256"] == MANIFEST_SHA and rec["mapped"] == MAPPED and rec["units"] == UNITS,
            "Unverified raw generation")
    require(set(rec["generated"]) == {p.name for p in raw.glob("lollipop*")}, "Unknown generated files")
    pinned(raw, rec["generated"])
    pinned(TEMPLATES, EXPECTED)
    pinned(SDK / "include/rex", ABI)
    pinned(EMITTER, SUPPORT)
    target = run / "android/generated/default"
    require(target.resolve() == target, "Redirected stage")
    target.mkdir(parents=True)
    (target / "emitter").mkdir()
    for name in SUPPORT:
        shutil.copyfile(EMITTER / name, target / "emitter" / name)
    shutil.copyfile(HERE / "compat.h", target / "compat.h")
    for f in raw.glob("lollipop*.h"):
        if f.name != "lollipop_pch.h":
            shutil.copyfile(f, target / f.name)
    rows = mappings(raw)
    render(raw, target, rows)
    require(rows == mappings(target), "Changed ordered address-to-host table")
    counts = Counter()
    for i in range(UNITS):
        name = f"lollipop_recomp.{i}.cpp"
        text = (raw / name).read_bytes()
        require(b"mtvscr" not in text, "Unexpected vector mode writer")
        counts["bodies"] += text.count(b"DEFINE_REX_FUNC(")
        for old, new, _ in CHANGES:
            counts[old.decode()] += text.count(old)
            text = text.replace(old, new)
        require(b"ctx.vscr." not in text, "Unmapped vector state")
        (target / name).write_bytes(text)
    require(counts["bodies"] == 51102 and all(counts[a.decode()] == n for a, _, n in CHANGES),
            "Changed emitter instruction profile")
    record = dict(schema=1, sdk=SDK_PIN, templates=EXPECTED, runtime=ABI, emitter=SUPPORT,
                  raw_sha256=sha(run / "generation.json"), changes=counts, mapped=len(rows),
                  generated={p.relative_to(target).as_posix(): sha(p) for p in target.rglob("*") if p.is_file()})
    write(run / "adaptation.json", record)
    print(f"Validated {len(rows)} ordered mappings and {counts['bodies']} emitted bodies", flush=True)


if __name__ == "__main__":
    args = argparse.ArgumentParser(description=__doc__)
    args.add_argument("label")
    adapt(args.parse_args().label)
