"""Offline APK, ELF, asset and update identity checks. No device or native execution."""
import argparse,hashlib,json,os,re,subprocess,sys,tempfile,zipfile
from pathlib import Path

ROOT=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(ROOT/"app"))
from package import PACKAGE,LIBS,HAL,HAL_SHA,ASSETS,inventory,release_assets,sha,check,verify_set,TOOLS,SYSTEM,LEGACY_SHA,bundle

def run(*argv):
    return subprocess.check_output(list(map(str,argv)),text=True,encoding="utf8",errors="replace",
        creationflags=getattr(subprocess,"CREATE_NO_WINDOW",0))

def inspect(apk,previous=None,receipt=None):
    sdk=Path(os.environ["ANDROID_HOME"])
    bt=sdk/"build-tools/36.0.0"
    java=Path(os.environ["JAVA_HOME"])/"bin/java.exe"
    bin_dir=Path(os.environ["ANDROID_NDK_ROOT"])/"toolchains/llvm/prebuilt/windows-x86_64/bin"
    def certificate(path):
        report=run(java,"-XX:ActiveProcessorCount=2","-jar",bt/"lib/apksigner.jar","verify","--verbose","--print-certs",path)
        digests=re.findall(r"certificate SHA-256 digest: ([a-f0-9]{64})",report)
        check(len(digests)==1 and "Number of signers: 1" in report and "Verified using v3 scheme (APK Signature Scheme v3): true" in report,
                "Expected one verified APK v3 signer")
        return digests[0]
    signed=certificate(apk)
    if previous:check(certificate(previous)==signed,"Update certificate differs")
    run(bt/"zipalign.exe","-c","-P","16","4",apk)
    badging=run(bt/"aapt2.exe","dump","badging",apk)
    xml=run(bt/"aapt2.exe","dump","xmltree",apk,"--file","AndroidManifest.xml")
    resources=run(bt/"aapt2.exe","dump","resources",apk)
    check("versionCode='110' versionName='1.1.0'" in badging and "application-label:'Lollipop Native'" in badging and
          "name='"+PACKAGE+"'" in badging and "minSdkVersion:'31'" in badging and "targetSdkVersion:'35'" in badging
          and "native-code: 'arm64-v8a'" in badging and "uses-permission" not in xml,"Unexpected manifest")
    for key,value in (("debuggable","false"),("allowBackup","false"),("extractNativeLibs","true"),("usesCleartextTraffic","false")):
        check(re.search(":"+key+r"\([^)]+\)="+value,xml),"Check "+key)
    activities=xml.split("E: activity (")
    check(len(activities)==3 and ".LauncherActivity" in activities[1] and ".GameActivity" in activities[2],"Invalid activities")
    for entry,visible,orientation in [(activities[1],"true",6),(activities[2],"false",0)]:
        check(re.search(r":exported\([^)]+\)="+visible,entry) and
              re.search(r":screenOrientation\([^)]+\)="+str(orientation),entry),"Invalid activity policy")
    for res in ["candy_front","candy_back","candy_ink","style/Lollipop","mipmap-anydpi-v26","mipmap-anydpi-v33"]:
        check(res in resources,"Missing "+res)
    themed=run(bt/"aapt2.exe","dump","xmltree",apk,"--file","res/mipmap-anydpi-v33/ic_launcher.xml")
    check("E: monochrome" in themed and "E: foreground" in themed and "E: background" in themed,"Invalid adaptive icon")
    entries=inventory(apk,True)
    checks=release_assets()
    report=dict(package=PACKAGE,version="1.1.0",versionCode=110,api=[31,35],permissions=[],abi="arm64-v8a",
        apk_bytes=apk.stat().st_size,apk_sha256=sha(apk),v3_signer_sha256=signed,same_cert_as_previous=bool(previous),
        landscape=True,debuggable=False,driver_sha256=HAL_SHA,entries=entries,objects={})
    with tempfile.TemporaryDirectory() as work, zipfile.ZipFile(apk) as z:
        check(z.testzip() is None,"Bad ZIP CRC")
        check(set(checks)==ASSETS and all(z.read(name)==data for name,data in checks.items()),"Asset mismatch")
        dex=z.read("classes.dex")
        for name in [b"Add to Cocoon",b"lollipop-native-play",b"MubEmu Turnip 360",HAL_SHA.encode(),b"trailGuard",b"presentLead",b"motionQuality",b"quick-settings-v1"]:
            check(name in dex,"DEX missing "+name.decode())
        for mark in [b"engineTicks",b"driver-test.txt",b"qa-mask.txt",b"0.3.0-test",b"spinTest",b"candy.nativegame.bench"]:
            check(mark not in dex,"Obsolete launcher entry")
        for key in (b"Select ISO",b"Build game",b"MobileBuilder",b"BuildSession",b"libllvm.so",b"librexglue_cli.so",LEGACY_SHA.encode()):
            check(key in dex,"Missing on-device build class or pin")
        for kit in bundle.ZIPS:
            data=z.read(bundle.DATA+kit)
            bundle.inspect_zip(data)
            check(hashlib.sha256(data).hexdigest().encode() in dex,"Missing kit digest")
        files=[]
        for name in LIBS+TOOLS+(HAL,):
            path=Path(work)/name
            path.write_bytes(z.read(("assets/drivers/" if name==HAL else "lib/arm64-v8a/")+name))
            files.append(path)
        for path in files:
            info=run(bin_dir/"llvm-readelf.exe","-Whld",path)
            check("AArch64" in info and "ELF64" in info and "DYN (" in info and "RPATH" not in info and
                  "RUNPATH" not in info and "TEXTREL" not in info,"Invalid dynamic section for "+path.name)
            loads=[int(l.split()[-1],16) for l in info.splitlines() if l.strip().startswith("LOAD ")]
            check(loads and min(loads)>=16384,"Invalid alignment "+path.name)
            check(all("RWE" not in l for l in info.splitlines() if l.strip().startswith(("LOAD ","GNU_STACK"))),"W+X segment")
            deps=re.findall(r"Shared library: \[([^\]]+)\]",info)
            if path.name in TOOLS:
                check(set(deps)<=set(LIBS+TOOLS)|SYSTEM,"Unknown compiler dependency")
                check(sha(path).encode() in dex,"Missing embedded tool digest")
            report["objects"][path.name]=dict(bytes=path.stat().st_size,sha256=sha(path),alignment=loads,needed=deps)
            if path.name==HAL or path.name=="librexruntime.so":
                syms=run(bin_dir/"llvm-nm.exe","-D","--defined-only",path)
                public={s.split()[-1] for s in syms.splitlines() if s.strip()}
                if path.name==HAL:check(public=={"HMI"},"Driver must be a HAL only")
                else:
                    for fn in ["native_frames","generated_frames","lsfg_repair","lsfg_advanced","lsfg_status","lsfg_wanted","radar_read"]:
                        check("rex_thor_"+fn in public,"Missing runtime export "+fn)
        if receipt:
            verify_set(apk,receipt)
            report["build_recipe"]=json.loads(receipt.read_text(encoding="utf-8"))["recipe"]
    return report

if __name__=="__main__":
    parser=argparse.ArgumentParser()
    parser.add_argument("apk",type=Path)
    parser.add_argument("--previous",type=Path)
    parser.add_argument("--receipt",type=Path)
    parser.add_argument("--report",type=Path)
    args=parser.parse_args()
    result=inspect(args.apk,args.previous,args.receipt)
    if args.report:args.report.write_text(json.dumps(result,indent=2,sort_keys=True)+"\n",encoding="utf8")
    print("PASS",result["apk_sha256"],len(result["objects"]),"ARM64 ELFs",len(result["entries"]),"APK payload entries")
