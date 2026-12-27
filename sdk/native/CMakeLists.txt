# Llama-Bro SDK native build. Builds libllamabro (the C API over llama-server's server-context)
# from the patched llama.cpp copy made by scripts/prepare-llama.sh.
cmake_minimum_required(VERSION 3.25)
project(llamabro C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(LB_LLAMA_DIR "${CMAKE_CURRENT_SOURCE_DIR}/build/llama.cpp" CACHE PATH "Patched llama.cpp copy (prepare-llama.sh)")
# not a cache entry: a build directory made before an upgrade must not keep the old name
# (llama.build sits in sdk/native because the backends' Docker build sees only this folder, D207)
file(STRINGS "${CMAKE_CURRENT_SOURCE_DIR}/llama.build" LB_LLAMA_BUILD LIMIT_COUNT 1)
# editing it re-runs cmake, so the compile definition below follows it
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${CMAKE_CURRENT_SOURCE_DIR}/llama.build")
if(NOT LB_LLAMA_BUILD MATCHES "^b[0-9]+$")
    message(FATAL_ERROR "llama.build must hold one llama.cpp build tag like b12653, not '${LB_LLAMA_BUILD}'")
endif()
# The SDK's version, read from the version catalog every published module takes it from (D133), so lb_version() names
# the release it ships in. Not a cache entry, for the same reason as LB_LLAMA_BUILD. The backends' Docker build
# (build-backends.sh) sees only sdk/native and builds no libllamabro, so it goes without.
set(lb_catalog "${CMAKE_CURRENT_SOURCE_DIR}/../../gradle/libs.versions.toml")
if(EXISTS "${lb_catalog}")
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${lb_catalog}")
    file(STRINGS "${lb_catalog}" lb_version_line REGEX "^llamabro = \"")
    string(REGEX REPLACE "^llamabro = \"([^\"]+)\".*" "\\1" LB_VERSION "${lb_version_line}")
    if(NOT LB_VERSION MATCHES "^[0-9]+\\.[0-9]+\\.[0-9]+")
        message(FATAL_ERROR "no llamabro version in ${lb_catalog}")
    endif()
elseif(NOT LB_BACKENDS)
    message(FATAL_ERROR "${lb_catalog} not found: libllamabro needs the SDK's version")
endif()
option(LB_BUILD_TESTS "Build host tests, lb-run and llama-server" OFF)
# On by default for Android packaging; host builds keep upstream's names, so the contract test's llama-server
# finds its backends exactly as upstream does.
if(ANDROID)
    option(LB_PREFIX_LIBS "Give the shipped llama.cpp libraries a llamabro- prefix" ON)
else()
    option(LB_PREFIX_LIBS "Give the shipped llama.cpp libraries a llamabro- prefix" OFF)
endif()

if(NOT EXISTS "${LB_LLAMA_DIR}/CMakeLists.txt")
    message(FATAL_ERROR "No llama.cpp copy at ${LB_LLAMA_DIR}: run sdk/native/scripts/prepare-llama.sh first")
endif()

if(NOT ANDROID)
    # host: put every binary and backend module in one place, the backend_dir the tests pass
    set(CMAKE_RUNTIME_OUTPUT_DIRECTORY ${CMAKE_BINARY_DIR}/bin)
    set(CMAKE_LIBRARY_OUTPUT_DIRECTORY ${CMAKE_BINARY_DIR}/bin)
endif()

# llama.cpp flags
set(BUILD_SHARED_LIBS      ON  CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL          OFF CACHE BOOL "" FORCE)
set(LLAMA_SUBPROCESS       OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_UI         OFF CACHE BOOL "" FORCE)
set(LLAMA_USE_PREBUILT_UI  OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS      OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES   OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON     ON  CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS      ON  CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER     ON  CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP        OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL        ON  CACHE BOOL "" FORCE)
set(GGML_NATIVE            OFF CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS  ON  CACHE BOOL "" FORCE)
# upstream's Snapdragon preset: ggml's own thread pool, no libomp.so; the same median CPU speed, and the only slow
# runs were with OpenMP (F77, D38)
set(GGML_OPENMP           OFF CACHE BOOL "" FORCE)

# Optional backends: built only by scripts/build-backends.sh, inside Qualcomm's image for Hexagon. They
# come from this same file so ggml-base, which each backend links, is built with the AGP build's exact options.
set(LB_BACKENDS "" CACHE STRING "Optional backends to build: hexagon (needs HEXAGON_SDK_ROOT), opencl")
if("hexagon" IN_LIST LB_BACKENDS)
    set(GGML_HEXAGON ON CACHE BOOL "" FORCE)
    set(HEXAGON_SDK_ROOT   "$ENV{HEXAGON_SDK_ROOT}"   CACHE PATH "")
    set(HEXAGON_TOOLS_ROOT "$ENV{HEXAGON_TOOLS_ROOT}" CACHE PATH "")
endif()
if("opencl" IN_LIST LB_BACKENDS)
    # upstream's defaults: kernels embedded, Adreno kernels on, OpenCL 3.0 (ggml-opencl/CMakeLists.txt)
    set(GGML_OPENCL ON CACHE BOOL "" FORCE)
    # except the Adreno binary kernel library (new since b12653, on upstream): Qualcomm publishes it for Windows
    # on ARM64 only, so on Android the backend would look for libadreno-opencl-kernels.so at init, find none and use its
    # built-in kernels, as at b12653. Off keeps that without the lookup (D257).
    set(GGML_OPENCL_USE_ADRENO_BIN_KERNELS   OFF CACHE BOOL "" FORCE)
    set(GGML_OPENCL_ADRENO_BIN_KERNELS_FETCH OFF CACHE BOOL "" FORCE)
endif()

# llama.cpp's cmake/build-info.cmake asks `git rev-parse --short HEAD` and `git rev-list --count HEAD` in the
# copy's directory. The copy isn't a repo, so git answers for whatever repo contains it (this one), and
# /props and every system_fingerprint would name the wrong build (F24). Point it at a stand-in that answers
# for the submodule: the commit from the copy's .lb-stamp and the build number from LB_LLAMA_BUILD.
file(STRINGS "${LB_LLAMA_DIR}/.lb-stamp" lb_stamp_commit REGEX "^commit ")
string(REGEX REPLACE "^commit ([0-9a-f]+).*" "\\1" lb_llama_commit "${lb_stamp_commit}")
string(SUBSTRING "${lb_llama_commit}" 0 7 lb_llama_commit_short)
string(REGEX REPLACE "^b" "" lb_llama_build_number "${LB_LLAMA_BUILD}")
if(NOT lb_llama_commit_short MATCHES "^[0-9a-f]+$")
    message(FATAL_ERROR "no commit in ${LB_LLAMA_DIR}/.lb-stamp")
endif()
file(WRITE "${CMAKE_BINARY_DIR}/lb-git-build-info.sh"
"#!/bin/sh
# Generated by sdk/native/CMakeLists.txt: answers llama.cpp build-info.cmake for the submodule (F24).
case \"$*\" in
  'rev-parse --short HEAD') echo ${lb_llama_commit_short} ;;
  'rev-list --count HEAD')  echo ${lb_llama_build_number} ;;
  *) exit 1 ;;
