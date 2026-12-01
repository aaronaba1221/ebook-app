cmake_minimum_required(VERSION 3.22)
project(ebookcodecs)

set(LIBMOBI ${CMAKE_CURRENT_LIST_DIR}/../../../../libmobi/src)
set(DJVU ${CMAKE_CURRENT_LIST_DIR}/../../../../djvulibre)

file(GLOB LIBMOBI_SRC ${LIBMOBI}/*.c)

file(GLOB DJVU_SRC ${DJVU}/libdjvu/*.cpp)

add_library(ebookcodecs SHARED
    jni_codecs.cpp
    ${LIBMOBI_SRC}
    ${DJVU_SRC}
)

target_include_directories(ebookcodecs PRIVATE
    ${LIBMOBI}
    ${DJVU}
    ${DJVU}/libdjvu
)

set_source_files_properties(${DJVU_SRC} PROPERTIES COMPILE_DEFINITIONS "HAVE_CONFIG_H")

target_compile_definitions(ebookcodecs PRIVATE
    USE_MINIZ
    USE_XMLWRITER
    PACKAGE_VERSION="0.12"
    MOBI_INLINE=inline
    HAVE_UNISTD_H
    HAVE_STRDUP
    HAVE_ATTRIBUTE_NORETURN
    NDEBUG
)

target_compile_options(ebookcodecs PRIVATE
    -O2
    -fvisibility=hidden
    -Wno-deprecated-declarations
    -Wno-unused-parameter
    -Wno-sign-compare
    -Wno-unused-function
    -Wno-register
    -Wno-macro-redefined
)

target_link_options(ebookcodecs PRIVATE "-Wl,-z,max-page-size=16384")
target_link_libraries(ebookcodecs log)
