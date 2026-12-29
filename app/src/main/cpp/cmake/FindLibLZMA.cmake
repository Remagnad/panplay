# PanPlay's bundled XZ Utils build is already known to provide these APIs.
# Avoid CMake 3.22 FindLibLZMA's CHECK_LIBRARY_EXISTS probes: they treat the
# in-tree CMake target alias as a filesystem library path and break NDK builds.
set(LibLZMA_FOUND TRUE)
set(LIBLZMA_FOUND TRUE)

set(LIBLZMA_INCLUDE_DIR "${panplay_xz_SOURCE_DIR}/src/liblzma/api")
set(LIBLZMA_INCLUDE_DIRS "${LIBLZMA_INCLUDE_DIR}")
set(LIBLZMA_LIBRARY LibLZMA::LibLZMA)
set(LIBLZMA_LIBRARIES LibLZMA::LibLZMA)

set(LIBLZMA_HAS_AUTO_DECODER TRUE)
set(LIBLZMA_HAS_EASY_ENCODER TRUE)
set(LIBLZMA_HAS_LZMA_PRESET TRUE)
set(LIBLZMA_VERSION_STRING "5.8.4")
set(LIBLZMA_VERSION_MAJOR 5)
set(LIBLZMA_VERSION_MINOR 8)
set(LIBLZMA_VERSION_PATCH 4)
