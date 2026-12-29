"""Configure the Android SDK on the host. Expects the patched runtime under sdk/."""
import os,subprocess,sys
from pathlib import Path
root=Path(__file__).resolve().parents[1]
ndk=Path(os.environ['ANDROID_NDK_ROOT']).resolve()
flags=(f'"-ffile-prefix-map={root.as_posix()}=/port" "-ffile-prefix-map={ndk.as_posix()}=/ndk" '
       '-fdebug-compilation-dir=/port/build')
args=["cmake","-S","sdk","-B","build","-G","Ninja",
      "-DCMAKE_TOOLCHAIN_FILE="+(ndk/"build/cmake/android.toolchain.cmake").as_posix(),
      "-DANDROID_ABI=arm64-v8a","-DANDROID_PLATFORM=android-31","-DANDROID_STL=c++_shared",
      "-DCMAKE_BUILD_TYPE=Release","-DCMAKE_NINJA_FORCE_RESPONSE_FILE=ON",
      "-DTHOR_ENABLE_LSFG=ON","-DREXGLUE_USE_VULKAN=ON","-DREXGLUE_ENABLE_FIDELITYFX=OFF","-DREXGLUE_ENABLE_TRACY=OFF",
      "-DREXGLUE_BUILD_TESTS=OFF","-DREXGLUE_ENABLE_PERF_COUNTERS=ON","-DREXGLUE_REGISTER_PACKAGE=OFF",
      "-DCMAKE_EXPORT_COMPILE_COMMANDS=ON","-DPYTHON_EXECUTABLE="+Path(sys.executable).as_posix(),"-DPython3_EXECUTABLE="+Path(sys.executable).as_posix(),
      "-DCMAKE_C_FLAGS="+flags,"-DCMAKE_CXX_FLAGS="+flags,"-DCMAKE_ASM_FLAGS="+flags,
      "-DCMAKE_INSTALL_PREFIX="+(root/"install").as_posix()]
subprocess.run(args,cwd=root,check=True)
