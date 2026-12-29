"""Audit actual XEX import ownership, SDK source stubs and ARM64 dynamic exports.

Consumes only the user's unmodified title in a fresh private build. Does not
export game data. Function mappings exclude imported global variables.
"""
import argparse, json, os, re, struct, subprocess
from pathlib import Path
from collections import Counter, defaultdict

ROOT = Path(__file__).resolve().parents[1]


def require(ok, message):
    if not ok:
        raise ValueError(message)


def inventory(image):
    # XEX2 optional header records. See sdk/include/rex/system/util/xex2_info.h.
    u32 = lambda offset: struct.unpack_from(">I", image, offset)[0]
    require(image[:4] == b'XEX2' and 0 < u32(20) < 1024, "wrong XEX header")
    records = dict(struct.iter_unpack(">II", image[24:24 + 8*u32(20)]))
    require(len(records) == u32(20), "bad record count")
    def get(k):
        pos = records[k]
        end = pos + u32(pos)
        require(pos+4 <= end <= len(image), "invalid optional header")
        return image[pos:end]
    linked = get(0x200FF)[4:]
    require(len(linked)%16 == 0, "bad library records")
    libs = [linked[i:i+8].rstrip(b'\0').decode("ascii") for i in range(0,len(linked),16)]
    imports = get(0x103FF)
    nbytes,names = struct.unpack_from(">II",imports,4)
    begin = 12 + nbytes
    namestr = [x.decode("ascii") for x in imports[12:begin].split(b'\0') if x]
    require(len(namestr)==names, "invalid library table")
    addr = {}
    while begin < len(imports):
        size,idx,n = struct.unpack_from(">I32xHH",imports,begin)
        require(size==40+4*n and begin+size <= len(imports), "invalid import record")
        for x in struct.unpack_from(">"+str(n)+"I",imports,begin+40):
            require(x not in addr, "duplicate import")
            addr[x]=namestr[idx&255]
        begin+=size
    return libs,addr


def audit(label):
    require(re.fullmatch(r'f[0-9a-z]{2,10}',label),"invalid label")
    run = ROOT/"private/title"/label
    with (run/"game/default.xex").open("rb") as f:
        static,addr=inventory(f.read(128*1024))
    gen=(run/"generated/default/lollipop_init.cpp").read_text(encoding="utf8")
    imps=re.findall(r'\{ (0x[0-9A-F]+), __imp__(\w+) \}',gen)
    require(len(imps)==len({name for pc,name in imps})==283,"unexpected title imports")
    src=ROOT/"sdk/src/kernel"
    table=defaultdict(list)
    forms=defaultdict(list)
    for f in src.glob("*/export_table.inc"):
        for lib,ordinal,name,kind in re.findall(r'XE_EXPORT\((\w+),\s*(0x\w+),\s*(\w+),\s*(\w+)',f.read_text(encoding='utf8')):
            table[name].append((lib,ordinal,kind))
    for f in src.rglob("*.cpp"):
        for kind,name in re.findall(r'(REX_\w+)\(\s*__imp__(\w+)',f.read_text(encoding='utf8')):
            forms[name].append((kind,f.relative_to(src).as_posix()))
    nm=Path(os.environ["ANDROID_NDK_ROOT"])/"toolchains/llvm/prebuilt/windows-x86_64/bin/llvm-nm.exe"
    sym=subprocess.check_output([nm,"-D","-g","--defined-only",ROOT/"sdk/out/linux-arm64/librexruntime.so"],encoding="utf8",errors="replace")
    dynamic=set(re.findall(r" [TW] __imp__(\w+)",sym))
    rows=[]
    for pc,name in imps:
        owner=addr[int(pc,16)]
        require(len(table[name])==1 and len(forms[name])==1, f"ambiguous API {name}")
        lib,ordinal,kind=table[name][0]
        require(owner.split('.')[0]==lib and kind=='kFunction',f"library mismatch {name}/{lib}/{kind}")
        mode,source=forms[name][0]
        rows.append(dict(name=name,library=owner,ordinal=int(ordinal,16),stub='STUB' in mode,
                         dynamic=name in dynamic,form=mode,source=source))
    summary=dict(link_records=static,library_counts=dict(Counter(r["library"] for r in rows)),
                 kinds=dict(Counter(r["form"] for r in rows)),not_exported=[r["name"] for r in rows if not r["dynamic"]])
    result=run/"libraries.json"
    result.write_text(json.dumps(dict(**summary,imports=rows),indent=2,sort_keys=True)+"\n",encoding="utf8")
    print(json.dumps(summary))
    require(not summary['not_exported'], "missing runtime imports")


if __name__ == "__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("label")
    audit(parser.parse_args().label)
