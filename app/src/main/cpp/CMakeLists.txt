cmake_minimum_required(VERSION 3.22)
project(panvklauncher C CXX)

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
    winlator/ahb.c
)
target_compile_options(winlator PRIVATE -O2 -Wno-unused-function -Wimplicit-function-declaration)
target_link_options(winlator PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,--as-needed")
target_link_libraries(winlator PRIVATE log android jnigraphics EGL GLESv2)

# Frame generation. ZeroFG is third-party code (Apache-2.0), see third_party/zerofg/README.md.
set(ZEROFG ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/zerofg)
add_library(framegen SHARED
    framegen.cc
    ${ZEROFG}/src/zerofg.cc
    ${ZEROFG}/src/df/df_context.cc
    ${ZEROFG}/src/rc7/rc7_context.cc
)
target_include_directories(framegen PRIVATE ${ZEROFG}/include ${ZEROFG}/src ${ZEROFG}/shaders/prebuilt/rc3)
target_compile_features(framegen PRIVATE cxx_std_20)
target_compile_options(framegen PRIVATE -O2 -fvisibility=hidden -ffunction-sections -fdata-sections)
target_link_options(framegen PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,--as-needed" "-Wl,--gc-sections")
target_link_libraries(framegen PRIVATE log android vulkan)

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

# LD_PRELOAD shim: data files that a game keeps in memory, as mappings instead of in the swap.
add_library(filereads SHARED
    filereads.c
)
target_compile_options(filereads PRIVATE -O2 -fvisibility=hidden)
target_link_options(filereads PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,--as-needed")
target_link_libraries(filereads PRIVATE log)

# libGL.so.1 stand-in for the imagefs libgstgl (winegstreamer -> WMA decoder); Containers.glxStubDir links it.
add_library(glxstub SHARED
    glxstub.c
)
target_compile_options(glxstub PRIVATE -O2 -fvisibility=hidden)
target_link_options(glxstub PRIVATE "-Wl,-soname,libGL.so.1" "-Wl,-z,max-page-size=16384")

# LD_PRELOAD shim: memfd_create for Android < 11 (libxshmfence dlopen).
add_library(memfdshim SHARED
    memfdshim.c
)
target_compile_options(memfdshim PRIVATE -O2 -fvisibility=hidden)
target_link_options(memfdshim PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,--as-needed")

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

# Expose the bundled XZ target to libarchive without running the host-oriented
# FindLibLZMA module's CHECK_LIBRARY_EXISTS probes against a CMake target alias.
if(NOT TARGET LibLZMA::LibLZMA)
    add_library(LibLZMA::LibLZMA ALIAS liblzma)
endif()
list(PREPEND CMAKE_MODULE_PATH "${CMAKE_CURRENT_LIST_DIR}/cmake")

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
