cmake_minimum_required(VERSION 3.22.1)
project(revsic_stem_engine LANGUAGES CXX)
set(SDENGINE_JNI ON CACHE BOOL "" FORCE)
set(SDENGINE_JNI_CLASS "com/revsic/app/NativeEngine" CACHE STRING "" FORCE)
set(SDENGINE_TOOLS OFF CACHE BOOL "" FORCE)
add_subdirectory("${CMAKE_CURRENT_LIST_DIR}/../../../../../third_party/demucs-android"
                 "${CMAKE_CURRENT_BINARY_DIR}/demucs-android")
