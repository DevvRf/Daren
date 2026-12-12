cmake_minimum_required(VERSION 3.22.1)
project(gscore_touch LANGUAGES CXX)

# Native engine for X/Y Sensitivity only.
add_library(gscore_touch SHARED sensitivity_engine_v2.cpp)
target_compile_features(gscore_touch PRIVATE cxx_std_17)
target_compile_options(gscore_touch PRIVATE -Wall -Wextra -Wpedantic -Werror=return-type)
target_link_libraries(gscore_touch android log)