esac
")
file(CHMOD "${CMAKE_BINARY_DIR}/lb-git-build-info.sh" PERMISSIONS OWNER_READ OWNER_WRITE OWNER_EXECUTE GROUP_READ GROUP_EXECUTE WORLD_READ WORLD_EXECUTE)
set(GIT_EXECUTABLE "${CMAKE_BINARY_DIR}/lb-git-build-info.sh" CACHE FILEPATH "" FORCE)

add_subdirectory(${LB_LLAMA_DIR} llama EXCLUDE_FROM_ALL)

add_library(llamabro SHARED
    bridge/src/runtime.cpp
    bridge/src/config.cpp
    bridge/src/fit.cpp
    bridge/src/upstream.cpp
    bridge/src/routes.cpp
    bridge/src/model.cpp
    bridge/src/request.cpp
)
target_include_directories(llamabro
    PUBLIC  bridge/include
    PRIVATE bridge/src)
# upstream's headers are not ours to warn about: SYSTEM keeps the bridge's -Werror to the bridge's own code
target_include_directories(llamabro SYSTEM PRIVATE
    ${LB_LLAMA_DIR}/tools/server ${LB_LLAMA_DIR}/tools/mtmd ${LB_LLAMA_DIR} ${LB_LLAMA_DIR}/common)
foreach(t server-context llama-common llama ggml ggml-base mtmd cpp-httplib)
    if(TARGET ${t})
        set_target_properties(${t} PROPERTIES SYSTEM TRUE)
    endif()
endforeach()
# the bridge, the JNI layer and their tools compile with every warning as an error
function(lb_strict target)
    target_compile_options(${target} PRIVATE -Wall -Wextra -Werror)
