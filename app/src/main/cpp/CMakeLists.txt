cmake_minimum_required(VERSION 3.22.1)
project(glocal_native LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# Redmi 9A runs a 32-bit ARMv7 Android userspace. NEON is available on its
# Cortex-A53 cores, but ARMv8-only instructions must not be emitted.
if(ANDROID_ABI STREQUAL "armeabi-v7a")
    add_compile_options(-mfpu=neon-vfpv4 -mfloat-abi=softfp -marm)
endif()

# This file lives in <repo>/app/src/main/cpp, so the repository root is four
# levels up. CI clones the pinned llama.cpp commit into <repo>/llama.cpp.
# Override with -DGLOCAL_LLAMA_ROOT=/abs/path if the sources live elsewhere.
if(NOT GLOCAL_LLAMA_ROOT)
    get_filename_component(GLOCAL_LLAMA_ROOT "${CMAKE_CURRENT_LIST_DIR}/../../../../llama.cpp" ABSOLUTE)
endif()
set(LLAMA_ROOT ${GLOCAL_LLAMA_ROOT})
if(NOT EXISTS ${LLAMA_ROOT}/CMakeLists.txt)
    message(FATAL_ERROR "llama.cpp sources missing at ${LLAMA_ROOT}. Clone ggml-org/llama.cpp at the pinned commit in docs/BUILD.md.")
endif()
message(STATUS "G LOCAL: using llama.cpp at ${LLAMA_ROOT}")

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_CPU_KLEIDIAI OFF CACHE BOOL "" FORCE)
set(GGML_CPU_REPACK OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
set(GGML_CPU_ARM_ARCH "armv7-a" CACHE STRING "" FORCE)

add_subdirectory(${LLAMA_ROOT} ${CMAKE_BINARY_DIR}/llama)

add_library(glocal_native SHARED glocal_jni.cpp)
target_include_directories(glocal_native PRIVATE ${LLAMA_ROOT}/include ${LLAMA_ROOT}/ggml/include)
target_link_libraries(glocal_native PRIVATE llama android log)
