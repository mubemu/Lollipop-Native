"""Recreate the patched runtime from immutable upstream revisions and local diffs."""
import hashlib,json,os,subprocess,sys
from pathlib import Path
from submodules import unpack,gitblob

ROOT=Path(__file__).resolve().parents[1]
BASE="cc5f03dd0488720a0f277412d7c36b63964d5b18"
FABLE="c10d5f4bb466e25b90b4f957496bf2c35a1eeebe"
PINS=json.loads((ROOT/"tools/downloads.json").read_bytes())

def require(ok,message):
    if not ok: raise RuntimeError(message)

def source(name,url):
    f=ROOT/"upstream"/name
    if not f.is_file():
        part=f.with_suffix(".download")
        require(not part.exists(),f"Unfinished download {part}")
        subprocess.run(["curl.exe","--fail","--max-time","240","--retry","3","--silent",
                        "--show-error","--location",url,"-o",part],check=True)
        require(hashlib.sha256(part.read_bytes()).hexdigest()==PINS[name],f"Download mismatch for {name}")
        part.rename(f)
    require(hashlib.sha256(f.read_bytes()).hexdigest()==PINS[name],f"Source mismatch for {name}")
    return f

def main():
    if not __debug__:raise ValueError("Run with verification enabled")
    os.chdir(ROOT)
    (ROOT/"upstream").mkdir(exist_ok=True)
    (ROOT/"private").mkdir(exist_ok=True)
    (ROOT/"build").mkdir(exist_ok=True)
    sdk=ROOT/"sdk"
    require(not sdk.exists() or not any(sdk.iterdir()),"Use a fresh, empty sdk directory")
    base=source("himdo-cc5f03dd.tar.gz","https://codeload.github.com/himdo/rexglue-sdk/tar.gz/"+BASE)
    android=source("rexglue-sdk-android.patch","https://raw.githubusercontent.com/hardsilinder/FableDroid/"+FABLE+"/thirdparty/rexglue-sdk-android.patch")
    require(gitblob(android)=="c41aac57f4a0b9df2c6cc58d3598138943fb60ef","Patch does not match the GitHub object")
    unpack(base,sdk,"rexglue-sdk-"+BASE,("tools/binutils/",))
    # Outside the top-level Git worktree, keep --directory relative to this module.
    apply_env=dict(os.environ,GIT_CEILING_DIRECTORIES=str(ROOT.parent))
    for p,opts in [(android,["--whitespace=nowarn"]),
                   (ROOT/"runtime/system-vulkan.patch",[]),(ROOT/"runtime/thor.patch",[])]:
        # Check before applying the SDK and app-specific deltas.
        subprocess.run(["git","-c","core.autocrlf=false","apply","--directory=sdk","--check",*opts,p],env=apply_env,check=True)
        subprocess.run(["git","-c","core.autocrlf=false","apply","--directory=sdk",*opts,p],env=apply_env,check=True)
    require((sdk/"include/rex/graphics/vulkan/thor_pipe_store.h").is_file(),"SDK patch was skipped")
    subprocess.run([sys.executable,"-B","tools/submodules.py"],check=True)
    require((sdk/"thirdparty/libadrenotools/src/driver.cpp").is_file(),"Missing Android loader sources")
    print("Ready to configure",BASE,FABLE)

if __name__=="__main__":main()
