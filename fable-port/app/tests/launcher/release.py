"""Run only the release UI and save data model against synthetic storage in Robolectric."""
import hashlib,os,re,subprocess,sys,tempfile,zipfile
from pathlib import Path
HERE=Path(__file__).resolve().parent
ROOT=HERE.parents[2]
SRC=ROOT/"app/src/io/candy/fableport"
LIBS=Path(os.getenv("ROBOLECTRIC_LIBS",ROOT.parent/"source/qa-java/libs")).resolve()
java=Path(os.environ["JAVA_HOME"])/"bin"
names="Brand AtomicRecord PlayerOptions MenuArt ReleaseMenu LauncherActivity DriverChoice CocoonShortcut SaveTransfer XendroidFolder ThorScreen RadarModel RadarView FramePanel".split()
paths=[SRC/(name+".java") for name in names]+[HERE/"ReleaseFixture.java",HERE/"ReleaseHarness.java"]
label=sys.argv[1] if len(sys.argv)>1 else "preview"
assert re.fullmatch("[A-Za-z0-9_-]{1,32}",label)
out=ROOT/"private/launcher-tests"/label
out.mkdir(parents=True,exist_ok=True)
with tempfile.TemporaryDirectory(dir=out) as test:
    d=Path(test);classes=d/"classes";classes.mkdir()
    fonts=d/"fonts.zip"
    with zipfile.ZipFile(fonts,"w") as z:
        for font in sorted((ROOT/"app/assets/type").glob("*.ttf")):
            z.write(font,"assets/type/"+font.name)
    cp=os.pathsep.join([str(classes),str(LIBS/"*")])
    subprocess.run([java/"javac.exe","-J-XX:ActiveProcessorCount=2","-encoding","UTF-8","--release","11","-d",classes,
                    "-classpath",cp,"-sourcepath",d,*paths],check=True,cwd=d)
    cmd=[java/"java.exe","-XX:ActiveProcessorCount=2","-Xmx1250m","-Djava.awt.headless=true",
         "-Dfile.encoding=UTF-8","-Drobolectric.usePreinstrumentedJars=false","-Drobolectric.offline=true",
         "-Drobolectric.createActivityContexts=true","-Dfixture.assets="+str(fonts),
         "-Drobolectric.dependency.dir="+str(LIBS),"-Djava.io.tmpdir="+str(d),"-Dfixture.out="+str(out),
         "-classpath",cp,"org.junit.runner.JUnitCore","io.candy.fableport.ReleaseHarness"]
    job=subprocess.run(cmd,cwd=d,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,timeout=125)
    log="\n".join(hashlib.sha256(p.read_bytes()).hexdigest()+"  "+p.name for p in paths)+"\n"
    result=job.stdout.decode("utf-8","replace")
    (out/"checks.txt").write_text(log+result,encoding="utf8")
    print(result[:3000]);sys.exit(job.returncode)
