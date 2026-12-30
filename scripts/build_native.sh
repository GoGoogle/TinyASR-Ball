#!/usr/bin/env bash
# ------------------------------------------------------------------
# 编译 Android arm64-v8a 原生库：
#   1. 用 Rust 交叉编译 Telegram TinyASR 运行库（dkaraush/tinyasr，c-api 特性）→ libtinyasr.a
#   2. 用 NDK 自带的 CMake 编译 JNI 桥接库 libtinyasr_jni.so，并复制到 jniLibs
#
# 环境变量：
#   ANDROID_NDK   NDK 目录（必填）
#   TINYASR_REF   tinyasr 源码提交（默认与 fetch_models.sh 相同）
#   ANDROID_API   最低 Android API（默认 26）
# ------------------------------------------------------------------
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TINYASR_REPO="${TINYASR_REPO:-https://github.com/dkaraush/tinyasr.git}"
TINYASR_REF="${TINYASR_REF:-c2e03f26442ab2e4b9e14c3919a85eede2f86d84}"
ANDROID_API="${ANDROID_API:-26}"
TARGET="aarch64-linux-android"
ABI="arm64-v8a"
WORK="$ROOT/.native-build"
SRC="$WORK/tinyasr"

: "${ANDROID_NDK:?请先设置 ANDROID_NDK（NDK 目录）}"
TOOLCHAIN="$ANDROID_NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
[ -d "$TOOLCHAIN" ] || { echo "找不到 NDK 工具链：$TOOLCHAIN"; exit 1; }

# 1. 获取 tinyasr 源码（只取 Rust 源码与头文件；不下载模型仓库，体积很小）
if [ ! -d "$SRC/.git" ]; then
  mkdir -p "$WORK"
  git clone --filter=blob:none --no-checkout "$TINYASR_REPO" "$SRC"
fi
git -C "$SRC" checkout "$TINYASR_REF" -- src include Cargo.toml README.md LICENSE

# 2. Rust 交叉编译（tinyasr 没有第三方依赖）
rustup target add "$TARGET"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$TOOLCHAIN/aarch64-linux-android${ANDROID_API}-clang"
export AR_aarch64_linux_android="$TOOLCHAIN/llvm-ar"
( cd "$SRC" && cargo build --release --features c-api --target "$TARGET" )
LIB="$SRC/target/$TARGET/release/libtinyasr.a"
[ -f "$LIB" ] || { echo "未生成 libtinyasr.a"; exit 1; }

# 3. CMake 编译 JNI 桥接库
cmake -S "$ROOT/app/src/main/cpp" -B "$WORK/jni-build" \
  -DCMAKE_TOOLCHAIN_FILE="$ANDROID_NDK/build/cmake/android.toolchain.cmake" \
  -DANDROID_ABI="$ABI" \
  -DANDROID_PLATFORM="android-$ANDROID_API" \
  -DANDROID_STL=c++_static \
  -DCMAKE_BUILD_TYPE=Release \
  -DTINYASR_LIB="$LIB" \
  -DTINYASR_INCLUDE="$SRC/include"
cmake --build "$WORK/jni-build" --config Release --parallel

SO="$WORK/jni-build/libtinyasr_jni.so"
[ -f "$SO" ] || { echo "未生成 libtinyasr_jni.so"; exit 1; }
readelf -h "$SO" > "$WORK/elf-header.txt"
grep -q "AArch64" "$WORK/elf-header.txt" || { echo "libtinyasr_jni.so 不是 ARM64 库"; exit 1; }

DEST="$ROOT/app/src/main/jniLibs/$ABI"
mkdir -p "$DEST"
cp -v "$SO" "$DEST/"
echo "原生库准备完成（tinyasr ${TINYASR_REF:0:7}）"
