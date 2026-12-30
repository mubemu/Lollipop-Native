"""Assemble the offline tools for the signed Android installer."""
import hashlib
import importlib.util
import io
import json
from pathlib import Path
import re
import sys
import zipfile

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
DATA = 'assets/ondevice/'
BIN = 'lib/arm64-v8a/'
ZIPS = ('generator.zip', 'compiler.zip', 'link.zip')
REVISION = 'android-native-v1'
JAVA = [HERE / sub / 'io/candy/fableport' for sub in ('java','generator/java','link/src')]


def java_sources():
    return [p for folder in JAVA for p in sorted(folder.glob('*.java'))]


def load(part):
    name = '_mobile_' + part.replace('/', '_')
    spec = importlib.util.spec_from_file_location(name, HERE / (part + '.py'))
    mod = importlib.util.module_from_spec(spec)
    sys.modules[name] = mod
    spec.loader.exec_module(mod)
    return mod


def check(ok, message):
    if not ok:
        raise ValueError(message)


def sha(data):
    return hashlib.sha256(data).hexdigest()


def inspect_zip(data):
    with zipfile.ZipFile(io.BytesIO(data)) as z:
        names = z.namelist()
        check(0 < len(names) <= 12000 and len(set(names)) == len(names), 'Unexpected build archive')
        check(sum(i.file_size for i in z.infolist()) <= 192 * 1024**2, 'Oversized kit')
        for name in names:
            check('\\' not in name and ':' not in name and len(name)<512 and
                  not any(part in ('', '.', '..') for part in name.split('/')), 'Unsafe tool path')
            check(not name.lower().endswith(('.xex','.iso','.xxx','.bik','.apk','.jks','.pem','.sav',
                      '.keystore','.pass','.p12','lossless.dll','liblollipop.so','liblollipop_codegen.a'))
                  and not re.search(r'lollipop_(?:recomp|funcs)\.',name), 'Private data inside build kit')
        check(z.testzip() is None, 'Damaged tool archive')


def assemble(ndk):
    assets = {}
    for part in ('toolchain/pack', 'generator/pack', 'link/prepare'):
        built = load(part).build(ndk)
        check(not set(built).intersection(assets), 'Competing asset names')
        assets.update(built)
    return assets


def profile(assets, libs):
    info = json.loads(assets[DATA+'compiler.json'])
    check(info['schema']==1 and info['abi']=='arm64-v8a' and info['api']==31, 'Compiler target')
    check(sha(assets[DATA+'compiler.zip'])==info['zip_sha256'] and
          sha(assets[BIN+'libllvm.so'])==info['compiler_sha256'], 'Compiler identity')
    for name in ZIPS:
        inspect_zip(assets[DATA+name])
    for k,v in assets.items():
        check(v and (k.startswith(DATA) or k.startswith(BIN)) and '/' not in k.split('/',2)[2],
              'Unexpected toolchain input '+k)
        if k.startswith(BIN):
            check(k.endswith('.so') and v[:7]==b'\x7fELF\x02\x01\x01' and
                  v[16:20]==b'\x03\x00\xb7\x00','Expected an AArch64 ELF')
    specs={key.rsplit('/',1)[1]:sha(data) for key,data in sorted(assets.items())
           if key.startswith(BIN) or key.endswith('.zip')}
    check(len(specs)==sum(k.startswith(BIN) or k.endswith('.zip') for k in assets),'Duplicate tool name')
    version = dict(revision=REVISION,files=specs,flags=info['cflags'],pch=info['pchflags'],
                   libraries={name:r['sha256'] for name,r in sorted(libs.items())},
                   sources={x.name:sha(x.read_text(encoding='utf8').encode('utf8')) for x in java_sources()})
    recipe = sha(json.dumps(version,sort_keys=True,separators=(',',':')).encode())
    def array(name,args):
        return '    static final String[] '+name+'={'+','.join(json.dumps(x) for x in args)+'};\n'
    source = ('package io.candy.fableport;\nfinal class MobileProfile {\n' +
              array('FILES',specs)+array('HASHES',specs.values())+
              array('FLAGS',info['cflags'])+array('PCH_FLAGS',info['pchflags'])+'}\n')
    return recipe,source
