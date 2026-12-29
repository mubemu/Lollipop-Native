"""Package and sign a verified Android release with the existing local build key."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys
import zipfile

ROOT=Path(__file__).resolve().parents[1]
PRIVATE=ROOT/"private"
KEYDIR=Path(os.getenv("LOLLIPOP_KEYDIR",ROOT.parent/"thor-native/private/owner-signing")).resolve()

def run(*args,env=None):
    subprocess.run([str(a) for a in args],cwd=ROOT,check=True,env=env)

def check(ok, reason):
    if not ok:
        raise ValueError(reason)

def main():
    parser=argparse.ArgumentParser()
    parser.add_argument("label")
    parser.add_argument("version",type=int)
    a=parser.parse_args()
    check(bool(re.fullmatch('f[0-9a-z]{2,10}',a.label)) and 1<=a.version<100000,'bad label or version')
    out=PRIVATE/a.label
    so=ROOT/'bridge/out'/a.label/'liblollipop.so'
    check(not out.exists() and so.is_file() and so.resolve()==so,"check label or title")
    check((PRIVATE/'title'/a.label/'archive.json').is_file(),"missing title build receipt")
    check((ROOT/"bridge/out"/a.label/"bridge.json").is_file(),"missing native link receipt")
    sdk=Path(os.environ["ANDROID_HOME"])
    ndk=Path(os.environ["ANDROID_NDK_ROOT"])
    java=Path(os.environ["JAVA_HOME"])
    tools=sdk/"build-tools/36.0.0"
    store=KEYDIR/"owner.p12"
    passfile=KEYDIR/"local-build.pass"
    check(all(x.is_file() and x.resolve()==x for x in (store,passfile)),"signing identity unavailable")
    run(sys.executable,"-B","tools/libraries.py",a.label)
    run(sys.executable,"-B","app/package.py","--sdk",sdk,"--ndk",ndk,"--java",java,"--title",so,
        "--out",out,"--version-code",a.version)
    aligned=out/"release-aligned.apk"
    signed=out/"LollipopNative.apk"
    sign=[java/"bin/java.exe","-XX:ActiveProcessorCount=2","-jar",tools/"lib/apksigner.jar"]
    env=os.environ.copy()
    env["CANDY_SIGNING_PASS"]=passfile.read_text(encoding="ascii").strip()
    run(*sign,"sign","--ks",store,"--ks-pass","env:CANDY_SIGNING_PASS",
        "--v4-signing-enabled","false","--out",signed,aligned,env=env)
    del env
    run(*sign,"verify","--verbose",signed)
    run(tools/"zipalign.exe","-c","-P","16","4",signed)
    module=out/"SD-card/LollipopNative/arm64/liblollipop.so"
    run(sys.executable,"-B","app/package.py","--verify",signed,out/"sideload.json",module)
    with zipfile.ZipFile(signed) as z:
        check(not any(n.lower().endswith(('.iso','.xex','.xxx','.bik','.p12','.pass','liblollipop.so','.a','.o')) for n in z.namelist()),"unexpected APK content")
        check(z.testzip() is None,"damaged APK")
    details={p.name:dict(bytes=p.stat().st_size,sha256=hashlib.sha256(p.read_bytes()).hexdigest()) for p in (signed,module)}
    (out/"verified.json").write_text(json.dumps(details,indent=2)+"\n",encoding="utf8")
    print(details)
    aligned.unlink()

if __name__=="__main__":
    main()
