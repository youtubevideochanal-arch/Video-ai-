#!/usr/bin/env bash
# Cross-compiles llama.cpp (vision) and whisper.cpp (speech) as arm64 executables for the APK.
# Each engine is independent: if one fails, the APK still builds and the app reports it as missing.
set -u
NDK="${ANDROID_NDK_LATEST_HOME:-${ANDROID_NDK_HOME:-}}"
[ -n "$NDK" ] || { echo "::warning::Android NDK not found, AI engines skipped"; exit 0; }
ROOT="$PWD"
OUT="$ROOT/app/src/main/jniLibs/arm64-v8a"
mkdir -p "$OUT"
STRIP="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin/llvm-strip"

build() { # repo tag target output extra-flags...
  local repo="$1" tag="$2" target="$3" name="$4"
  shift 4
  local src="${RUNNER_TEMP:-/tmp}/$target-src"
  rm -rf "$src"
  git clone --depth 1 --recurse-submodules --shallow-submodules --branch "$tag" "https://github.com/$repo" "$src" &&
  cmake -S "$src" -B "$src/build" \
    -DCMAKE_TOOLCHAIN_FILE="$NDK/build/cmake/android.toolchain.cmake" \
    -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-29 -DANDROID_STL=c++_static \
    -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON \
    -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=OFF \
    -DGGML_NATIVE=OFF -DGGML_OPENMP=OFF -DGGML_LLAMAFILE=OFF \
    -DGGML_CPU_ARM_ARCH=armv8.2-a+dotprod+fp16 "$@" &&
  cmake --build "$src/build" --target "$target" -j "$(nproc)" &&
  cp "$src/build/bin/$target" "$OUT/$name" &&
  "$STRIP" "$OUT/$name" &&
  echo "Built $name"
}

build ggml-org/llama.cpp "${LLAMA_TAG:-b6000}" llama-mtmd-cli libmtmdcli.so -DLLAMA_CURL=OFF -DLLAMA_BUILD_TESTS=OFF -DLLAMA_BUILD_SERVER=OFF ||
  echo "::warning::Vision engine (llama.cpp) build failed; APK will not include it"
build ggml-org/whisper.cpp "${WHISPER_TAG:-v1.7.6}" whisper-cli libwhispercli.so -DWHISPER_BUILD_TESTS=OFF -DWHISPER_BUILD_SERVER=OFF ||
  echo "::warning::Speech engine (whisper.cpp) build failed; APK will not include it"
build leejet/stable-diffusion.cpp "${SD_TAG:-master}" sd-cli libsdcli.so ||
  echo "::warning::Image engine (stable-diffusion.cpp) build failed; APK will not include it"
ls -lh "$OUT"
