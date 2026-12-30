"""Host-only importer proofs. A supplied image is never extracted or modified."""
import argparse
import hashlib
import os
from pathlib import Path
import struct
import subprocess
import tempfile

HERE=Path(__file__).resolve().parent
APP=HERE.parent/"app/src/io/candy/fableport"
SRC=HERE/"src/io/candy/fableport"
MB=1024*1024


def run(*cmd):
    subprocess.run(cmd,check=True,timeout=60,creationflags=getattr(subprocess,"BELOW_NORMAL_PRIORITY_CLASS",0))


def sha(data):
    return hashlib.sha256(data).hexdigest()


def replace(text,before,after):
    if text.count(before)!=1:raise ValueError("Unexpected test anchor "+before)
    return text.replace(before,after)


def fixture(root):
    data=bytearray(12*MB)
    magic=b"MICROSOFT*XBOX*MEDIA"
    data[65536:65536+20]=magic
    data[65536+2048-20:65536+2048]=magic
    struct.pack_into("<II",data,65536+20,40,256)
    index={}
    def directory(sector,parent,rows):
        for i,(name,where,size,folder) in enumerate(rows):
            at=sector*2048+32*i
            raw=name.encode("ascii")
            assert len(raw)<=18
            nxt=(i+1)*8 if i+1<len(rows) else 0
            struct.pack_into("<HHIIBB",data,at,0,nxt,where,size,16 if folder else 0,len(raw))
            data[at+14:at+14+len(raw)]=raw
            target=parent+name
            if name!="unused.bin":
                index[target]=f"{'D' if folder else 'F'} {where*2048} {size} {target}\n"
    directory(40,"",[("default.xex",50,262144,False),("AshGame",41,256,True),
                     ("Engine",42,128,True),("unused.bin",5550,1024,False)])
    directory(41,"AshGame/",[("Movies",43,128,True),("Sample.bin",5000,131072,False)])
    directory(42,"Engine/",[("Empty",0,0,True)])
    directory(43,"AshGame/Movies/",[("logo.bin",220,9*MB+511,False)])
    for index_id,(sector,length) in enumerate(((50,262144),(5000,131072),(220,9*MB+511),(5550,1024))):
        data[sector*2048:sector*2048+length]=bytes([31+index_id])*length
    payload=262144+131072+9*MB+511
    manifest="".join(index[k] for k in sorted(index)).encode("ascii")
    (root/"synthetic.bin").write_bytes(data)
    files=[SRC/"IsoImport.java"]
    patches={"Disc.java":{"20561920":"262144",
        "a687f47d537b011600146c665e59f5d2b4d4243284799d84fee7da45cdd2df26":sha(bytes([31])*262144)},
        "IsoIndex.java":{"8738846720L":str(len(data))+"L","5370196338L":str(payload)+"L",
        "FILE_COUNT=1456,FOLDER_COUNT=6":"FILE_COUNT=3,FOLDER_COUNT=4",
        "b4b39feeed07d709405ab26765e90ac7104689859ff2f1be136c28b2a7397eb7":sha(data),
        "47f621f2135a1dc1e024e18eb3829d8b46ae4d9d3dfaf32288bd4cbef93cf2a9":sha(manifest)}}
    for name,changes in patches.items():
        text=(SRC/name).read_text(encoding="utf8")
        for prior,new in changes.items():text=replace(text,prior,new)
        path=root/name
        path.write_text(text,encoding="utf8")
        files.append(path)
    return files


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--java",type=Path,required=True)
    parser.add_argument("--sdk",type=Path,required=True)
    parser.add_argument("--metadata",type=Path,help="Optional supported local ISO. Read metadata and check XEX only.")
    args=parser.parse_args()
    javac=args.java/"bin/javac.exe"
    java=args.java/"bin/java.exe"
    with tempfile.TemporaryDirectory(prefix="fable-import-fixture-") as tmp:
        d=Path(tmp)
        for name in ("fixtures","production","android"):(d/name).mkdir()
        def compile_java(target,*files):
            run(javac,"-J-XX:ActiveProcessorCount=2","-encoding","UTF-8","--release","11","-d",d/target,*files)
        def test(target,main,*params):
            run(java,"-Xmx96m","-XX:ActiveProcessorCount=2","-cp",d/target,"io.candy.fableport."+main,*params)
        compile_java("fixtures",*fixture(d),HERE/"tests/IsoImportTest.java")
        test("fixtures","IsoImportTest",d)
        if args.metadata:
            compile_java("production",SRC/"Disc.java",SRC/"IsoIndex.java",HERE/"tests/Inspect.java")
            test("production","Inspect",args.metadata.resolve())
        identity=d/"BuildInfo.java"
        identity.write_text('package io.candy.fableport; final class BuildInfo {\n'
            ' static final String TITLE_SHA="'+'1'*64+'", XEX_SHA=Disc.DIGEST, CACHE_KEY=TITLE_SHA, VOLUME="", RECIPE=TITLE_SHA;\n'
            ' static final long TITLE_LENGTH=1024L, XEX_LENGTH=Disc.EXE_LEN;\n}\n',encoding="ascii")
        compile_java("android","-classpath",args.sdk/"platforms/android-35/android.jar",identity,
                     APP/"Card.java",APP/"SessionFiles.java",APP/"AtomicRecord.java",APP/"BuildReceipt.java",*sorted(SRC.glob("*.java")))
        print("PASS unchanged production importer and read-only Android document picker, API 35 compile")


if __name__=="__main__":main()