endfunction()
lb_strict(llamabro)
target_link_libraries(llamabro PRIVATE server-context ${CMAKE_THREAD_LIBS_INIT})
# Host JVM: the same JNI layer, so Kotlin's JniEngine runs against the real core in JVM tests (host end-to-end,
# sdk/scripts/check.sh). The JDK bundled with Android Studio has no headers; the NDK's jni.h is self-contained and
# follows the standard JNI function table, so a copy of it is used.
option(LB_HOST_JNI "Build the JNI layer into the host libllamabro (needs the NDK's jni.h)" OFF)
if(LB_HOST_JNI AND NOT ANDROID)
    file(STRINGS "${CMAKE_CURRENT_SOURCE_DIR}/ndk.version" lb_ndk_version LIMIT_COUNT 1)  # the SDK's one NDK pin
    file(GLOB lb_ndk_jni "$ENV{ANDROID_HOME}/ndk/${lb_ndk_version}/toolchains/llvm/prebuilt/*/sysroot/usr/include/jni.h")
    if(NOT lb_ndk_jni)
        message(FATAL_ERROR "LB_HOST_JNI: jni.h not found under $ENV{ANDROID_HOME}/ndk/${lb_ndk_version} (set ANDROID_HOME)")
    endif()
    list(GET lb_ndk_jni 0 lb_ndk_jni)
    configure_file("${lb_ndk_jni}" "${CMAKE_BINARY_DIR}/jni-include/jni.h" COPYONLY)
    target_include_directories(llamabro PRIVATE "${CMAKE_BINARY_DIR}/jni-include")
    target_sources(llamabro PRIVATE jni/lb_jni.cpp)
endif()

if(ANDROID)
    target_sources(llamabro PRIVATE jni/lb_jni.cpp)
    target_link_libraries(llamabro PRIVATE log)
    # export the C API and JNI_OnLoad only; server-context, linked in statically, stays private
    target_link_options(llamabro PRIVATE "-Wl,--version-script=${CMAKE_CURRENT_SOURCE_DIR}/bridge/exports.map")
    set_target_properties(llamabro PROPERTIES LINK_DEPENDS "${CMAKE_CURRENT_SOURCE_DIR}/bridge/exports.map")
    # 16 KB pages (Android 15+): NDK r28+ aligns arm64 by default; stated here so it can't regress
    target_link_options(llamabro PRIVATE "-Wl,-z,max-page-size=16384")
endif()
target_compile_definitions(llamabro PRIVATE LB_VERSION="${LB_VERSION}" LB_LLAMA_BUILD="${LB_LLAMA_BUILD}")

# EXCLUDE_FROM_ALL hides the CPU backend modules: nothing links them, they are loaded at runtime.
get_property(lb_ggml_targets DIRECTORY ${LB_LLAMA_DIR}/ggml/src PROPERTY BUILDSYSTEM_TARGETS)
set(LB_CPU_BACKENDS "")
foreach(t ${lb_ggml_targets})
    if(t MATCHES "^ggml-cpu")
        list(APPEND LB_CPU_BACKENDS ${t})
    endif()
endforeach()
if(NOT LB_CPU_BACKENDS)
    message(FATAL_ERROR "no ggml-cpu backend targets found")
endif()
message(STATUS "llamabro: CPU backends ${LB_CPU_BACKENDS}")
add_dependencies(llamabro ${LB_CPU_BACKENDS})

# Our own library names, so an app that also ships another llama.cpp build can't get a duplicate-file error or
# load the wrong libllama.so (findings F25). OUTPUT_NAME only renames the files; nothing in llama.cpp changes.
foreach(t ggml-base ggml llama llama-common mtmd ggml-hexagon ggml-opencl)
    if(LB_PREFIX_LIBS AND TARGET ${t})
        set_target_properties(${t} PROPERTIES OUTPUT_NAME "llamabro-${t}")
    endif()
endforeach()
# The bridge loads the CPU variants by file name (runtime.cpp): CMake hands it the list.
set(lb_cpu_files "")
foreach(t ${LB_CPU_BACKENDS})
    get_target_property(t_type ${t} TYPE)
    if(t_type STREQUAL "MODULE_LIBRARY" OR t_type STREQUAL "SHARED_LIBRARY")
        if(LB_PREFIX_LIBS)
            set_target_properties(${t} PROPERTIES OUTPUT_NAME "llamabro-${t}")
        endif()
        list(APPEND lb_cpu_files "$<TARGET_FILE_NAME:${t}>")
    endif()
endforeach()
list(JOIN lb_cpu_files "," lb_cpu_files_joined)
target_compile_definitions(llamabro PRIVATE "LB_CPU_BACKEND_FILES=\"${lb_cpu_files_joined}\"")

