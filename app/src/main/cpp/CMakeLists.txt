cmake_minimum_required(VERSION 3.22.1)
project(verbaedge_native LANGUAGES C CXX)

include(ExternalProject)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(CMAKE_C_FLAGS_DEBUG "${CMAKE_C_FLAGS_DEBUG} -O3 -DNDEBUG")
set(CMAKE_CXX_FLAGS_DEBUG "${CMAKE_CXX_FLAGS_DEBUG} -O3 -DNDEBUG")

# Save parent library output dir before third_party subprojects touch it
set(VERBA_LIBRARY_OUTPUT_DIR "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}")

# ---------------------------------------------------------------------------
# Strict baseline ARMv8.0-A flags & zero-OpenMP / zero-native safety
# Cortex-A73 / A53 do NOT support +dotprod or +i8mm.
# ---------------------------------------------------------------------------
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_CPU_ARM_ARCH "armv8-a" CACHE STRING "" FORCE)
set(GGML_CPU_ALL_VARIANTS OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)

set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)

add_subdirectory(third_party/llama.cpp llama_build EXCLUDE_FROM_ALL)

# ---------------------------------------------------------------------------
# Target 1: Isolated libverba_llama.so (llama.cpp + llama's ggml)
# ---------------------------------------------------------------------------
add_library(verba_llama SHARED
    jni/verba_llama_jni.cpp
    jni/verba_mem_utils.cpp
)

set_target_properties(verba_llama PROPERTIES
    LIBRARY_OUTPUT_DIRECTORY "${VERBA_LIBRARY_OUTPUT_DIR}"
    C_VISIBILITY_PRESET hidden
    CXX_VISIBILITY_PRESET hidden
    VISIBILITY_INLINES_HIDDEN ON
)

target_include_directories(verba_llama PRIVATE
    third_party/llama.cpp/include
    third_party/llama.cpp/ggml/include
    jni
)

target_compile_options(verba_llama PRIVATE
    -O3
    -fvisibility=hidden
    -fvisibility-inlines-hidden
)

target_link_libraries(verba_llama PRIVATE
    llama
    android
    log
)

target_link_options(verba_llama PRIVATE
    "-Wl,-z,max-page-size=16384"
    "-Wl,-z,common-page-size=16384"
    "-Wl,--exclude-libs,ALL"
    "-Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/jni/verba_exports.map"
)

# ---------------------------------------------------------------------------
# Target 2: Isolated libverba_whisper.so (whisper.cpp + whisper's ggml)
# Built via ExternalProject_Add to eliminate CMake target collisions on ggml.
# ---------------------------------------------------------------------------
set(WHISPER_EP_BUILD_DIR "${CMAKE_CURRENT_BINARY_DIR}/whisper_ep-build")
set(WHISPER_EP_LIB_DIR "${CMAKE_CURRENT_BINARY_DIR}/whisper_ep-libs")

set(WHISPER_ARCHIVE "${WHISPER_EP_LIB_DIR}/libwhisper.a")
set(WHISPER_GGML_ARCHIVE "${WHISPER_EP_LIB_DIR}/libggml.a")
set(WHISPER_GGML_CPU_ARCHIVE "${WHISPER_EP_LIB_DIR}/libggml-cpu.a")
set(WHISPER_GGML_BASE_ARCHIVE "${WHISPER_EP_LIB_DIR}/libggml-base.a")

