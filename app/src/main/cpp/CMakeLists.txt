cmake_minimum_required(VERSION 3.22.1)
project(clocarmus_tags LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set_property(GLOBAL PROPERTY JOB_POOLS native_compile=2)
set(CMAKE_JOB_POOL_COMPILE native_compile)
add_compile_definitions(_FILE_OFFSET_BITS=64)
include(FetchContent)
# Local, unmodified upstream archives: reproducible builds need no network fetch.
get_filename_component(VENDOR_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/taglib" ABSOLUTE)
set(BUILD_TESTING OFF CACHE BOOL "" FORCE)
set(BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(BUILD_BINDINGS OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
# Keep the full resolver available; Kotlin no longer gates format families.
foreach(format VORBIS APE ASF RIFF MOD MP4 TRUEAUDIO DSF SHORTEN MATROSKA)
    set(WITH_${format} ON CACHE BOOL "" FORCE)
endforeach()
FetchContent_Declare(utfcpp
    URL "${VENDOR_DIR}/utfcpp-${UTFCPP_REVISION}.tar.gz"
    URL_HASH SHA256=406eaa9369a9050027763a7a0e0683d8e5fa28105738ae4622f2e7387c2a2684)
FetchContent_MakeAvailable(utfcpp)
set(utf8cpp_INCLUDE_DIR "${utfcpp_SOURCE_DIR}/source" CACHE PATH "" FORCE)
FetchContent_Declare(taglib
    URL "${VENDOR_DIR}/taglib-${TAGLIB_VERSION}.tar.gz"
    URL_HASH SHA256=cda2d6dac7f12a84e46fbb0907bb1a1ec0679e4722b5237576be5563e295244e)
FetchContent_MakeAvailable(taglib)
add_library(clocarmus_tags SHARED TagLibReader.cpp)
target_link_libraries(clocarmus_tags PRIVATE tag)
target_include_directories(clocarmus_tags PRIVATE
    "${taglib_SOURCE_DIR}/taglib" "${taglib_BINARY_DIR}"
    "${taglib_SOURCE_DIR}/taglib/toolkit" "${taglib_SOURCE_DIR}/taglib/mpeg"
    "${taglib_SOURCE_DIR}/taglib/mpeg/id3v2" "${taglib_SOURCE_DIR}/taglib/flac"
    "${taglib_SOURCE_DIR}/taglib/ogg" "${taglib_SOURCE_DIR}/taglib/ogg/flac")
target_compile_options(clocarmus_tags PRIVATE -Wall -Wextra -Werror)
