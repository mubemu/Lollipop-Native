"""Materialize only the pinned open-source LSFG adapter dependencies."""

import argparse
import hashlib
from pathlib import Path
import subprocess
from tempfile import TemporaryDirectory

HERE = Path(__file__).resolve().parent
OUT = HERE.parents[1] / "private/lsfg/pinned"
REMOTE = "https://github.com/Deemo385/PPSSPP-LSFG-Android.git"
REV = "b2c37b9e4381c4b03049cd98878bd8bbaaa9fada"
DIGEST = "b08939e3a6174964d19b4b8ed77b52bf0e0cac82b897263362a670d573f63ae1"


def inputs():
    data = (HERE / "sources.sha256").read_bytes().replace(b"\r\n", b"\n")
    if hashlib.sha256(data).hexdigest() != DIGEST:
        raise SystemExit("The public source manifest differs from the reviewed version")
    return {name: sha for sha, name in
            (line.split(" ", 1) for line in data.decode().splitlines())}


def verify(root, files):
    if root.is_symlink() or not root.is_dir():
        raise SystemExit(f"Missing or indirect dependency directory: {root}")
    found = set()
    for file in root.rglob("*"):
        if file.is_symlink():
            raise SystemExit(f"Unexpected symbolic link: {file}")
        if not file.is_dir():
            name = file.relative_to(root).as_posix()
            if (name not in files or not file.is_file() or
                    hashlib.sha256(file.read_bytes()).hexdigest() != files[name]):
                raise SystemExit(f"Unexpected or changed source: {name}")
            found.add(name)
    if found != set(files):
        raise SystemExit("Incomplete source directory. Move it aside and prepare again.")


def fetch(repo):
    # A sparse checkout prefetches the selected blobs together. The exported
    # data below comes from the Git objects, so checkout line endings are inert.
    def git(*args):
        subprocess.run(["git", "-C", repo, *args], check=True)

    repo.mkdir()
    git("init", "-q")
    git("config", "core.longpaths", "true")
    git("remote", "add", "origin", REMOTE)
    git("config", "remote.origin.promisor", "true")
    git("config", "remote.origin.partialclonefilter", "blob:none")
    git("fetch", "--depth=1", "--no-tags", "--filter=blob:none", "origin", REV)
    git("sparse-checkout", "set", "--no-cone", "/ext/lsfg-vk/",
        "/Common/GPU/Vulkan/lsfg/lsfg_bridge.cpp", "/Common/GPU/Vulkan/lsfg/lsfg_bridge.h")
    git("checkout", "--detach", REV)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--repo", type=Path, help="read objects from an existing local upstream clone")
    mode.add_argument("--check", action="store_true", help="verify prepared inputs without fetching")
    args = parser.parse_args()
    files = inputs()
    if args.check or OUT.exists() or OUT.is_symlink():
        verify(OUT, files)
    else:
        OUT.parent.mkdir(parents=True, exist_ok=True)
        with TemporaryDirectory(dir=OUT.parent) as temp:
            repo = args.repo
            if repo is None:
                repo = Path(temp) / "upstream"
                fetch(repo)
            temp_root = Path(temp) / "sources"
            for name, checksum in files.items():
                # cat-file addresses an object directly. Git show may try to
                # stat "REV:path" as a filename in a long Windows checkout.
                data = subprocess.check_output(
                    ["git", "-C", repo, "cat-file", "blob", REV + ":" + name])
                if hashlib.sha256(data).hexdigest() != checksum:
                    raise SystemExit(f"Unexpected public source: {name}")
                target = temp_root / name
                target.parent.mkdir(parents=True, exist_ok=True)
                target.write_bytes(data)
            verify(temp_root, files)
            temp_root.rename(OUT)
    print(f"Verified {len(files)} public sources, manifest {DIGEST}")


if __name__ == "__main__":
    main()
