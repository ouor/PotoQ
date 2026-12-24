cmake_minimum_required(VERSION 3.22.1)
project(potoq_ml CXX)
set(CMAKE_CXX_STANDARD 17)

# int8 벡터 브루트포스(ADR-0005). armv8.2 dotprod(vdotq_s32) — v73 이상 전 기기 지원.
add_library(potoq_vec SHARED potoq_vec.cpp)
target_compile_options(potoq_vec PRIVATE -O3 -march=armv8.2-a+dotprod -fvisibility=hidden -Wall -Werror)
target_link_options(potoq_vec PRIVATE -Wl,-z,max-page-size=16384)

# ORT 세션 JNI. ORT_DIR = onnxruntime-android-qnn AAR 를 푼 폴더(Gradle extractOrtAar).
add_library(onnxruntime SHARED IMPORTED)
set_target_properties(onnxruntime PROPERTIES IMPORTED_LOCATION ${ORT_DIR}/jni/${ANDROID_ABI}/libonnxruntime.so)
add_library(potoq_ort SHARED potoq_ort.cpp)
target_include_directories(potoq_ort PRIVATE ${ORT_DIR}/headers)
target_compile_options(potoq_ort PRIVATE -O2 -fvisibility=hidden -Wall)
target_link_options(potoq_ort PRIVATE -Wl,-z,max-page-size=16384)
target_link_libraries(potoq_ort onnxruntime log)
