#!/bin/bash
# Builds the small library that runs inside the guest. Needs ANDROID_NDK.
set -e; cd "$(dirname "$0")"
"$ANDROID_NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/aarch64-linux-android24-clang" -shared -fPIC -O2 -fvisibility=hidden -Wl,-soname,libGLES_android.so -Wl,-z,max-page-size=4096 \
  -s egl_shim.c -o ../app/src/main/assets/guest-egl.bin -ldl
