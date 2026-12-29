"""Obtain the AArch64 dependencies of the pinned Android fork from its submodule commits."""
import hashlib,tarfile,subprocess,sys,json,os,configparser,concurrent.futures,re
from pathlib import Path
import shutil
from pathlib import PurePosixPath
def unpack(archive,folder,rootprefix,skip=()):
    with tarfile.open(archive) as f:
        rows=[q for q in f.getmembers() if not (q.issym() and q.name==rootprefix+'/CLAUDE.md')]
        assert all(row.isfile() or row.isdir() for row in rows)
        assert len(rows)<200000 and sum(row.size for row in rows)<1800*1024*1024
        if not folder.exists():folder.mkdir(parents=True)
        assert not any(folder.iterdir())
        out=folder.resolve()
        for row in rows:
            d=PurePosixPath(row.name)
            assert not d.is_absolute() and d.parts[0]==rootprefix and '..' not in d.parts and not any(c in row.name for c in '\\:')
            rel=Path(*d.parts[1:])
            if any(rel.as_posix().startswith(p)for p in skip):continue
            target=folder/rel
            assert target.resolve().is_relative_to(out)
            if row.isdir():target.mkdir(parents=True,exist_ok=True);continue
            target.parent.mkdir(exist_ok=True,parents=True)
            with f.extractfile(row) as src, target.open('xb') as dst:shutil.copyfileobj(src,dst)
def gitblob(path):
    data=path.read_bytes()
    return hashlib.sha1(b"blob "+str(len(data)).encode()+b'\0'+data).hexdigest()

if __name__=='__main__':
    ROOT=Path(__file__).resolve().parents[1]
    os.chdir(ROOT)
    sdk=Path('sdk')
    pins=json.loads(Path('tools/downloads.json').read_bytes())
    cfg=configparser.RawConfigParser()
    cfg.read(sdk/'.gitmodules')
    repos={s['path']:s['url'] for s in map(cfg.__getitem__,cfg.sections())}
    lock=json.loads(Path('tools/submodules.json').read_bytes())
    def get(item):
        k,ref=item
        repo=repos[k].removesuffix('.git').removeprefix('https://github.com/')
        assert re.fullmatch(r'[a-zA-Z0-9_.-]+/[a-zA-Z0-9_.-]+',repo) and re.fullmatch('[a-f0-9]{40}',ref)
        name=Path(k).name
        p=Path('upstream')/(name+'-'+ref[:9]+'.tar.gz')
        meta=p.with_suffix('.json')
        if p.is_file() and meta.is_file():
            expected=json.loads(meta.read_bytes())
            assert expected['ref']==ref and expected['repo']==repo
            assert expected['sha256']==pins[p.name]==hashlib.sha256(p.read_bytes()).hexdigest()
            if (sdk/k).is_dir() and any((sdk/k).iterdir()):return
        if not p.exists():
            url=f'https://codeload.github.com/{repo}/tar.gz/{ref}'
            part=p.with_suffix('.download')
            subprocess.run(['curl.exe','--fail','--max-time','180','--retry','3','--silent','--show-error','-L',url,'-o',part],check=True)
            part.rename(p)
        assert pins[p.name]==hashlib.sha256(p.read_bytes()).hexdigest()
        with tarfile.open(p)as t:
            root=t.getmembers()[0].name
            bad=[i.name for i in t.getmembers() if not (i.isdir() or i.isfile() or (i.issym() and i.name==root+'/CLAUDE.md'))]
            assert root.endswith('-'+ref),root
            if bad:
                raise ValueError(('Review nonfile contents',k,len(bad),bad[:4]))
        d=dict(repo=repo,ref=ref,sha256=hashlib.sha256(p.read_bytes()).hexdigest())
        unpack(p,sdk/k,root)
        meta.write_text(json.dumps(d,indent=2)+'\n')
        print(name,d['sha256'][:10],p.stat().st_size,flush=True)
    with concurrent.futures.ThreadPoolExecutor(max_workers=3) as pool:
        jobs=[pool.submit(get,it) for it in lock.items()]
    for job in jobs:job.result()
