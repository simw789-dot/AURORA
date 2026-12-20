cmake_minimum_required(VERSION 3.22.1)
project(aurora_llama LANGUAGES C CXX)

# Optimize CPU inference even in the distributable debug APK.
if(ANDROID)
    set(CMAKE_BUILD_TYPE Release CACHE STRING "AURORA native build type" FORCE)
endif()

include(FetchContent)

# Pin the upstream runtime to a tagged release for reproducible Android builds.
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_UI OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_MTMD OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)

FetchContent_Declare(
    llama_cpp
    URL https://github.com/ggml-org/llama.cpp/archive/refs/tags/v1.2.0.tar.gz
)
FetchContent_MakeAvailable(llama_cpp)

add_library(aurora_llama SHARED aurora_llama.cpp)
target_compile_features(aurora_llama PRIVATE cxx_std_17)
target_compile_options(aurora_llama PRIVATE -O3)
target_link_libraries(aurora_llama PRIVATE llama android log)