if(LB_BUILD_TESTS)
    enable_testing()
    add_executable(lb-tests bridge/tests/lb_tests.cpp)
    target_include_directories(lb-tests PRIVATE bridge/src)
    # server-context: queue_keeps_a_stop_asked_before_its_loop drives upstream's server_queue itself
    target_include_directories(lb-tests SYSTEM PRIVATE ${LB_LLAMA_DIR}/tools/server)
    target_link_libraries(lb-tests PRIVATE llamabro llama-common server-context)
    add_dependencies(lb-tests llama-server)

    # a device-less ggml backend for the backend-loading tests, next to the CPU variants
    add_library(lb-test-backend MODULE bridge/tests/lb_test_backend.cpp)
    target_include_directories(lb-test-backend SYSTEM PRIVATE ${LB_LLAMA_DIR}/ggml/src ${LB_LLAMA_DIR}/ggml/include)
    target_link_libraries(lb-test-backend PRIVATE ggml-base)  # its log
    set_target_properties(lb-test-backend PROPERTIES LIBRARY_OUTPUT_DIRECTORY ${CMAKE_BINARY_DIR}/bin)
    add_dependencies(lb-tests lb-test-backend)
    target_compile_definitions(lb-tests PRIVATE "LB_TEST_BACKEND_FILE=\"$<TARGET_FILE_NAME:lb-test-backend>\"")
    target_compile_definitions(lb-tests PRIVATE "LB_TEST_LLAMA_DIR=\"${LB_LLAMA_DIR}\"")
    target_compile_definitions(lb-tests PRIVATE "LB_TEST_VERSION=\"${LB_VERSION}\""
        "LB_TEST_LLAMA_BUILD=\"${LB_LLAMA_BUILD}\"" "LB_TEST_LLAMA_COMMIT=\"${lb_llama_commit_short}\"")

    add_executable(lb-run bridge/tools/lb-run.cpp)
    target_include_directories(lb-run PRIVATE bridge/src)
    target_link_libraries(lb-run PRIVATE llamabro llama-common)

    add_executable(lb-hub-golden tests/hub-golden/lb_hub_golden.cpp)
    target_include_directories(lb-hub-golden SYSTEM PRIVATE ${LB_LLAMA_DIR})
    target_link_libraries(lb-hub-golden PRIVATE llama-common cpp-httplib)
    target_compile_definitions(lb-hub-golden PRIVATE "LB_TEST_LLAMA_BUILD=\"${LB_LLAMA_BUILD}\"")
    foreach(t lb-tests lb-test-backend lb-run lb-hub-golden)
        lb_strict(${t})
    endforeach()

    # every test lb-tests registers in main(), read from its source so a new test can't be left out of ctest
    file(STRINGS bridge/tests/lb_tests.cpp lb_test_entries REGEX "^        {\"[a-z0-9_]+\", [a-z0-9_]+},$")
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS bridge/tests/lb_tests.cpp)
    set(LB_TESTS "")
    foreach(entry ${lb_test_entries})
        string(REGEX REPLACE "^ *{\"([a-z0-9_]+)\".*" "\\1" name "${entry}")
        list(APPEND LB_TESTS ${name})
    endforeach()
    if(NOT LB_TESTS)
        message(FATAL_ERROR "no tests found in bridge/tests/lb_tests.cpp's registry")
    endif()
    foreach(name ${LB_TESTS})
        add_test(NAME ${name} COMMAND lb-tests ${name})
        set_tests_properties(${name} PROPERTIES ENVIRONMENT "LB_BACKEND_DIR=${CMAKE_BINARY_DIR}/bin" TIMEOUT 300)
        if(DEFINED ENV{LB_TEST_MODEL})
            set_property(TEST ${name} APPEND PROPERTY ENVIRONMENT "LB_TEST_MODEL=$ENV{LB_TEST_MODEL}")
        endif()
        if(DEFINED ENV{LB_TEST_DFLASH})
            set_property(TEST ${name} APPEND PROPERTY ENVIRONMENT "LB_TEST_DFLASH=$ENV{LB_TEST_DFLASH}")
        endif()
        if(DEFINED ENV{LB_TEST_LFM3_MODEL})
            set_property(TEST ${name} APPEND PROPERTY ENVIRONMENT "LB_TEST_LFM3_MODEL=$ENV{LB_TEST_LFM3_MODEL}")
        endif()
        if(DEFINED ENV{LB_TEST_LFM3_MMPROJ})
            set_property(TEST ${name} APPEND PROPERTY ENVIRONMENT "LB_TEST_LFM3_MMPROJ=$ENV{LB_TEST_LFM3_MMPROJ}")
        endif()
        if(DEFINED ENV{LB_TEST_MODELS_DIR})
            set_property(TEST ${name} APPEND PROPERTY ENVIRONMENT "LB_TEST_MODELS_DIR=$ENV{LB_TEST_MODELS_DIR}")
        endif()
        if(DEFINED ENV{LB_TEST_CLIP})  # the audio tests' clip (sdk/scripts/fixtures/clip.wav)
            set_property(TEST ${name} APPEND PROPERTY ENVIRONMENT "LB_TEST_CLIP=$ENV{LB_TEST_CLIP}")
        endif()
    endforeach()
endif()
