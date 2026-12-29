"""Offline Windows Release generator. Standard library, Python 3.11+."""
from pathlib import Path
import argparse,os,sys,re,hashlib,shutil,subprocess as sp,zipfile,concurrent.futures,json
PIN='11ab67a3b8d7abaef501e77ea6c0e7dd588efe207540b46f7a302a03827a6611'
CLI='2ee0693fb799119324df0ec0eefb8bd6e285495ec290db8981d695940bbe9f7c'
def require(ok,msg):
    if not ok:raise ValueError(msg)
def sha(p):
    with p.open('rb')as f:return hashlib.file_digest(f,'sha256').hexdigest()
def single(p):
    paths=list(p.iterdir())
    require(len(paths)==1,'Supply a single SDK version under '+str(p))
    return paths[0]
def extract(archive,d):
    require(sha(archive)==PIN,'Windows archive mismatch')
    with zipfile.ZipFile(archive)as z:
        prefix=next(p for p in z.namelist() if p.endswith('/bin/rexglue.exe'))[:-len('bin/rexglue.exe')]
        for info in z.infolist():
            if info.is_dir() or not info.filename.startswith(prefix):continue
            key=info.filename[len(prefix):]
            if not key.startswith(('include/','lib/','bin/')) or key.endswith('.pdb'):continue
            path=d/key
            require(path.resolve().is_relative_to(d),'Unsafe archive entry')
            path.parent.mkdir(parents=True,exist_ok=True)
            with z.open(info)as a,path.open('xb')as b:shutil.copyfileobj(a,b)
    require(sha(d/'bin/rexglue.exe')==CLI,'Unexpected official CLI')
def embed(root,d):
    header=['#pragma once','#include <string_view>','#include <unordered_map>','#include <string>','namespace rex::codegen::embedded {']
    entries=[]
    for p in sorted(root.rglob('*.inja'),key=lambda x:x.as_posix()):
        key=p.relative_to(root).as_posix()[:-5]
        name='k'+''.join(x.upper()if x in ('dll','pch','ppc','toml') else {'cmake':'CMake','cmakelists':'CMakeLists'}.get(x,x[:1].upper()+x[1:])for x in re.split('[/_-]+',key))
        raw=p.read_text(encoding='utf-8')
        require(')__TMPL__"' not in raw,'Unexpected template delimiter')
        header.append(f'inline constexpr std::string_view {name} = R"__TMPL__({raw})__TMPL__";')
        entries.append(f'    {{"{key}", embedded::{name}}},')
    require(len(entries)==20,'Unexpected template count')
    header.extend(['}','namespace rex::codegen {','inline const std::unordered_map<std::string, std::string_view>& EmbeddedTemplates() {','  static const std::unordered_map<std::string, std::string_view> kTemplates = {',*entries,'};return kTemplates;}}'])
    (d/'embedded_templates.h').write_bytes(('\n'.join(header)+'\n').encode())
def setup(d,sdk,win,tc,xwin):
    vc=single(xwin/'VC/Tools/MSVC')
    inc=single(xwin/'Windows Kits/10/Include')
    lib=single(xwin/'Windows Kits/10/Lib')
    env=dict(os.environ,TMP=str(d),TEMP=str(d),TMPDIR=str(d))
    for k in ('CL','_CL_','LINK','_LINK_','CPATH','CPLUS_INCLUDE_PATH','C_INCLUDE_PATH','LIBPATH','LC_CG_BASELINE'):env.pop(k,None)
    env['INCLUDE']=';'.join(map(str,[vc/'include',*[inc/p for p in ('ucrt','shared','um','winrt','cppwinrt')]]))
    env['LIB']=';'.join(map(str,[vc/'lib/x64',lib/'um/x64',lib/'ucrt/x64']))
    env['PATH']=str(tc)+';'+os.environ['SystemRoot']+'\\System32'
    paths=[sdk/'src',sdk/'src/codegen',d,win/'include',*[sdk/'thirdparty'/p for p in ('disasm','cli11/include','tomlplusplus/include','inja/single_include','inja/third_party/include','xxHash')]]
    flags=['/nologo','/std:c++latest','/Zc:__cplusplus','/EHsc','/MD','/DNDEBUG','/DREX_PHYSICAL_OFFSET_IN_CODE=0','/DNOMINMAX','/DWIN32_LEAN_AND_MEAN','/DREXGLUE_BUILD_CONFIG="Release"','/DIMGUI_USER_CONFIG="rex/ui/imgui_config.h"','/utf-8','/w','/O2','/Gy','/Gw','/Brepro','/D_CRT_SECURE_NO_WARNINGS']
    return env,flags+['/I'+str(x)for x in paths],vc.name,inc.name
