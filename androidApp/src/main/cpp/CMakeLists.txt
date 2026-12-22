cmake_minimum_required(VERSION 3.22.1)
project(aiostreams_exoplayer C CXX)

# ass/ holds libass's public headers, 0.17.4 as libmpv carries it; the library is loaded from libmpv.
add_library(aiostreams_ass SHARED
    subtitles/ass_surface.c subtitles/masks.c subtitles/blend.c subtitles/gl.c subtitles/gl_masks.c)
target_compile_options(aiostreams_ass PRIVATE -O3 -Wall -fvisibility=hidden)
target_link_libraries(aiostreams_ass PRIVATE android dl log EGL GLESv2)

# ffmpeg/ holds FFmpeg 8.0's public headers, as libmpv carries it; the libraries are loaded from libmpv's.
add_library(nuvio_swvideo SHARED sw_video.c)
target_include_directories(nuvio_swvideo PRIVATE ffmpeg)
target_compile_options(nuvio_swvideo PRIVATE -O3 -Wall)
target_link_libraries(nuvio_swvideo PRIVATE android dl log)

# Font reloading for nuvio-libass's renderer; libass is loaded from libasskt.so, which the AAR ships.
add_library(nuvio_libass_fonts SHARED subtitles/libass_fonts.c)
target_compile_options(nuvio_libass_fonts PRIVATE -O2 -Wall -fvisibility=hidden)
target_link_libraries(nuvio_libass_fonts PRIVATE dl)

# Dolby Vision conversion and the Profile 5 colour tables, with libdovi from DV7/libdovi. Without
# the library for an ABI the bridge still builds, and only strips Dolby Vision and HDR10+ data.
add_library(dovi_bridge SHARED dovi/dovi_bridge.cpp dovi/dovi_p5_lut.cpp dovi/dovi_p5_jni.cpp)
target_compile_features(dovi_bridge PRIVATE cxx_std_17)
target_compile_options(dovi_bridge PRIVATE -O2 -Wall -Wextra -Wno-unused-parameter)
target_link_options(dovi_bridge PRIVATE "-Wl,-z,max-page-size=16384")
if (ANDROID_ABI STREQUAL "arm64-v8a")
    set(DOVI_ABI_DIR android-arm64)
elseif (ANDROID_ABI STREQUAL "armeabi-v7a")
    set(DOVI_ABI_DIR android-armeabi-v7a)
else ()
    set(DOVI_ABI_DIR android-${ANDROID_ABI})
endif ()
get_filename_component(DOVI_ROOT "${CMAKE_CURRENT_LIST_DIR}/../../../../DV7/libdovi/${DOVI_ABI_DIR}" ABSOLUTE)
if (EXISTS "${DOVI_ROOT}/lib/libdovi.a")
    add_library(dovi_static STATIC IMPORTED)
    set_target_properties(dovi_static PROPERTIES IMPORTED_LOCATION "${DOVI_ROOT}/lib/libdovi.a")
    target_include_directories(dovi_bridge PRIVATE "${DOVI_ROOT}/include")
    target_compile_definitions(dovi_bridge PRIVATE DOVI_REAL_LINKED=1)
    target_link_libraries(dovi_bridge PRIVATE dovi_static log android dl)
else ()
    message(WARNING "No libdovi for ${ANDROID_ABI}: Dolby Vision conversion is left out")
    target_compile_definitions(dovi_bridge PRIVATE DOVI_REAL_LINKED=0)
    target_link_libraries(dovi_bridge PRIVATE log android dl)
endif ()
