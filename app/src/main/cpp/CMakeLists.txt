cmake_minimum_required(VERSION 3.22.1)
project("ps1host")

add_library(
    ps1host
    SHARED
    ps1_host.cpp
)

find_library(log-lib log)
find_library(android-lib android)

target_link_libraries(
    ps1host
    ${log-lib}
    ${android-lib}
    dl
)