def build(args):
    d=args.out.resolve()
    src=args.source.resolve()/'gct/rexglue-sdk'
    require(not d.is_relative_to(src.parent.parent),'Use a new output outside the source tree')
    d.mkdir(parents=True)
    win=d/'official'
    extract(args.archive,win)
    sdk=d/'sdk'
    for directory in ('src/codegen','src/rexglue','resources/templates','thirdparty/disasm','thirdparty/cli11/include','thirdparty/tomlplusplus/include','thirdparty/inja/single_include','thirdparty/inja/third_party/include','thirdparty/xxHash'):
        shutil.copytree(src/directory,sdk/directory,ignore=shutil.ignore_patterns('.git','*.obj','*.exe','*.dll','*.pdb','*.lib','*.zip'))
    (sdk/'cmake').mkdir()
    shutil.copyfile(src/'cmake/rexglue_host_alloc_stub.cpp',sdk/'cmake/rexglue_host_alloc_stub.cpp')
    require('LC_CG_BASELINE' in (sdk/'src/codegen/function_graph.cpp').read_text(encoding='utf-8'),'Expected integrated sources')
    embed(sdk/'resources/templates',d)
    tc=args.llvm.resolve()
    env,opts,vc,headers=setup(d,sdk,win,tc,args.xwin.resolve())
    compiler=tc/'clang-cl.exe'
    linker=tc/'lld-link.exe'
    sources=sorted((sdk/'src/codegen').rglob('*.cpp'))+sorted((sdk/'src/rexglue').rglob('*.cpp'))+[sdk/x for x in ('src/codegen/ppc/ppc_dis_access.c','thirdparty/disasm/disasm.c','thirdparty/xxHash/xxhash.c','cmake/rexglue_host_alloc_stub.cpp')]
    require(len(sources)==len(set(x.name for x in sources))==55,'Unexpected source inventory')
    print('Compiling 55 units',flush=True)
    def compile(p):
        obj=d/(p.name+'.obj')
        sp.run([compiler,*opts,'/c',p,'/Fo'+str(obj)],cwd=d,env=env,check=True)
        return obj
    with concurrent.futures.ThreadPoolExecutor(args.jobs)as pool:objects=list(pool.map(compile,sources))
    out=d/'bin'
    out.mkdir()
    sdk_libs='rexapp rexkernel rexppc rexbase rexxenos SDL3 tlsf'.split()
    libs='kernel32 user32 shell32 advapi32 ole32 oleaut32 uuid gdi32 comdlg32 shlwapi ws2_32 winmm version bcrypt dbghelp'.split()
    ldflags=['/threads:'+str(args.jobs),'/brepro','/machine:x64','/subsystem:console','/opt:ref','/opt:icf','/map:cli.map','/include:wWinMain','/include:?NotifyFunctionAdded@FunctionGraph@codegen@rex@@AEAAXPEAVFunctionNode@23@@Z','/out:bin/rexglue.exe']
    sp.run([linker,*ldflags,*objects,*[win/'lib'/(x+'.lib') for x in sdk_libs],*[x+'.lib'for x in libs]],cwd=d,env=env,check=True)
    for dll in (win/'bin').glob('*.dll'):
        if dll.with_name(dll.stem+'rd.dll').exists():shutil.copyfile(dll,out/dll.name)
    def version(p):return sp.check_output([p,'--version'],cwd=d,env=env).decode().splitlines()[0]
    record=dict(archive_sha256=PIN,pinned_exe_sha256=CLI,recipe_sha256=sha(Path(__file__)),compiler=version(compiler),linker=version(linker),
       compiler_sha256=sha(compiler),linker_sha256=sha(linker),msvc=vc,windows_headers=headers,
       compile_flags=[x for x in opts if not x.startswith('/I')],link_flags=ldflags,
       sources={x.relative_to(sdk).as_posix():sha(x)for x in sorted(sdk.rglob('*'))if x.is_file()},
       embedded_sha256=sha(d/'embedded_templates.h'),bin={p.name:sha(p)for p in sorted(out.iterdir())})
    (d/'build.json').write_text(json.dumps(record,indent=2)+'\n')
    print('Linked',record['bin']['rexglue.exe'])
if __name__=='__main__':
    cli=argparse.ArgumentParser()
    for field in ('source','archive','llvm','xwin','out'):cli.add_argument('--'+field,type=Path,required=True)
    cli.add_argument('--jobs',type=int,choices=(1,2),default=2)
    build(cli.parse_args())
