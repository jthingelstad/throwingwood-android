cmake_minimum_required(VERSION 3.22)
project(ThrowingWoodInput C)
find_package(JNI REQUIRED)
find_package(SDL3 3.2 REQUIRED CONFIG)
add_library(gamepads SHARED gamepads.c)
target_include_directories(gamepads PRIVATE ${JNI_INCLUDE_DIRS})
target_link_libraries(gamepads PRIVATE SDL3::SDL3)

add_library(virtualpad SHARED EXCLUDE_FROM_ALL ../../desktopTest/cpp/pad.c)
target_include_directories(virtualpad PRIVATE ${JNI_INCLUDE_DIRS})
target_link_libraries(virtualpad PRIVATE SDL3::SDL3)

if(WIN32)
    # gamepads.dll and virtualpad.dll, as System.loadLibrary expects. SDL3.dll
    # goes beside them; Gradle puts this directory on PATH so Windows finds it.
    set_target_properties(gamepads virtualpad PROPERTIES PREFIX ""
        RUNTIME_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}")
    add_custom_command(TARGET gamepads POST_BUILD
        COMMAND ${CMAKE_COMMAND} -E copy_if_different $<TARGET_FILE:SDL3::SDL3> $<TARGET_FILE_DIR:gamepads>)
endif()
