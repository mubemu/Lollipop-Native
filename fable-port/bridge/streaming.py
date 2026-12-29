"""Adapt only the verified streaming downgrade arm for bounded mip retention."""
from pathlib import Path
import hashlib
import json
import os
import subprocess
import sys
HERE=Path(__file__).resolve().parent
sys.path.insert(0,str(HERE.parent/'title'))
from arm64 import arguments
from generate import require,sha,PRIORITY

PINS={
    "82490AF8":(13,"6680a0c068dcf34ae8fb73078b25140a7d54266122ab244b3cd9070ed8b1c743"),
    "824913B0":(148,"db92602148a89c10ac66adc5da2c50ecdf41e997ff7e5b81b95f293c7e0ad8e4"),
    "82491078":(179,"4e6d8c477fb0c8d7cd77d6457a8264cbecd5766e80bae96902c1c289d9547072"),
    "82491AF8":(37,"e609d983606278bc075611423fa41214570d6eabea834c02299cde855e912cf4"),
    "823D3148":(87,"3b6e7156f5bb494d5bb22f710dd7bb042c050565d021b1203763fd7175e9f610"),
    "823D3318":(59,"f9c0557e96c850e397303eb5d405728d7fbe86630ef4c00b4ef890947b7ba06a"),
    "823D37D0":(158,"39b3678b3e2feba39dd0f0d6bcb020dbb10c7162ca299c9d49eaff30a666db96"),
    "82984F50":(63,"f1208a0fe6262b19eadb4884ea62c393587b27f05e5b462c593d6be63f16fa01"),
    "82986B18":(185,"4c064f061992b57faed6454ff6e235e7fcef7521e4df994b8dd8ea5d0c6ed3a6")}


def adapted(code):
    root=code/"android/generated/default"
    require(root.resolve(strict=True)==root,"Unexpected generated folder")
    receipt=json.loads((code/"adaptation.json").read_bytes())
    bodies={}
    for name,(i,digest) in PINS.items():
        p=root/f"lollipop_recomp.{i}.cpp"
        require(p.resolve(strict=True)==p and receipt["generated"][p.name]==sha(p),"Unexpected unit")
        key="DEFINE_REX_FUNC(sub_"+name+")"
        text=p.read_text(encoding="utf8")
        require(text.count(key)==1,"Review changed unit")
        body=text.split(key)[1].split("DEFINE_REX_FUNC(")[0]
        require(hashlib.sha256(body.encode("utf8")).hexdigest()==digest,"Review changed streamer")
        bodies[name]=body
    return bodies


def guarded(body):
    def append(text,needle,extra):
        require(text.count(needle)==1,"Recheck changed scheduler")
        return text.replace(needle,needle+"\n"+extra)
    require(body.startswith(" {\n"),"Review loop")
    start="""extern "C" REX_FUNC(sub_82491078) {
    if(unsigned(ctx.lr)!=0x824915a4u || ctx.r4.u32){ [[clang::musttail]] return __imp__sub_82491078(ctx,base); }
    if(REX_LOAD_U32(ctx.r3.u32+240) || REX_LOAD_U32(ctx.r3.u32+472) ||
       REX_LOAD_U32(ctx.r3.u32+360)<=1u){
        [[clang::musttail]] return __imp__sub_82491078(ctx,base);
    }
    unsigned thor_flags=0;
"""
    body=start+body[3:]
    body=append(body,"loc_824911BC:\n\t// lwz r11,124(r28)\n\tctx.r11.u64 = REX_LOAD_U32(ctx.r28.u32 + 124);",
                "    thor_flags=ctx.r11.u32;")
    # The existing voluntary downgrade arm has no pending request. Preserve
    # the distinct eviction loop and the original accounting if not eligible.
    body=append(body,"if (!ctx.cr6.lt) goto loc_8249126C;","""    if (!(thor_flags&0xa0000000u) &&
        ctx.r11.s32>0 && ctx.r10.u32<=24 && ctx.r10.u32==ctx.r11.u32+1 &&
        ctx.r11.u32>=REX_LOAD_U32(ctx.r28.u32+24)){
        const unsigned owner=REX_LOAD_U32(ctx.r28.u32);
        if(owner && thor_stream_hold(REX_LOAD_U32(owner+188),ctx.r22.s32,ctx.r30.s32,
           REX_LOAD_U32(ctx.r28.u32+28+4*ctx.r10.u32),REX_LOAD_U32(ctx.r28.u32+28+4*ctx.r11.u32)))
            goto loc_8249126C;
    }""")

    return body


def compile_unit(ndk,code,out,check=False):
    prefix=('extern "C" bool thor_stream_hold(unsigned,int,int,unsigned,unsigned) noexcept;\n'
            '#include "lollipop_funcs.179.h"\nREX_EXTERN(__imp__sub_82491078);\n')
    source=(prefix+guarded(adapted(code)["82491078"])).encode("utf8")
    gen=code/"android/generated/default"
    cc=ndk/"toolchains/llvm/prebuilt/windows-x86_64/bin/clang++.exe"
    obj=out/"stream_budget.o"
    command=[cc,*arguments(ndk,gen),"-x","c++","-"]
    command+=["-fsyntax-only"] if check else ["-c","-o",obj]
    subprocess.run(command,cwd=out,input=source,check=True,creationflags=PRIORITY,
                   env=dict(os.environ,TEMP=str(out),TMP=str(out),TMPDIR=str(out)))
    print("PASS current title streamer and private request guard",hashlib.sha256(source).hexdigest())
    return obj