ExternalProject_Add(whisper_ep
    SOURCE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/third_party/whisper.cpp"
    BINARY_DIR "${WHISPER_EP_BUILD_DIR}"
    CMAKE_GENERATOR "${CMAKE_GENERATOR}"
    CMAKE_ARGS
        -DCMAKE_TOOLCHAIN_FILE=${CMAKE_TOOLCHAIN_FILE}
        -DCMAKE_MAKE_PROGRAM=${CMAKE_MAKE_PROGRAM}
        -DANDROID_ABI=${ANDROID_ABI}
        -DANDROID_PLATFORM=${ANDROID_PLATFORM}
        -DANDROID_STL=${ANDROID_STL}
        -DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON
        -DCMAKE_BUILD_TYPE=Release
        -DCMAKE_POSITION_INDEPENDENT_CODE=ON
        -DCMAKE_ARCHIVE_OUTPUT_DIRECTORY=${WHISPER_EP_LIB_DIR}
        -DBUILD_SHARED_LIBS=OFF
        -DGGML_NATIVE=OFF
        -DGGML_CPU_ARM_ARCH=armv8-a
        -DGGML_CPU_ALL_VARIANTS=OFF
        -DGGML_OPENMP=OFF
        -DGGML_LLAMAFILE=OFF
        -DGGML_BACKEND_DL=OFF
        -DWHISPER_BUILD_EXAMPLES=OFF
        -DWHISPER_BUILD_TESTS=OFF
        -DWHISPER_BUILD_SERVER=OFF
        -DWHISPER_CURL=OFF
        -DWHISPER_SDL2=OFF
    BUILD_COMMAND ${CMAKE_COMMAND} --build <BINARY_DIR> --target whisper ggml ggml-cpu ggml-base --parallel
    INSTALL_COMMAND ""
    BUILD_BYPRODUCTS
        ${WHISPER_ARCHIVE}
        ${WHISPER_GGML_ARCHIVE}
        ${WHISPER_GGML_CPU_ARCHIVE}
        ${WHISPER_GGML_BASE_ARCHIVE}
)

add_library(whisper_static STATIC IMPORTED)
set_target_properties(whisper_static PROPERTIES IMPORTED_LOCATION "${WHISPER_ARCHIVE}")
add_dependencies(whisper_static whisper_ep)

add_library(whisper_ggml_static STATIC IMPORTED)
set_target_properties(whisper_ggml_static PROPERTIES IMPORTED_LOCATION "${WHISPER_GGML_ARCHIVE}")
add_dependencies(whisper_ggml_static whisper_ep)

add_library(whisper_ggml_cpu_static STATIC IMPORTED)
set_target_properties(whisper_ggml_cpu_static PROPERTIES IMPORTED_LOCATION "${WHISPER_GGML_CPU_ARCHIVE}")
add_dependencies(whisper_ggml_cpu_static whisper_ep)

add_library(whisper_ggml_base_static STATIC IMPORTED)
set_target_properties(whisper_ggml_base_static PROPERTIES IMPORTED_LOCATION "${WHISPER_GGML_BASE_ARCHIVE}")
add_dependencies(whisper_ggml_base_static whisper_ep)

add_library(verba_whisper SHARED
    jni/verba_whisper_jni.cpp
)

add_dependencies(verba_whisper whisper_ep)

set_target_properties(verba_whisper PROPERTIES
    LIBRARY_OUTPUT_DIRECTORY "${VERBA_LIBRARY_OUTPUT_DIR}"
    C_VISIBILITY_PRESET hidden
    CXX_VISIBILITY_PRESET hidden
    VISIBILITY_INLINES_HIDDEN ON
)

target_include_directories(verba_whisper PRIVATE
    third_party/whisper.cpp/include
    third_party/whisper.cpp/ggml/include
    jni
)

target_compile_options(verba_whisper PRIVATE
    -O3
    -fvisibility=hidden
    -fvisibility-inlines-hidden
)

target_link_libraries(verba_whisper PRIVATE
    whisper_static
    whisper_ggml_static
    whisper_ggml_cpu_static
    whisper_ggml_base_static
    android
    log
)

target_link_options(verba_whisper PRIVATE
    "-Wl,-z,max-page-size=16384"
    "-Wl,-z,common-page-size=16384"
    "-Wl,--exclude-libs,ALL"
    "-Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/jni/verba_exports.map"
)
