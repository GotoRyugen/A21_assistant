# Bibliothèque native d'A21 : llama.cpp (version figée) + pont JNI.
# Le modèle tourne entièrement sur le téléphone, sans serveur.
cmake_minimum_required(VERSION 3.22)
project(a21llama C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Source de llama.cpp : dossier local (tests sur PC) ou tag b12200, vérifié par son commit.
if(DEFINED A21_LLAMA_SRC)
    set(LLAMA_SRC ${A21_LLAMA_SRC})
else()
    include(FetchContent)
    set(A21_LLAMA_COMMIT c19043f67e52f1f1e00d797246e19643bb2f168e)
    FetchContent_Declare(llama_cpp
        GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
        GIT_TAG b12200
        GIT_SHALLOW TRUE
        GIT_PROGRESS FALSE)
    FetchContent_GetProperties(llama_cpp)
    if(NOT llama_cpp_POPULATED)
        FetchContent_Populate(llama_cpp)
    endif()
    # Vérifie que le tag pointe bien sur le commit attendu (source figée).
    find_package(Git REQUIRED)
    execute_process(COMMAND ${GIT_EXECUTABLE} rev-parse HEAD
        WORKING_DIRECTORY ${llama_cpp_SOURCE_DIR}
        OUTPUT_VARIABLE A21_GOT_COMMIT OUTPUT_STRIP_TRAILING_WHITESPACE)
    if(NOT A21_GOT_COMMIT STREQUAL A21_LLAMA_COMMIT)
        message(FATAL_ERROR "llama.cpp b12200 inattendu : ${A21_GOT_COMMIT} au lieu de ${A21_LLAMA_COMMIT}")
    endif()
    set(LLAMA_SRC ${llama_cpp_SOURCE_DIR})
endif()

set(BUILD_SHARED_LIBS ON CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
# Plusieurs variantes du code processeur ; la meilleure est choisie au lancement
# (évite tout plantage sur un processeur ancien).
set(GGML_BACKEND_DL ON CACHE BOOL "")
set(GGML_CPU_ALL_VARIANTS ON CACHE BOOL "")
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
if(ANDROID)
    set(GGML_OPENMP ON CACHE BOOL "" FORCE)
endif()

add_subdirectory(${LLAMA_SRC} build-llama)

add_library(a21llama SHARED a21_llama.cpp)
target_include_directories(a21llama PRIVATE ${LLAMA_SRC}/include ${LLAMA_SRC}/ggml/include)
if(NOT ANDROID)
    find_package(JNI REQUIRED)
    target_include_directories(a21llama PRIVATE ${JNI_INCLUDE_DIRS})
endif()
target_link_libraries(a21llama PRIVATE llama ggml)
if(ANDROID)
    target_link_libraries(a21llama PRIVATE android log)
endif()
