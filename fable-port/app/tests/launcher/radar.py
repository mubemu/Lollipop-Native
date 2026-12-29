"""Native Android bitmap tests for RadarView with a synthetic model."""
import argparse
import hashlib
from pathlib import Path
import os
import re
import shutil
import struct
import subprocess
import tempfile
import zipfile
HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[2]
SRC=ROOT/"app/src/io/candy/fableport"
LIBS=Path(os.getenv("ROBOLECTRIC_LIBS",ROOT.parent/"source/qa-java/libs")).resolve()
def check(value,message):
    if not value: raise ValueError(message)

DEST=ROOT/"private/ui-companion"
SIZES=((1240,1080),(1080,1240),(720,720),(960,720))

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--java",type=Path,default=os.environ["JAVA_HOME"])
    p.add_argument("--label",default="current")
    p.add_argument("--presentation",action="store_true",help="Also exercise a synthetic display, lower shortcuts and the frame menu")
    a=p.parse_args()
    check(re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_-]{0,40}",a.label),"Use a simple output label")
    out=DEST/a.label
    check(out.resolve().parent==DEST.resolve(),"Unexpected output directory")
    out.mkdir(parents=True,exist_ok=True)
    java=a.java.resolve()/"bin"
    with tempfile.TemporaryDirectory(prefix="fixture-",dir=out)as work:
        d=Path(work)
        classes=d/"classes";classes.mkdir()
        shots=d/"shots";shots.mkdir()
        # API 35 AssetManager expects an archive, even for asset-only inputs.
        fonts=d/"fonts.zip"
        with zipfile.ZipFile(fonts,"w") as assets:
            for font in ("BarlowCondensed-ExtraBold.ttf","Barlow-SemiBold.ttf","BarlowCondensed-BlackItalic.ttf"):
                assets.write(ROOT/"app/assets/type"/font,"assets/type/"+font)
        # Only plain UI classes are on the fixture classpath. Exclude both
        # activities, SDL, game code, external drivers and all native bridges.
        names=("Brand.java","AtomicRecord.java","PlayerOptions.java","RadarModel.java","RadarView.java",
               "ThorScreen.java","FramePanel.java")
        log=[]
        for name in names:
            shutil.copyfile(SRC/name,d/name)
            digest=hashlib.sha256((d/name).read_bytes()).hexdigest()
            log.append(name+" "+digest)
            print(log[-1],flush=True)
        def run(cmd):
            child=subprocess.run(cmd,cwd=d,timeout=105,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,
                text=True,encoding="utf8",errors="replace",
                creationflags=getattr(subprocess,"BELOW_NORMAL_PRIORITY_CLASS",0)|
                              getattr(subprocess,"CREATE_NO_WINDOW",0))
            print(child.stdout.strip(),flush=True)
            log.append(child.stdout)
            if child.returncode:
                failed=out/"failed"
                failed.mkdir(exist_ok=True)
                for image in shots.glob("*.png"):shutil.copyfile(image,failed/image.name)
                (failed/"failure.txt").write_text("\n".join(log)+"\n",encoding="utf8")
                raise RuntimeError("Radar test failed. See "+str(failed/"failure.txt"))
            return child.stdout
        cp=os.pathsep.join((str(classes),str(LIBS/"*")))
        tests=["RadarHarness"]+(["RadarPresentationHarness","FramePanelHarness"] if a.presentation else [])
        run([java/"javac.exe","-J-XX:ActiveProcessorCount=2","-encoding","UTF-8","--release","11",
             "-d",classes,"-classpath",cp,"-sourcepath",d,*(d/name for name in names),
             *(HERE/(name+".java")for name in tests)])
        result=run([java/"java.exe","-XX:ActiveProcessorCount=2","-Xmx1250m","-Djava.awt.headless=true",
                    "-Dfile.encoding=UTF-8","-Drobolectric.usePreinstrumentedJars=false","-Drobolectric.offline=true",
                    "-Drobolectric.createActivityContexts=true","-Dfixture.assets="+str(fonts),
                    "-Drobolectric.dependency.dir="+str(LIBS),"-Djava.io.tmpdir="+str(d),
                    "-Dfixture.out="+str(shots),"-Dfixture.frame=",
                    "-Dfixture.damaged=",
                    "-Dfixture.meter=",
                    "-classpath",cp,"org.junit.runner.JUnitCore",*("io.candy.fableport."+name for name in tests)])
        check(re.search(r"OK \(\d+ tests?\)",result),"Missing JUnit completion")
        states=["waiting","active","paired","cluster","no-fps","center"]
        images=[]
        for w,h in SIZES:
            for state in states:
                image=shots/f"{state}-{w}x{h}.png"
                data=image.read_bytes()
                check(data[:8]==b"\x89PNG\r\n\x1a\n" and struct.unpack(">II",data[16:24])==(w,h),
                      "Wrong raster size in "+image.name)
                images.append(image)
                log.append(image.name+" SHA256 "+hashlib.sha256(data).hexdigest())
        menu=[("scene-"+name,1240,1080) for name in ("startup","menu","preparing","paused","settings","exit")]
        if a.presentation:
            menu.extend((k,w,w*9//16) for w in (960,1280,1920) for k in ("panel","panel-native","panel-motion"))
            menu.extend((("panel-missing",1280,720),("panel-fallback",1280,720),
                         ("panel-no-fps",1280,720),("panel-compact",1280,720)))
        for state,w,h in menu:
            image=shots/f"{state}-{w}x{h}.png"
            data=image.read_bytes()
            check(data[:8]==b"\x89PNG\r\n\x1a\n" and struct.unpack(">II",data[16:24])==(w,h),
                  "Wrong UI image size in "+image.name)
            images.append(image)
            log.append(image.name+" SHA256 "+hashlib.sha256(data).hexdigest())
        for image in images:shutil.copyfile(image,out/image.name)
        (out/"receipt.txt").write_text("\n".join(log)+"\n",encoding="utf8")
        print("Verified",len(images),"private screen captures under",out,flush=True)

if __name__=="__main__":main()
