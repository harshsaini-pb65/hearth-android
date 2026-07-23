cmake_minimum_required(VERSION 3.22.1)
project(hearth CXX)

include(FetchContent)

# --- llama.cpp build options (must be set before MakeAvailable) ---
set(LLAMA_BUILD_TESTS    OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS    OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER   OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_COMMON   OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_APP      OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_UI       OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL        OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL           OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP          OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE          OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS    OFF CACHE BOOL "" FORCE)

# Pin this to a release tag (e.g. b1234) for reproducible builds.
if(NOT DEFINED LLAMA_TAG)
  set(LLAMA_TAG "master")
endif()

FetchContent_Declare(
  llama_cpp
  GIT_REPOSITORY https://github.com/ggml-org/llama.cpp.git
  GIT_TAG        ${LLAMA_TAG}
  GIT_SHALLOW    TRUE
)
FetchContent_MakeAvailable(llama_cpp)

add_library(hearth SHARED hearth_jni.cpp)

find_library(log-lib log)
target_link_libraries(hearth llama ${log-lib})
target_compile_options(hearth PRIVATE -O3)
