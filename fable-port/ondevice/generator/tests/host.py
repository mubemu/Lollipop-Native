"""Check a pre-existing private generator output using Java 11. No game or driver is executed."""
from pathlib import Path
import argparse
import os
import subprocess
import sys
import tempfile

SOURCE = Path(__file__).resolve().parents[1]
sys.path.insert(0,str(SOURCE))
import pack


def test(raw):
    output = pack.PORT / "private/ondevice/generator"
    output.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(dir=output) as test:
        root=Path(test)
        kit=root/'kit'
        inputs=kit/'generator'
        inputs.mkdir(parents=True)
        for name,data in pack.templates().items():
            (inputs/name).write_bytes(data)
        jdk=Path(os.environ["JAVA_HOME"])/"bin"
        subprocess.run([jdk/'javac', '-encoding','UTF-8','--release','11','-d',root/'classes',
                        SOURCE/'java/io/candy/fableport/MobileGenerator.java',
                        SOURCE/'tests/GeneratorHost.java'],check=True)
        subprocess.run([jdk/'java','-Xmx96m','-XX:ActiveProcessorCount=2','-cp',root/'classes',
                        'io.candy.fableport.GeneratorHost',raw,kit,root/'work'],check=True)


if __name__=='__main__':
    cli=argparse.ArgumentParser(description=__doc__)
    cli.add_argument('raw_default',type=Path)
    test(cli.parse_args().raw_default)
