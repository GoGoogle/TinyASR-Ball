cmake_minimum_required(VERSION 3.18)
project(tinyasr_jni LANGUAGES C CXX)

# 由 scripts/build_native.sh 传入：
#   TINYASR_LIB      交叉编译好的 libtinyasr.a（Telegram TinyASR，c-api 特性）
#   TINYASR_INCLUDE  其 include 目录（tinyasr.h / tinylid.h）
if(NOT DEFINED TINYASR_LIB OR NOT DEFINED TINYASR_INCLUDE)
  message(FATAL_ERROR "需要 -DTINYASR_LIB=<libtinyasr.a> -DTINYASR_INCLUDE=<include 目录>")
endif()

add_library(tinyasr_static STATIC IMPORTED)
set_target_properties(tinyasr_static PROPERTIES IMPORTED_LOCATION "${TINYASR_LIB}")

add_library(tinyasr_jni SHARED tinyasr_jni.cpp)
target_include_directories(tinyasr_jni PRIVATE "${TINYASR_INCLUDE}")
target_compile_features(tinyasr_jni PRIVATE cxx_std_17)
# Rust 标准库需要的系统库：日志、动态加载、数学、栈回溯
target_link_libraries(tinyasr_jni PRIVATE tinyasr_static log android dl m unwind)
