cmake_minimum_required(VERSION 3.22.1)
project(gscore_touch LANGUAGES CXX)

# Sensitivity Engine V2: emits coherent X/Y contact pairs per touch frame.
add_library(gscore_touch SHARED gscore_touch_engine.cpp)
target_compile_features(gscore_touch PRIVATE cxx_std_17)
target_compile_options(gscore_touch PRIVATE -Wall -Wextra -Wpedantic -Werror=return-type)
target_link_libraries(gscore_touch android log)
