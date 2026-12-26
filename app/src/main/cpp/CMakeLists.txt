cmake_minimum_required(VERSION 3.22.1)
project(nexus_llama CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Keep optimized code in debug builds too: inference speed matters on phones.
set(CMAKE_CXX_FLAGS_DEBUG "${CMAKE_CXX_FLAGS_DEBUG} -O2")

set(LLAMA_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/llama.cpp")

if(NOT EXISTS "${LLAMA_DIR}/CMakeLists.txt")
    message(FATAL_ERROR "llama.cpp source missing at ${LLAMA_DIR}. Run scripts/fetch_llama.sh first (see README).")
endif()

# We only need the inference core and its CPU backend.
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_IS_DEV OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)

# Faster ggml CPU kernels on 64-bit ARM phones: dot-product (armv8.2) and FP16 SIMD.
# Most phones from about 2019 and newer support these instructions.
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(GGML_CPU_ARM_ARCH "armv8.2-a+dotprod+fp16" CACHE STRING "" FORCE)
endif()

add_subdirectory("${LLAMA_DIR}" "${CMAKE_CURRENT_BINARY_DIR}/llama.cpp" EXCLUDE_FROM_ALL)

add_library(nexus_llama SHARED nexus_llama.cpp nexus_jni.cpp)

target_include_directories(nexus_llama PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${LLAMA_DIR}/include"
    "${LLAMA_DIR}/ggml/include"
)

target_compile_options(nexus_llama PRIVATE -Wall -Wextra -Wno-unused-parameter)

target_link_libraries(nexus_llama PRIVATE llama log)
