cmake_minimum_required(VERSION 3.20)

project(DimensionManagementUI LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

add_library(dmui_core STATIC
        src/ConfigStore.cpp
)
target_include_directories(dmui_core PUBLIC src third_party)
target_compile_definitions(dmui_core PUBLIC UNICODE _UNICODE NOMINMAX WIN32_LEAN_AND_MEAN)

add_executable(dmui WIN32
        src/main.cpp
        src/AppWindow.cpp
        src/ContentWindow.cpp
        src/GeneratorWindow.cpp
        src/PlayerScanWindow.cpp
        src/RulesWindow.cpp
        src/TravelWindow.cpp
)
target_link_libraries(dmui PRIVATE dmui_core comctl32 comdlg32 shell32 ole32 uuid)
target_compile_definitions(dmui PRIVATE UNICODE _UNICODE NOMINMAX WIN32_LEAN_AND_MEAN)

if (MSVC)
    target_compile_options(dmui PRIVATE /W4 /utf-8)
    target_compile_options(dmui_core PRIVATE /W4 /utf-8)
else()
    target_compile_options(dmui PRIVATE -Wall -Wextra -Wpedantic -finput-charset=UTF-8)
    target_compile_options(dmui_core PRIVATE -Wall -Wextra -Wpedantic -finput-charset=UTF-8)
endif()

if (MINGW)
    target_link_options(dmui PRIVATE -static -static-libgcc -static-libstdc++)
endif()

enable_testing()
add_executable(dmui_tests tests/ConfigStoreTest.cpp)
target_link_libraries(dmui_tests PRIVATE dmui_core)
target_compile_definitions(dmui_tests PRIVATE UNICODE _UNICODE NOMINMAX WIN32_LEAN_AND_MEAN)
if (MSVC)
    target_compile_options(dmui_tests PRIVATE /W4 /utf-8)
else()
    target_compile_options(dmui_tests PRIVATE -Wall -Wextra -Wpedantic -finput-charset=UTF-8)
endif()
add_test(NAME dmui_tests COMMAND dmui_tests)
