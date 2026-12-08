cmake_minimum_required(VERSION 3.22.1)
project(gamesuite_native LANGUAGES CXX)

# Sensitivity Engine V2: emits coherent X/Y contact pairs per touch frame.
add_library(gamesuite_sensitivity SHARED sensitivity_engine_v2.cpp)
target_compile_features(gamesuite_sensitivity PRIVATE cxx_std_17)
target_compile_options(gamesuite_sensitivity PRIVATE -Wall -Wextra -Wpedantic -Werror=return-type)
target_link_libraries(gamesuite_sensitivity android log)
