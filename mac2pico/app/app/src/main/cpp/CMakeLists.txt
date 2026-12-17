# eye_probe — diagnostic JNI spike for the PICO XRT per-eye eye-tracking API
# (HMD_EYE_DESIGN §4 route A). C only, no STL; links liblog + libdl.
cmake_minimum_required(VERSION 3.22.1)
project(eye_probe C)

add_library(eye_probe SHARED eye_probe.c)
target_link_libraries(eye_probe log dl)