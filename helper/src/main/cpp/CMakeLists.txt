cmake_minimum_required(VERSION 3.22.1)
project(trolldroid_helper_adb LANGUAGES CXX)

find_package(boringssl REQUIRED CONFIG)

add_library(adb SHARED adb_pairing.cpp misc.cpp)
target_compile_features(adb PRIVATE cxx_std_17)
target_link_options(adb PRIVATE "-Wl,-z,max-page-size=16384")
target_link_libraries(adb PRIVATE log boringssl::crypto_static)
