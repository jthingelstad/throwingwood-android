cmake_minimum_required(VERSION 3.22)
project(ThrowingWoodSteam C)
find_package(JNI REQUIRED)

# The tests' Steam: the same JNI layer over a script. Needs no SDK.
add_library(steamstub SHARED EXCLUDE_FROM_ALL steam_jni.c ../../test/cpp/steam_stub.c)
target_include_directories(steamstub PRIVATE ${CMAKE_CURRENT_SOURCE_DIR} ${JNI_INCLUDE_DIRS})
set_target_properties(steamstub PROPERTIES LIBRARY_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/stub"
    RUNTIME_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/stub")

# The real one, where the developer has unpacked the Steamworks SDK (docs/STEAM.md).
# Valve's library goes beside it in the build folder, never into the repository.
set(STEAMWORKS_SDK "" CACHE PATH "The unpacked Steamworks SDK: the folder holding public/ and redistributable_bin/")
if(STEAMWORKS_SDK)
    enable_language(CXX)
    if(NOT EXISTS "${STEAMWORKS_SDK}/public/steam/steam_api_flat.h")
        message(FATAL_ERROR "No Steamworks SDK at ${STEAMWORKS_SDK}")
    endif()
    set(BIN "${STEAMWORKS_SDK}/redistributable_bin")
    if(WIN32)
        set(STEAM_RUNTIME "${BIN}/win64/steam_api64.dll")
        set(STEAM_LINK "${BIN}/win64/steam_api64.lib")
    elseif(APPLE)
        set(STEAM_RUNTIME "${BIN}/osx/libsteam_api.dylib")
        set(STEAM_LINK "${STEAM_RUNTIME}")
    else()
        set(STEAM_RUNTIME "${BIN}/linux64/libsteam_api.so")
        set(STEAM_LINK "${STEAM_RUNTIME}")
    endif()
    add_library(steambridge SHARED steam_jni.c steam_sdk.cpp)
    target_compile_features(steambridge PRIVATE cxx_std_11)
    target_include_directories(steambridge PRIVATE ${JNI_INCLUDE_DIRS})
    target_include_directories(steambridge SYSTEM PRIVATE "${STEAMWORKS_SDK}/public")
    target_link_libraries(steambridge PRIVATE "${STEAM_LINK}")
    # Valve's macOS library already names itself @loader_path; Linux needs $ORIGIN.
    set_target_properties(steambridge PROPERTIES BUILD_WITH_INSTALL_RPATH TRUE
        LIBRARY_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/native" RUNTIME_OUTPUT_DIRECTORY "${CMAKE_BINARY_DIR}/native")
    if(UNIX AND NOT APPLE)
        set_target_properties(steambridge PROPERTIES INSTALL_RPATH "$ORIGIN")
    endif()
    add_custom_command(TARGET steambridge POST_BUILD
        COMMAND ${CMAKE_COMMAND} -E copy_if_different "${STEAM_RUNTIME}" $<TARGET_FILE_DIR:steambridge>)
endif()

if(WIN32)
    set_target_properties(steamstub PROPERTIES PREFIX "")
    if(TARGET steambridge)
        set_target_properties(steambridge PROPERTIES PREFIX "")
    endif()
endif()
