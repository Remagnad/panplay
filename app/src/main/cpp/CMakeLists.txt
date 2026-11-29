cmake_minimum_required(VERSION 3.22)
project(panvklauncher C)

add_library(panvklauncher SHARED
    probe.c
)

target_compile_options(panvklauncher PRIVATE -w -O2 -fvisibility=default)
target_link_libraries(panvklauncher PRIVATE log dl)

# Built-in X server natives. Sources are Winlator (LGPL-2.1), see third_party/winlator/README.md.
add_library(winlator SHARED
    winlator/drawable.c
    winlator/sysvshared_memory.c
    winlator/xconnector_epoll.c
)
target_compile_options(winlator PRIVATE -O2 -Wno-unused-function -Wimplicit-function-declaration)
target_link_options(winlator PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,--as-needed")
target_link_libraries(winlator PRIVATE log android jnigraphics)

add_library(VkLayer_fbread SHARED
    fbread_layer.c
)
target_compile_options(VkLayer_fbread PRIVATE -O2 -fvisibility=hidden)
target_link_options(VkLayer_fbread PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,--as-needed")
target_link_libraries(VkLayer_fbread PRIVATE log)

# LD_PRELOAD shim: Android gamepad shm -> SDL virtual Xbox 360 pad for Wine's winebus.
add_library(padshim SHARED
    padshim.c
)
target_compile_options(padshim PRIVATE -O2 -fvisibility=hidden)
target_link_options(padshim PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,--as-needed")
target_link_libraries(padshim PRIVATE log dl)


# Archive backend: libarchive + XZ Utils, built for the Android NDK ABI.
# Only the C library is linked; PanPlay keeps its own Compose file-manager UI.
include(FetchContent)

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)

set(XZ_NLS OFF CACHE BOOL "" FORCE)
set(XZ_DOC OFF CACHE BOOL "" FORCE)
set(XZ_TOOL_XZ OFF CACHE BOOL "" FORCE)
set(XZ_TOOL_XZDEC OFF CACHE BOOL "" FORCE)
set(XZ_TOOL_LZMADEC OFF CACHE BOOL "" FORCE)
set(XZ_TOOL_LZMAINFO OFF CACHE BOOL "" FORCE)
set(XZ_TOOL_SYMLINKS OFF CACHE BOOL "" FORCE)
set(XZ_TOOL_SCRIPTS OFF CACHE BOOL "" FORCE)
set(XZ_SMALL ON CACHE BOOL "" FORCE)
FetchContent_Declare(panplay_xz
    # Use the official XZ Utils release asset; tukaani.org returned HTTP 404 in CI.
    URL https://github.com/tukaani-project/xz/releases/download/v5.8.4/xz-5.8.4.tar.xz
    URL_HASH SHA256=4ce24038fd4221e0d13bc1a2de7a4db56e90b92b3bf75321f6c14be73f65de4b
)
FetchContent_MakeAvailable(panplay_xz)

# Make the in-tree XZ build visible to libarchive's standard FindLibLZMA module.
if(NOT TARGET LibLZMA::LibLZMA)
    add_library(LibLZMA::LibLZMA ALIAS liblzma)
endif()
set(LIBLZMA_FOUND TRUE CACHE BOOL "" FORCE)
set(LIBLZMA_INCLUDE_DIR "${panplay_xz_SOURCE_DIR}/src/liblzma/api" CACHE PATH "" FORCE)
set(LIBLZMA_INCLUDE_DIRS "${panplay_xz_SOURCE_DIR}/src/liblzma/api" CACHE PATH "" FORCE)
set(LIBLZMA_LIBRARY LibLZMA::LibLZMA CACHE STRING "" FORCE)
set(LIBLZMA_LIBRARIES LibLZMA::LibLZMA CACHE STRING "" FORCE)
# The three required symbols are part of the liblzma target built immediately above.
# Mark the checks satisfied so FindLibLZMA does not try to link-test a CMake target alias as a file path.
set(LIBLZMA_HAS_AUTO_DECODER TRUE CACHE INTERNAL "" FORCE)
set(LIBLZMA_HAS_EASY_ENCODER TRUE CACHE INTERNAL "" FORCE)
set(LIBLZMA_HAS_LZMA_PRESET TRUE CACHE INTERNAL "" FORCE)
# Keep normal-scope definitions too: FindLibLZMA checks DEFINED before invoking CHECK_LIBRARY_EXISTS.
set(LIBLZMA_HAS_AUTO_DECODER TRUE)
set(LIBLZMA_HAS_EASY_ENCODER TRUE)
set(LIBLZMA_HAS_LZMA_PRESET TRUE)

set(ENABLE_OPENSSL OFF CACHE BOOL "" FORCE)
set(ENABLE_MBEDTLS OFF CACHE BOOL "" FORCE)
set(ENABLE_NETTLE OFF CACHE BOOL "" FORCE)
set(ENABLE_LZMA ON CACHE BOOL "" FORCE)
set(ENABLE_ZLIB ON CACHE BOOL "" FORCE)
set(ENABLE_BZip2 OFF CACHE BOOL "" FORCE)
set(ENABLE_ZSTD OFF CACHE BOOL "" FORCE)
set(ENABLE_LZ4 OFF CACHE BOOL "" FORCE)
set(ENABLE_LZO OFF CACHE BOOL "" FORCE)
set(ENABLE_LIBXML2 OFF CACHE BOOL "" FORCE)
set(ENABLE_BSDXML OFF CACHE BOOL "" FORCE)
set(ENABLE_EXPAT OFF CACHE BOOL "" FORCE)
set(ENABLE_PCREPOSIX OFF CACHE BOOL "" FORCE)
set(ENABLE_PCRE2POSIX OFF CACHE BOOL "" FORCE)
set(ENABLE_XATTR OFF CACHE BOOL "" FORCE)
set(ENABLE_ACL OFF CACHE BOOL "" FORCE)
set(ENABLE_ICONV OFF CACHE BOOL "" FORCE)
set(ENABLE_TEST OFF CACHE BOOL "" FORCE)
set(ENABLE_TAR OFF CACHE BOOL "" FORCE)
set(ENABLE_CPIO OFF CACHE BOOL "" FORCE)
set(ENABLE_CAT OFF CACHE BOOL "" FORCE)
set(ENABLE_UNZIP OFF CACHE BOOL "" FORCE)
set(ENABLE_INSTALL OFF CACHE BOOL "" FORCE)

FetchContent_Declare(panplay_libarchive
    GIT_REPOSITORY https://github.com/libarchive/libarchive.git
    # Signed upstream v3.8.11 tag resolves to this immutable commit.
    GIT_TAG 03036ffa409a2aa1c5bbad35be2202641a040fda
    GIT_SHALLOW FALSE
)
FetchContent_MakeAvailable(panplay_libarchive)

add_library(panarchive SHARED
    archive_jni.c
)
target_compile_options(panarchive PRIVATE -O2 -fvisibility=hidden -Wall -Wextra)
target_link_options(panarchive PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,--as-needed")
target_link_libraries(panarchive PRIVATE archive_static log)
