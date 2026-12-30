"""Package the standalone ARM64 release. Never install, sign or contact a device."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import sys
import tempfile
import zipfile

APP=Path(__file__).resolve().parent
ROOT=APP.parent
PACKAGE="io.candy.fableport"
sys.path.insert(0,str(ROOT/"ondevice"))
import bundle
VERSION="1.1.0"
CODE=110
LEGACY_SHA="acf2d7b5b45558e1d7316206603680e3ad28e044329413cd9b1aa41611ab7c14"
LEGACY_BYTES=49354096
TOOLS=("libllvm.so","librexglue_cli.so")+tuple("librex"+part+".so" for part in
       "app apu base filesystem gpu hid kernel ppc ui xam xbdm".split())
MOBILE_ASSETS={bundle.DATA+n for n in (*bundle.ZIPS,"compiler.json","NOTICE.txt","GENERATOR-NOTICE.txt")}
TITLE="liblollipop.so"
LIBS=("libSDL3.so","librexruntime.so","librexgpu-xenos.so","libc++_shared.so",
      "libmain_hook.so","libhook_impl.so","libfile_redirect_hook.so","libgsl_alloc_hook.so")
SYSTEM={"libm.so","libc.so","libdl.so","libandroid.so","liblog.so","libOpenSLES.so",
        "libvulkan.so","libaaudio.so","libz.so","libEGL.so","libGLESv2.so","libGLESv3.so",
        "libjnigraphics.so","libmediandk.so","libnativewindow.so","libatomic.so"}
XEX_SHA="a687f47d537b011600146c665e59f5d2b4d4243284799d84fee7da45cdd2df26"
XEX_LENGTH=20561920
CONTROLLER_SHA="3bb5d739727b72688cdfe4fe2a3dd6fd7005a2fd2aac311deeda1e53c23e3981"
UPSTREAM="c10d5f4bb466e25b90b4f957496bf2c35a1eeebe"
SDK=ROOT/"sdk"
SD_ROOT="Android/data/"+PACKAGE+"/files/LollipopNative"
NATIVE="lib/arm64-v8a/"
NOTICE="assets/NOTICE.txt"
SIGNED_META=re.compile(r"META-INF/(?:MANIFEST\.MF|[A-Za-z0-9_-]{1,64}\.(?:SF|RSA|EC|DSA))")
RESOURCE=re.compile(r"res/(?:drawable(?:-v[0-9]+)?/(?:icon|candy_back|candy_ink|candy_front)|mipmap-anydpi-v(?:26|33)/ic_launcher)\.xml")
FONTS=("Barlow-SemiBold.ttf","BarlowCondensed-ExtraBold.ttf","BarlowCondensed-BlackItalic.ttf")
HAL="libvulkan_freedreno.so"
HAL_SHA="7d346e7d60734989515a7f126af348a314f6ca4ea2ac1ab6979a44289dda266a"
HAL_LENGTH=13940856
DRIVER_PARTS=("meta.json",HAL,"README.txt","LICENSES.txt")
DRIVER_ZIP_SHA="7e9bc50b75dfe6f68b1cd6b9b8e5f93dc4e57a50668c06308fbfe4ef647abdb4"
ASSETS={"assets/type/"+f for f in FONTS}|{"assets/drivers/"+f for f in DRIVER_PARTS}

def release_assets():
    archive=Path(os.environ.get("MUBEMU_ZIP",ROOT.parent/"mubemu-release/MubEmu-Turnip-360.zip"))
    check(sha(archive)==DRIVER_ZIP_SHA,"MubEmu package differs from the reviewed archive")
    with zipfile.ZipFile(archive) as z:
        check(sorted(z.namelist())==sorted(DRIVER_PARTS),"Unexpected driver archive entries")
        assets={"assets/drivers/"+name:z.read(name) for name in DRIVER_PARTS}
    hal=assets["assets/drivers/"+HAL]
    check(len(hal)==HAL_LENGTH and hashlib.sha256(hal).hexdigest()==HAL_SHA and
          hal[:6]==b"\x7fELF\x02\x01" and hal[16:20]==b"\x03\x00\xb7\x00","Unexpected driver binary")
    meta=json.loads(assets["assets/drivers/meta.json"])
    check(meta["name"]=="MubEmu Turnip 360" and meta["libraryName"]==HAL and
          meta["minApi"]==31 and meta["packageVersion"]=="1.0.0","Unexpected driver identity")
    for name in FONTS:assets["assets/type/"+name]=(APP/"assets/type"/name).read_bytes()
    return assets


def check(ok,msg):
    if not ok:raise ValueError(msg)


def run(*args,capture=False):
    p=subprocess.run([str(v) for v in args],check=True,timeout=360,
             creationflags=getattr(subprocess,"BELOW_NORMAL_PRIORITY_CLASS",0),
             stdout=subprocess.PIPE if capture else None,encoding="utf8",errors="replace")
    return p.stdout


def stream_sha(f):
    h=hashlib.sha256()
    for chunk in iter(lambda:f.read(1024*1024),b""):h.update(chunk)
    return h.hexdigest()


def sha(path):
    with Path(path).open("rb") as f:return stream_sha(f)


def add(z,name,data):
    item=zipfile.ZipInfo(name,(1980,1,1,0,0,0))
    item.create_system=3
    item.external_attr=0o100644<<16
    z.writestr(item,data,compress_type=zipfile.ZIP_DEFLATED,compresslevel=5)


def elf(path,reader,title=False):
    with path.open("rb") as f:header=f.read(64)
    check(len(header)==64 and header[:7]==b"\x7fELF\x02\x01\x01" and
          struct.unpack_from("<HHI",header,16)==(3,183,1),"Expected ARM64 ELF shared object "+path.name)
    dynamic=run(reader,"--dynamic","--wide",path,capture=True)
    needed=re.findall(r"\(NEEDED\)[^\n]*\[([^\]]+)\]",dynamic)
    names=re.findall(r"\(SONAME\)[^\n]*\[([^\]]+)\]",dynamic)
    check(len(needed)==dynamic.count("(NEEDED)") and len(names)==dynamic.count("(SONAME)"),
          "Unexpected dynamic metadata in "+path.name)
    check(not names or names==[path.name],"Unexpected SONAME in "+path.name)
    unresolved=set(needed)-set(LIBS)-SYSTEM
    check(not unresolved,"Unknown dynamic dependencies for "+path.name+" "+str(sorted(unresolved)))
    check("(TEXTREL)" not in dynamic,"Text relocations in "+path.name)
    check(path.name not in needed and TITLE not in needed,"Unexpected title dependency")
    info={"bytes":path.stat().st_size,"sha256":sha(path),"needed":sorted(needed),
          "soname":names[0] if names else None}
    if title:
        symbols=run(reader,"--dyn-syms","--wide",path,capture=True)
        exports=set(re.findall(r"\bFUNC\s+(?:GLOBAL|WEAK)\s+(?:DEFAULT|PROTECTED)\s+\d+\s+([A-Za-z0-9_]+)",symbols))
        check("SDL_main" in exports,"Sidecar must export SDL_main")
        info.update(sdl_main=True,original_frames="Java_io_candy_fableport_GameActivity_nativeFrames" in exports)
    return info


def license_text(ndk):
    third=SDK/"thirdparty"
    notices=[("FableDroid",ROOT/"upstream/LICENSE.fabledroid"),
             ("ReXGlue SDK and Xenia",SDK/"LICENSE"),
             ("Barlow and Barlow Condensed",APP/"assets/type/OFL-Barlow.txt"),
             ("Title integration",ROOT/"bridge/LICENSE.lollipop"),
             ("Android NDK",ndk/"NOTICE"),("LLVM toolchain",ndk/"NOTICE.toolchain")]
    # Read only an explicit inventory of license files, never a whole asset directory.
    for item in ("aes_128/LICENSE","cli11/LICENSE","FFmpeg/LICENSE.md","FFmpeg/COPYING.LGPLv2.1",
                 "FFmpeg/COPYING.LGPLv3","fmt/LICENSE","glslang/LICENSE.txt","imgui/LICENSE.txt",
                 "inja/LICENSE","libmspack/libmspack/COPYING.LIB","o1heap/LICENSE","libadrenotools/LICENSE","libadrenotools/lib/linkernsbypass/LICENSE",
                 "sdl3/LICENSE.txt",
                 "simde/COPYING","spdlog/LICENSE","spirv-headers/LICENSE","spirv-tools/LICENSE",
                 "tomlplusplus/LICENSE","utfcpp/LICENSE","vulkan-headers/LICENSE.md",
                 "vulkan-memory-allocator/LICENSE.txt","xxHash/LICENSE"):
        notices.append((item,third/item))
    blocks=["Lollipop Native 1.0.0",
        "Android bootstrap adapted from FableDroid at https://github.com/hardsilinder/FableDroid/tree/"+UPSTREAM+
        ". Modified ReXGlue SDK. Includes MubEmu Turnip 360, based on Mesa Turnip. See assets/drivers/LICENSES.txt.",
        "SDL3 https://github.com/libsdl-org/SDL/tree/147a8ee32dbf9ac02f3794964490687b6bbda1bc"
        " includes a local disconnect check in SDLControllerManager. The application package omits title code and data."]
    # The enabled, private Android backend uses the owner's separate library.
    # Include the upstream notices and license only. The owner's interpolation resource is never packaged.
    if (ROOT/"build/CMakeCache.txt").is_file() and re.search(
            r"^THOR_ENABLE_LSFG:[^=]+=ON$", (ROOT/"build/CMakeCache.txt").read_text(),re.M):
        policy=ROOT.parent/"thor-native/private/lsfg/pinned/ext/lsfg-vk"
        blocks.append("Optional Android LSFG renderer, using the GPL-3.0-or-later Android "
                      "bridge from Deemo385/PPSSPP-LSFG-Android at b2c37b9e4381c4b03049cd98878bd8bbaaa9fada. "
                      "Local changes adapt pacing and resource synchronization. "
                      "The independent Lossless Scaling library is supplied separately by its owner.")
        notices.extend([("LSFG Android integration",policy/"ANDROID.md"),
                        ("LSFG Vulkan license",policy/"LICENSE.md")])
    for name,path in notices:
        raw=path.read_bytes()
        check(raw and b"\0" not in raw,"Invalid notice for "+name)
        try:content=raw.decode("utf-8-sig")
        except UnicodeDecodeError:content=raw.decode("latin1")
        blocks.extend([name,content])
    stb=(third/"stb/stb_image.h").read_text(encoding="utf-8")
    start=stb.rfind("ALTERNATIVE A - MIT License")
    check(start>0 and "Copyright" in stb[start:],"Missing stb notice")
    blocks.extend(["stb_image",stb[start:].split("*/",1)[0].rstrip()])
    return "\n\n".join(blocks).encode("utf8")


def build_info(title,size,key,volume,version,recipe):
    check(bool(re.fullmatch(r'[0-9a-f]{64}',recipe)),'Build recipe must be a SHA-256 digest')
    check(all(re.fullmatch(r"[0-9a-f]{64}",v) for v in (title,key)),"Invalid build digest")
    check(type(size) is int and 64<=size<2**32 and type(version) is int and 1<=version<=2100000000,
          "Invalid version or module length")
    check(not volume or re.fullmatch(r"[A-Z0-9-]{1,36}",volume),"Invalid card identifier")
    return (f"package {PACKAGE};\nfinal class BuildInfo {{\n"
          f'    static final String TITLE_SHA="{title}", XEX_SHA="{XEX_SHA}";\n'
          f'    static final long TITLE_LENGTH={size}L, XEX_LENGTH={XEX_LENGTH}L;\n'
          f'    static final String CACHE_KEY="{key}", VOLUME="{volume}";\n'
          f'    static final String RECIPE="{recipe}";\n'
          f'    static final String DRIVER_SHA="{HAL_SHA}";\n'
          f'    static final long DRIVER_BYTES={HAL_LENGTH}L;\n'
          f'    static final int VERSION={version};\n}}\n')


def java_sources(work,identity):
    sdl=SDK/"thirdparty/sdl3/android-project/app/src/main/java"
    manager=sdl/"org/libsdl/app/SDLControllerManager.java"
    check(sha(manager)==CONTROLLER_SHA,"Review SDL controller enumeration after an SDK revision change")
    src=manager.read_text(encoding="utf8")
    line="                    InputDevice joystickDevice = InputDevice.getDevice(device_id);\n"
    check(src.count(line)==1,"Unexpected controller enumeration")
    fixed=src.replace(line,line+"                    // Local fix for a disconnect during enumeration.\n"
                       "                    if (joystickDevice == null) continue;\n")
    axis="    static native void onNativeJoy(int device_id, int axis,"
    check(fixed.count(axis)==1,"Review SDL stick entry")
    fixed=fixed.replace(axis,axis.replace("static native","public static native"))
    dest=work/"generated"
    dest.mkdir()
    (dest/manager.name).write_text(fixed,encoding="utf8")
    # SDL's standard windowed startup posts an asynchronous bar reveal. This
    # app is fullscreen from its first layout until SDL gives up the surface.
    activity=manager.with_name("SDLActivity.java")
    source=activity.read_text(encoding="utf8")
    boot_style="        setWindowStyle(false);"
    check(source.count(boot_style)==1,"Check SDL startup window policy")
    (dest/activity.name).write_text(source.replace(boot_style,
        "        // Local change for the fixed fullscreen game surface.\n"
        "        setWindowStyle(true);"),encoding="utf8")
    (dest/"BuildInfo.java").write_text(identity,encoding="ascii")
    sources=APP/"src/io/candy/fableport"
    return [*(sources/k for k in ("Card.java","LauncherActivity.java","GameActivity.java","SessionFiles.java","SaveTransfer.java",
             "RadarModel.java","RadarView.java","ThorScreen.java","FramePanel.java","ThorShortcut.java",
             "Brand.java","MenuArt.java","ReleaseMenu.java","CocoonShortcut.java","XendroidFolder.java",
             "AtomicRecord.java","BuildReceipt.java","DriverChoice.java","PlayerOptions.java")),
            *bundle.java_sources(),
            *(ROOT/"importer/src/io/candy/fableport"/k for k in
              ("Disc.java","IsoIndex.java","IsoImport.java","IsoPicker.java","ImportFlow.java")),
            dest/manager.name,dest/activity.name,dest/"BuildInfo.java",
            *(p for p in sorted(sdl.rglob("*.java")) if p not in (manager,activity))]


def compile_java(work,java,jar,identity,profile):
    sources=java_sources(work,identity)
    mobile=work/"generated/MobileProfile.java"
    mobile.write_text(profile,encoding="ascii")
    sources.append(mobile)
    target=work/"classes"
    target.mkdir()
    run(java/"bin/javac.exe","-J-XX:ActiveProcessorCount=2","-nowarn","--release","11",
        "-encoding","UTF-8","-classpath",jar,"-d",target,*sources)
    return target


def inventory(apk,signed=False):
    result={}
    with zipfile.ZipFile(apk) as z:
        for i in z.infolist():
            name=i.filename
            check(name not in result and not i.is_dir(),"Duplicate or unexpected directory entry")
            check(name in {"AndroidManifest.xml","resources.arsc","classes.dex",NOTICE} or
                  name in {NATIVE+lib for lib in LIBS+TOOLS} or RESOURCE.fullmatch(name) or name in ASSETS|MOBILE_ASSETS or
                  (signed and SIGNED_META.fullmatch(name)),"Unexpected APK entry "+name)
            check(i.file_size>0 and not i.flag_bits&1,"Empty or inaccessible APK entry")
            if name.startswith(NATIVE):
                check(i.compress_type==zipfile.ZIP_DEFLATED,"Native extraction requires compressed libraries")
            with z.open(i) as f:result[name]=stream_sha(f)
    check(set(result)>={"AndroidManifest.xml","resources.arsc","classes.dex",NOTICE,*(NATIVE+s for s in LIBS+TOOLS)}
          and (ASSETS|MOBILE_ASSETS)<=set(result) and result["assets/drivers/"+HAL]==HAL_SHA
          and sum(bool(RESOURCE.fullmatch(k)) for k in result)>=5,"Incomplete Android package")
    return {k:v for k,v in result.items() if not SIGNED_META.fullmatch(k)}

def verify_set(apk,receipt):
    r=json.loads(receipt.read_text(encoding="utf8"))
    check(r["package"]==PACKAGE and r["abi"]=="arm64-v8a" and r["version"]==CODE,"Wrong release manifest")
    check(r["sd_root"]==SD_ROOT and r["xex"]=={"sha256":XEX_SHA,"bytes":XEX_LENGTH},"Wrong SD inventory")
    check(r["apk_entries"]==inventory(apk,signed=True),"APK payload differs from checked unsigned package")
    check(set(r["libraries"])==set(LIBS) and all(r["libraries"][lib]["sha256"]==r["apk_entries"][NATIVE+lib]
          for lib in LIBS),"Native payload digest mismatch")
    with zipfile.ZipFile(apk) as z:
        payload={n:z.read(n) for n in sorted(MOBILE_ASSETS|{NATIVE+t for t in TOOLS})}
        key,_=bundle.profile(payload,r['libraries'])
        check(key==r['recipe'] and key.encode() in z.read('classes.dex'),'Build recipe mismatch')
    print("PASS APK payload, signed build kit, game-free offline installer and storage layout",flush=True)


def portable_recipe_schema(packed):
    """Normalize the one reviewed runtime-only quad variant to its disk ABI."""
    # NDK ARM64 packs thor_quad_split into a previously zero padding bit.
    # Disk writes explicitly clear it before hashing. Reject any other source
    # revision from this exception, including changes to the helper itself.
    if hashlib.sha256(packed.encode("utf8")).hexdigest()!=(
            "64df4fd3acaff4b460cacadf77e662b8676c986da5466c43e700ea0e998bcf3f"):
        return packed
    a=packed.index("    // Former zero padding.")
    b=packed.index("\n",packed.index("    uint32_t thor_quad_split : 1;",a))+1
    c=packed.index("    bool QuadCompatible(",b)
    d=packed.index("    PipelineDescription(const PipelineDescription& description)",c)
    base=packed[:a]+packed[b:c]+packed[d:]
    check(hashlib.sha256(base.encode("utf8")).hexdigest()==
          "d32dcbcd38c2d449b12721f9695dc7853c3aaefd81e2fc67628054e7184ebf8b",
          "Unexpected portable pipeline recipe")
    return base


def shader_schema(sdk=SDK,game=XEX_SHA,upstream=UPSTREAM):
    """Identify reusable shader inputs independently of ELF linking/instrumentation.

    SDK code still validates recipe version, device requirements, checksums and
    the driver's pipelineCacheUUID when opening the per-device Vulkan blob.
    """
    inputs={}
    for parent in ("include/rex/graphics/pipeline/shader","src/graphics/pipeline/shader"):
        names=sorted(p for p in (sdk/parent).iterdir() if p.is_file() and
                     p.name.startswith(("spirv","translator","shader")) and p.suffix in (".h",".cpp"))
        check(names,"Missing shader translator inputs")
        for p in names:inputs[p.relative_to(sdk).as_posix()]=p.read_text(encoding="utf8")
    header=(sdk/"include/rex/graphics/vulkan/pipeline_cache.h").read_text(encoding="utf8")
    first=header.index("REXPACKEDSTRUCT(ShaderStoredHeader")
    last=header.index("});",header.index("REXPACKEDSTRUCT(PipelineStoredDescription",first))
    inputs["packed"]=portable_recipe_schema(header[first:last+3])
    inputs["game"]=game
    inputs["sdk"]=upstream
    inputs["profile"]="thor.arm64.vk.strict.1"
    return hashlib.sha256(json.dumps(inputs,sort_keys=True,separators=(",",":")).encode("utf8")).hexdigest()


def package(args):
    out=args.out.resolve()
    bt=args.sdk/"build-tools/36.0.0"
    jar=args.sdk/"platforms/android-35/android.jar"
    ndk=args.ndk.resolve()
    llvm=ndk/"toolchains/llvm/prebuilt/windows-x86_64"
    reader=llvm/"bin/llvm-readelf.exe"
    check(args.version_code==CODE,"Unexpected release version")
    runtime=args.runtime.resolve()
    libraries={name:runtime/name for name in LIBS}
    libraries["libc++_shared.so"]=llvm/"sysroot/usr/lib/aarch64-linux-android/libc++_shared.so"
    notice=license_text(ndk)
    extra=release_assets()
    mobile=bundle.assemble(ndk)
    check(set(mobile)==MOBILE_ASSETS|{NATIVE+t for t in TOOLS},"Unexpected mobile compiler files")
    extra.update(mobile)
    check(not out.exists(),"Choose a fresh output directory")
    out.mkdir(parents=True)
    with tempfile.TemporaryDirectory(prefix="fable-package-") as temp:
        work=Path(temp)
        stripped=work/"native"
        stripped.mkdir()
        lib_info={}
        for name,path in libraries.items():
            dest=stripped/name
            run(llvm/"bin/llvm-strip.exe","--strip-unneeded","-o",dest,path)
            lib_info[name]=elf(dest,reader)
        key=shader_schema()
        recipe,profile=bundle.profile(mobile,lib_info)
        source=build_info(LEGACY_SHA,LEGACY_BYTES,key,args.volume,args.version_code,recipe)
        classes=compile_java(work,args.java,jar,source,profile)
        with zipfile.ZipFile(work/"classes.jar","w") as z:
            for f in sorted(classes.rglob("*.class")):add(z,f.relative_to(classes).as_posix(),f.read_bytes())
        dex=work/"dex"
        dex.mkdir()
        run(args.java/"bin/java.exe","-XX:ActiveProcessorCount=2","-Xmx1g","-cp",bt/"lib/d8.jar",
            "com.android.tools.r8.D8","--release","--min-api","31","--lib",jar,
            "--output",dex,work/"classes.jar")
        check(sorted(f.name for f in dex.iterdir())==["classes.dex"],"Unexpected DEX set")
        run(bt/"aapt2.exe","compile","--dir",APP/"res","-o",work/"resources.zip")
        raw=work/"raw.apk"
        run(bt/"aapt2.exe","link","-I",jar,"--manifest",APP/"AndroidManifest.xml",
            "--min-sdk-version","31","--target-sdk-version","35","--replace-version","--version-code",args.version_code,
            "--version-name",VERSION,"-o",raw,work/"resources.zip")
        with zipfile.ZipFile(raw,"a") as z:
            add(z,"classes.dex",(dex/"classes.dex").read_bytes())
            add(z,NOTICE,notice)
            for name,data in sorted(extra.items()):add(z,name,data)
            for name in LIBS:add(z,NATIVE+name,(stripped/name).read_bytes())
        aligned=out/"release-aligned.apk"
        run(bt/"zipalign.exe","-P","16","4",raw,aligned)
        run(bt/"zipalign.exe","-c","-P","16","4",aligned)
        badging=run(bt/"aapt2.exe","dump","badging",aligned,capture=True)
        check(f"package: name='{PACKAGE}' versionCode='{args.version_code}'" in badging and
              f"launchable-activity: name='{PACKAGE}.LauncherActivity'" in badging and
              ("minSdkVersion:'31'" in badging or "sdkVersion:'31'" in badging) and "targetSdkVersion:'35'" in badging and
              "native-code: 'arm64-v8a'" in badging and "uses-permission:" not in badging and
              f"versionName='{VERSION}'" in badging and "application-label:'Lollipop Native'" in badging,
              "Unexpected app identity, SDK level, permission or ABI")
        entries=inventory(aligned)
        check(entries[NOTICE]==hashlib.sha256(notice).hexdigest(),"Notices changed")
        receipt=out/"sideload.json"
        receipt.write_text(json.dumps(dict(package=PACKAGE,abi="arm64-v8a",version=args.version_code,
            launcher=PACKAGE+"/.LauncherActivity",sd_root=SD_ROOT,recipe=recipe,
            volume=args.volume,game_root="game",xex={"sha256":XEX_SHA,"bytes":XEX_LENGTH},
            libraries=lib_info,cache_key=key,upstream=UPSTREAM,apk_entries=entries,
            unsigned_sha256=sha(aligned)),indent=2)+"\n",encoding="utf8")
        verify_set(aligned,receipt)
        print("Unsigned aligned APK",aligned)
        print("Android installer recipe",recipe)


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sdk",type=Path)
    parser.add_argument("--ndk",type=Path)
    parser.add_argument("--java",type=Path)
    parser.add_argument("--runtime",type=Path,default=SDK/"out/linux-arm64")
    parser.add_argument("--out",type=Path)
    parser.add_argument("--volume",default="")
    parser.add_argument("--version-code",type=int,default=CODE)
    parser.add_argument("--verify",nargs=2,type=Path,metavar=("APK","RECEIPT"),
                        help="Check payload and build kit hashes. Verify the APK signature separately.")
    args=parser.parse_args()
    if args.verify:verify_set(*args.verify)
    else:
        if not all((args.sdk,args.ndk,args.java,args.out)):
            parser.error("provide --sdk --ndk --java --out")
        package(args)


if __name__=="__main__":main()
