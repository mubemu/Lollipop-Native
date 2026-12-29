"""Fail-closed tests on fake files only. Optionally verify the reviewed executable."""
import sys,tempfile,unittest,os,hashlib
sys.dont_write_bytecode=True
from pathlib import Path
from unittest.mock import patch
import generator_identity as check
class Tests(unittest.TestCase):
    def setUp(self):
        temp=tempfile.TemporaryDirectory(dir=Path(__file__).parent)
        self.addCleanup(temp.cleanup)
        self.d=Path(temp.name)
        self.exe=self.d/'rexglue.exe'
        self.dll=self.d/'core.dll'
        self.exe.write_bytes(b'dummy')
        self.dll.write_bytes(b'stub')
        self.mock=patch.object(check,'INTEGRATED',{p.name:check.digest(p)for p in self.d.iterdir()})
        self.mock.start()
        self.addCleanup(self.mock.stop)
        self.assertEqual(check.verify_integrated(self.exe),self.exe.resolve())
    def refuse(self):
        with self.assertRaises((OSError,ValueError)):check.verify_integrated(self.exe)
    def test_wrong_exe(self):
        self.exe.write_bytes(b'wrong');self.refuse()
    def test_wrong_dll(self):
        self.dll.write_bytes(b'wrong');self.refuse()
    def test_absent_dll(self):
        self.dll.unlink();self.refuse()
    def test_extra_dll(self):
        (self.d/'other.dll').write_bytes(b'bad');self.refuse()
    def test_directory(self):
        (self.d/'extra').mkdir();self.refuse()
    def test_generator_logs_do_not_contaminate_next_run(self):
        with tempfile.TemporaryDirectory(dir=self.d.parent) as t:
            temp=Path(t)
            first=check.stage_integrated(self.exe,temp/'one')
            (first.parent/'logs').mkdir()
            (first.parent/'logs/rexglue_001.log').write_text('private')
            second=check.stage_integrated(self.exe,temp/'two')
            self.assertEqual(check.verify_integrated(second),second)
            self.assertEqual(check.verify_integrated(self.exe),self.exe.resolve())
    def test_alias(self):
        with tempfile.TemporaryDirectory(dir=self.d.parent)as t:
            os.link(self.dll,Path(t)/'link')
            self.refuse()
if __name__=='__main__':
    if len(sys.argv)==2:check.verify_integrated(Path(sys.argv.pop()))
    unittest.main()
