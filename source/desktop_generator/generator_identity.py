"""Strict local pin for a separately reviewed build. No runtime enrollment."""
from pathlib import Path
import hashlib,stat,shutil
if __package__:
    from .generator_pins import INTEGRATED
else:
    from generator_pins import INTEGRATED
def digest(p):
    with p.open('rb')as f:
        h=hashlib.sha256()
        for block in iter(lambda:f.read(1<<20),b''):h.update(block)
        return h.hexdigest()
def regular(p,directory=False):
    s=p.lstat()
    return not (getattr(s,'st_file_attributes',0)&stat.FILE_ATTRIBUTE_REPARSE_POINT) and (
        stat.S_ISDIR(s.st_mode) if directory else stat.S_ISREG(s.st_mode) and s.st_nlink==1)
def verify_integrated(exe):
    # Only allow one reviewed private bin directory with no extra search candidates.
    exe=Path(exe)
    if exe.name!='rexglue.exe' or not regular(exe.parent,True):raise ValueError('Unsafe CLI directory')
    if {p.name for p in exe.parent.iterdir()}!=set(INTEGRATED):raise ValueError('Unexpected CLI directory contents')
    for name,expected in INTEGRATED.items():
        p=exe.parent/name
        if not regular(p) or digest(p)!=expected:raise ValueError('Unverified generator or DLL')
    return exe.resolve(strict=True)

def stage_integrated(exe,clean):
    """Copy only the vetted components into an empty, temporary run directory."""
    exe=verify_integrated(exe)
    clean=Path(clean)
    clean.mkdir()
    for name in INTEGRATED:
        shutil.copyfile(exe.parent/name,clean/name)
    return verify_integrated(clean/'rexglue.exe')
