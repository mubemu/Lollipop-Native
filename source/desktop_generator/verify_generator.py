"""Verify a local selective build. Use a trusted source checkout, archive and toolchain."""
import sys
sys.dont_write_bytecode=True
from build_generator import *
def inspect(reader,p,mode):
    return sp.check_output([reader,mode,p],text=True,errors='replace')
def imports(reader,p):
    names={}
    for entry in inspect(reader,p,'--coff-imports').split('Import {')[1:]:
        name=re.search(r'Name: ([^\n]+)',entry)[1]
        if name.lower().startswith('rex'):names[name]=set(re.findall(r'Symbol: (\S+)',entry))
    return names
def verify(d,reader,archive,source):
    d=d.resolve()
    record=json.loads((d/'build.json').read_text())
    root=d/'bin';binary=root/'rexglue.exe'
    require(sha(archive)==PIN,'Archive mismatch')
    require(sha(Path(__file__).with_name('build_generator.py'))==record['recipe_sha256'],'Recipe changed')
    for key,digest in record['sources'].items():
        require(Path(key).as_posix()==key and not Path(key).is_absolute() and '..' not in Path(key).parts,'Invalid source path')
        require(sha(source/'gct/rexglue-sdk'/key)==sha(d/'sdk'/key)==digest,'Input mismatch '+key)
    require(sha(binary)==record['bin']['rexglue.exe'],'Executable changed')
    official=d/'official/bin/rexglue.exe'
    require(sha(official)==CLI,'Official reference mismatch')
    with zipfile.ZipFile(archive)as z:
        prefix=next(n for n in z.namelist()if n.endswith('/bin/rexglue.exe'))[:-len('rexglue.exe')]
        expected={p[len(prefix):]:hashlib.sha256(z.read(p)).hexdigest() for p in z.namelist()
                  if p.startswith(prefix)and p.endswith('.dll')and p[:-4]+'rd.dll'in z.namelist()}
    require(len(expected)==20,'Unexpected release inventory')
    require({p.name for p in root.iterdir() if p.name!='logs'}==set(expected)|{'rexglue.exe'},'Unexpected bin contents')
    for name,value in expected.items():
        require(sha(root/name)==value,'DLL mismatch '+name)
        require('FunctionGraph'not in inspect(reader,root/name,'--coff-exports'),'Unexpected DLL graph exports')
    observed=imports(reader,binary)
    require(observed==imports(reader,official)and sum(map(len,observed.values()))==92,'Unexpected SDK imports')
    for lib,symbols in observed.items():
        exported=set(re.findall(r'Name: (\S+)',inspect(reader,root/lib,'--coff-exports')))
        require(not symbols-exported,'Missing export '+lib)
    mapping=(d/'cli.map').read_text(errors='replace')
    for k in ('UseIndexes','NotifyFunctionAdded','AddUnresolvedJumpToFunction','AddFunction'):
        require(any(k+'@FunctionGraph@'in l and 'function_graph.cpp.obj' in l for l in mapping.splitlines()),'Missing '+k)
    for obj in ('phase_gapfill.cpp.obj','phase_discover.cpp.obj'):
        require(obj in mapping,'Missing '+obj)
    data=binary.read_bytes()
    require(b'LC_CG_BASELINE\0'in data,'Missing mode')
    ref=official.read_bytes()
    for p in (d/'sdk/resources/templates').rglob('*.inja'):
        body=p.read_bytes().replace(b'\r\n',b'\n')
        require(body and body in ref and body in data,'Template mismatch')
    env=dict(os.environ,TEMP=str(d),TMP=str(d),TMPDIR=str(d),APPDATA=str(d),LOCALAPPDATA=str(d),USERPROFILE=str(d),PATH=str(root)+';'+os.environ['SystemRoot']+'\\System32')
    env.pop('LC_CG_BASELINE',None)
    for mode in (None,'1'):
        if mode:env['LC_CG_BASELINE']=mode
        for args,word in [(['--version'],'0.11.0'),(['codegen','--help'],'codegen')]:
            r=sp.run([binary,*args],cwd=d,env=env,capture_output=True,timeout=20)
            require(not r.returncode and word.encode()in r.stdout+r.stderr,'Smoke failed')
    print('PASS sources, DLLs, imports, templates, map, gate, CLI smoke',sha(binary))
if __name__=='__main__':
    parser=argparse.ArgumentParser()
    for name in ('out','readobj','archive','source'):parser.add_argument('--'+name,type=Path,required=True)
    a=parser.parse_args()
    verify(a.out,a.readobj.resolve(),a.archive,a.source)
