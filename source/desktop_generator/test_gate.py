"""Verify exact runtime selection in independent Windows processes. No title inputs."""
import sys,tempfile
sys.dont_write_bytecode=True
from build_generator import *
def test(sdk,tc,xwin):
    raw=(sdk/'src/codegen/function_graph.cpp').read_text(encoding='utf-8')
    first=raw.index('bool FunctionGraph::UseIndexes()')
    method=raw[first:raw.index('\n}',first)+2]
    code='#include <cstdlib>\nstruct FunctionGraph { static bool UseIndexes(); };\n'+method+'''
int main(int argc,char** argv) {
  if(argc!=2)return 3;
  bool expected=argv[1][0]=='Y';
  if(FunctionGraph::UseIndexes()!=expected)return 4;
  if(_putenv_s("LC_CG_BASELINE",expected?"1":"0"))return 5;
  return FunctionGraph::UseIndexes()==expected?0:6;
}
'''
    with tempfile.TemporaryDirectory(dir=Path(__file__).parent)as td:
        d=Path(td)
        env=setup(d,sdk,d,tc,xwin)[0]
        (d/'gate.cpp').write_text(code)
        sp.run([tc/'clang-cl.exe','/nologo','/std:c++20','/O2','/MD','/EHsc','gate.cpp','/Fegate.exe'],cwd=d,env=env,check=True)
        for value in (None,'0','1','yes','01','11','1 '):
            env.pop('LC_CG_BASELINE',None)
            if value is not None:env['LC_CG_BASELINE']=value
            sp.run([d/'gate.exe','N'if value=='1'else 'Y'],cwd=d,env=env,check=True)
    print('PASS 7 isolated runtime selections, frozen after first call')
if __name__=='__main__':
    cli=argparse.ArgumentParser()
    for name in ('source','llvm','xwin'):cli.add_argument('--'+name,type=Path,required=True)
    args=cli.parse_args()
    test(args.source.resolve()/'gct/rexglue-sdk',args.llvm.resolve(),args.xwin.resolve())
