cmake_minimum_required(VERSION 3.22.1)
project(gigglycast LANGUAGES C CXX)

# ---------------------------------------------------------------------------------------------
# Build-wide flags
#   -Os + gc-sections + LTO keep the .so small; size matters more than peak speed for the
#   protocol layer (decoding runs on the Amlogic hardware decoder, not here).
# ---------------------------------------------------------------------------------------------
set(CMAKE_C_STANDARD 11)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(CMAKE_C_VISIBILITY_PRESET hidden)
set(CMAKE_CXX_VISIBILITY_PRESET hidden)

if(CMAKE_BUILD_TYPE STREQUAL "Release" OR CMAKE_BUILD_TYPE STREQUAL "RelWithDebInfo")
    add_compile_options(-Os -ffunction-sections -fdata-sections -flto=thin)
    add_link_options(-Wl,--gc-sections -flto=thin -Wl,--exclude-libs,ALL)
endif()

set(TP ${CMAKE_CURRENT_SOURCE_DIR}/third_party)

# ---------------------------------------------------------------------------------------------
# OpenSSL libcrypto (static, prebuilt by scripts/build-deps.sh)
# ---------------------------------------------------------------------------------------------
set(OPENSSL_ROOT ${TP}/prebuilt/${ANDROID_ABI})
if(NOT EXISTS ${OPENSSL_ROOT}/lib/libcrypto.a)
    message(FATAL_ERROR
        "libcrypto for ${ANDROID_ABI} not found in ${OPENSSL_ROOT}.\n"
        "Run: ANDROID_NDK_ROOT=<ndk> scripts/build-deps.sh ${ANDROID_ABI}")
endif()
add_library(crypto STATIC IMPORTED)
set_target_properties(crypto PROPERTIES
    IMPORTED_LOCATION ${OPENSSL_ROOT}/lib/libcrypto.a
    INTERFACE_INCLUDE_DIRECTORIES ${OPENSSL_ROOT}/include)

# ---------------------------------------------------------------------------------------------
# libplist 2.8 (LGPL-2.1), C sources only. bionic has every function autotools would probe for.
# ---------------------------------------------------------------------------------------------
set(PLIST ${TP}/libplist)
add_library(plist STATIC
    ${PLIST}/src/base64.c ${PLIST}/src/bplist.c ${PLIST}/src/bytearray.c ${PLIST}/src/common.c
    ${PLIST}/src/hashtable.c ${PLIST}/src/jplist.c ${PLIST}/src/jsmn.c ${PLIST}/src/oplist.c
    ${PLIST}/src/out-default.c ${PLIST}/src/out-limd.c ${PLIST}/src/out-plutil.c
    ${PLIST}/src/plist.c ${PLIST}/src/ptrarray.c ${PLIST}/src/time64.c ${PLIST}/src/xplist.c
    ${PLIST}/libcnary/node.c ${PLIST}/libcnary/node_list.c)
target_include_directories(plist
    PUBLIC ${PLIST}/include
    PRIVATE ${PLIST}/src ${PLIST}/libcnary/include)
target_compile_definitions(plist PRIVATE
    PACKAGE_VERSION="2.8.1" HAVE_GMTIME_R HAVE_LOCALTIME_R HAVE_MEMMEM HAVE_STRNDUP
    HAVE_STRPTIME HAVE_TIMEGM HAVE_TM_TM_GMTOFF HAVE_TM_TM_ZONE LIBPLIST_STATIC)
target_compile_options(plist PRIVATE -w)

# ---------------------------------------------------------------------------------------------
# UxPlay protocol engine (GPL-3.0): RTSP/HTTP, pairing, FairPlay, RTP mirror + audio, NTP.
# Vendored from github.com/FDH2/UxPlay lib/ (commit in third_party/uxplay/UXPLAY_COMMIT),
# minus its two network-announcing dnssd backends; engine/dnssd_android.c replaces them.
# ---------------------------------------------------------------------------------------------
set(UX ${TP}/uxplay)
file(GLOB UX_SRC ${UX}/*.c)
file(GLOB UX_PLAYFAIR ${UX}/playfair/*.c)
add_library(uxplay STATIC
    ${UX_SRC} ${UX_PLAYFAIR}
    ${UX}/fairplay_v2/fairplay_v2.c
    ${UX}/llhttp/api.c ${UX}/llhttp/http.c ${UX}/llhttp/llhttp.c
    ${CMAKE_CURRENT_SOURCE_DIR}/engine/dnssd_android.c)
target_include_directories(uxplay PUBLIC ${UX} ${UX}/playfair ${UX}/fairplay_v2 ${UX}/llhttp)
target_compile_definitions(uxplay PUBLIC
    STANDALONE TARGET_POSIX _LINUX _REENTRANT NOHOLD PLIST_210 PLIST_230
    __STDC_CONSTANT_MACROS __STDC_LIMIT_MACROS OPENSSL_API_COMPAT=0x10101000L)
target_compile_options(uxplay PRIVATE -w)  # third-party: keep our own warnings readable
target_link_libraries(uxplay PUBLIC plist crypto)

# ---------------------------------------------------------------------------------------------
# Apple ALAC decoder (Apache-2.0, github.com/macosforge/alac): Android has no platform ALAC
# decoder, and AirPlay sends audio-only streams as ALAC. Its endian helper only recognises
# x86 as little-endian, so say so explicitly for ARM.
# ---------------------------------------------------------------------------------------------
set(ALAC ${TP}/alac)
add_library(alac STATIC
    ${ALAC}/ALACDecoder.cpp ${ALAC}/ALACBitUtilities.c ${ALAC}/EndianPortable.c
    ${ALAC}/ag_dec.c ${ALAC}/dp_dec.c ${ALAC}/matrix_dec.c)
target_include_directories(alac PUBLIC ${ALAC})
target_compile_definitions(alac PUBLIC TARGET_RT_LITTLE_ENDIAN=1)
target_compile_options(alac PRIVATE -w)

# ---------------------------------------------------------------------------------------------
# libgigglycast.so: JNI bridge
# ---------------------------------------------------------------------------------------------
add_library(gigglycast SHARED
    jni_bridge.cpp
    engine/gc_engine.cpp
    engine/alac_jni.cpp)
target_compile_options(gigglycast PRIVATE -Wall -Wextra -Wno-unused-parameter)
if(NOT GC_VERSION)
    set(GC_VERSION "dev")  # set by Gradle from versionName
endif()
target_compile_definitions(gigglycast PRIVATE GC_VERSION="${GC_VERSION}")

find_library(log-lib log)
target_link_libraries(gigglycast PRIVATE uxplay alac ${log-lib})
