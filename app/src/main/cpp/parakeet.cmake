include(FetchContent)
FetchContent_Declare(sherpa_android
    URL https://github.com/k2-fsa/sherpa-onnx/releases/download/v2.0.3/sherpa-onnx-v2.0.3-android.tar.bz2
    URL_HASH SHA256=2a30b222abae6d5cf544df4a1c27944279449c25dbb9c755097189cb45db1df0
    TLS_VERIFY ON)
FetchContent_GetProperties(sherpa_android)
if(NOT sherpa_android_POPULATED)
    FetchContent_Populate(sherpa_android)
endif()
set(SHERPA_HEADER "${sherpa_android_BINARY_DIR}/c-api.h")
if(NOT EXISTS "${SHERPA_HEADER}")
    file(MAKE_DIRECTORY "${sherpa_android_BINARY_DIR}")
    file(DOWNLOAD
        https://raw.githubusercontent.com/k2-fsa/sherpa-onnx/v2.0.3/sherpa-onnx/c-api/c-api.h
        "${SHERPA_HEADER}.part"
        EXPECTED_HASH SHA256=1f738de63a206328253ff471edda96b011fa1bd6f2a028f82967a7761abc2edd
        TLS_VERIFY ON TIMEOUT 90)
    file(RENAME "${SHERPA_HEADER}.part" "${SHERPA_HEADER}")
endif()
file(SHA256 "${SHERPA_HEADER}" SHERPA_HEADER_SHA)
if(NOT SHERPA_HEADER_SHA STREQUAL "1f738de63a206328253ff471edda96b011fa1bd6f2a028f82967a7761abc2edd")
    message(FATAL_ERROR "Unexpected sherpa-onnx header")
endif()
add_library(sherpa_runtime SHARED IMPORTED)
set_target_properties(sherpa_runtime PROPERTIES IMPORTED_LOCATION
    "${sherpa_android_SOURCE_DIR}/${ANDROID_ABI}/libsherpa-onnx-c-api.so")
add_library(onnxruntime SHARED IMPORTED)
set_target_properties(onnxruntime PROPERTIES IMPORTED_LOCATION
    "${sherpa_android_SOURCE_DIR}/${ANDROID_ABI}/libonnxruntime.so")
add_library(parakeet SHARED "${CMAKE_CURRENT_LIST_DIR}/parakeet.cpp")
target_include_directories(parakeet PRIVATE "${sherpa_android_BINARY_DIR}")
target_link_libraries(parakeet PRIVATE sherpa_runtime onnxruntime)
