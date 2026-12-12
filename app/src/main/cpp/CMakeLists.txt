# Tree-sitter and PDFium are vendored. Cargo resolves the pinned DOCX dependencies.
cmake_minimum_required(VERSION 3.22.1)
project(xnotests C CXX)

# No build-id note: it hashes the pre-strip output (build paths included), so it
# varies across build hosts and breaks F-Droid's reproducible-build verification.
# max-page-size=16384 keeps the libs loadable on 16 KB page-size devices.
set(XNOTES_LINK_OPTIONS -Wl,--gc-sections -Wl,--build-id=none -Wl,-z,max-page-size=16384)

set(GRAMMAR_SOURCES
    grammars/asm/parser.c
    grammars/bash/parser.c
    grammars/bash/scanner.c
    grammars/c/parser.c
    grammars/cpp/parser.c
    grammars/cpp/scanner.c
    grammars/css/parser.c
    grammars/css/scanner.c
    grammars/diff/parser.c
    grammars/dockerfile/parser.c
    grammars/dockerfile/scanner.c
    grammars/go/parser.c
    grammars/html/parser.c
    grammars/html/scanner.c
    grammars/java/parser.c
    grammars/javascript/parser.c
    grammars/javascript/scanner.c
    grammars/json/parser.c
    grammars/kotlin/parser.c
    grammars/kotlin/scanner.c
    grammars/lua/parser.c
    grammars/lua/scanner.c
    grammars/php/parser.c
    grammars/php/scanner.c
    grammars/python/parser.c
    grammars/python/scanner.c
    grammars/rust/parser.c
    grammars/rust/scanner.c
    grammars/toml/parser.c
    grammars/toml/scanner.c
    grammars/typescript/parser.c
    grammars/typescript/scanner.c
    grammars/xml/parser.c
    grammars/xml/scanner.c
    grammars/yaml/parser.c
    grammars/yaml/scanner.c
)

# libxnotests: the tree-sitter runtime, the bundled grammars and a thin JNI bridge.
add_library(xnotests SHARED
    tree-sitter/lib/src/lib.c
    ${GRAMMAR_SOURCES}
    ts_jni.c
)
set_target_properties(xnotests PROPERTIES C_STANDARD 11)
# Applied to every build type (AGP release uses RelWithDebInfo, not Release).
target_compile_options(xnotests PRIVATE
    -Os -fvisibility=hidden -ffunction-sections -fdata-sections)

target_include_directories(xnotests PRIVATE
    tree-sitter/lib/include
    tree-sitter/lib/src
)

# Each grammar carries its own tree_sitter/parser.h; scope it to that grammar's
# sources so the copies never collide.
foreach(src ${GRAMMAR_SOURCES})
    get_filename_component(dir ${src} DIRECTORY)
    set_source_files_properties(${src} PROPERTIES
        INCLUDE_DIRECTORIES "${CMAKE_CURRENT_SOURCE_DIR}/${dir}")
endforeach()

target_link_options(xnotests PRIVATE ${XNOTES_LINK_OPTIONS})

# libxnotespdf: PDFium and its JNI bridge. pdfium.cmake (tools/pdfium-sync.sh)
# gives each PDFium library upstream's own flags, so none set here leak in.
set(PDFIUM_DIR ${CMAKE_CURRENT_SOURCE_DIR}/pdfium)
include(pdfium.cmake)

add_library(xnotespdf SHARED pdf_jni.cpp)
target_include_directories(xnotespdf PRIVATE ${PDFIUM_DIR})
target_compile_definitions(xnotespdf PRIVATE XNOTES_PDFIUM_REVISION="${PDFIUM_REVISION}")
target_compile_options(xnotespdf PRIVATE -std=c++20 -fno-exceptions -fno-rtti -Os
    -fvisibility=hidden -ffunction-sections -fdata-sections
    "-ffile-prefix-map=${CMAKE_CURRENT_SOURCE_DIR}/=")
target_link_libraries(xnotespdf PRIVATE ${PDFIUM_LIBRARIES} jnigraphics log)
# Only the JNI entry points are exported; FreeType would export its whole API.
set(XNOTESPDF_EXPORTS ${CMAKE_CURRENT_SOURCE_DIR}/pdf_jni.map)
target_link_options(xnotespdf PRIVATE ${XNOTES_LINK_OPTIONS}
    "-Wl,--version-script=${XNOTESPDF_EXPORTS}")
set_target_properties(xnotespdf PROPERTIES LINK_DEPENDS ${XNOTESPDF_EXPORTS})

# Keep the Word renderer out of the editor process and its PDF library.
if(ANDROID_ABI STREQUAL "arm64-v8a")
    set(RUST_TARGET aarch64-linux-android)
elseif(ANDROID_ABI STREQUAL "x86_64")
    set(RUST_TARGET x86_64-linux-android)
else()
    message(FATAL_ERROR "Unsupported DOCX renderer ABI: ${ANDROID_ABI}")
endif()
find_program(CARGO cargo HINTS "$ENV{HOME}/.cargo/bin" REQUIRED)
set(DOCX_DIR ${CMAKE_CURRENT_SOURCE_DIR}/docx)
set(DOCX_LIB ${CMAKE_CURRENT_BINARY_DIR}/cargo/${RUST_TARGET}/release/libxnotes_docx.a)
string(REPLACE "-" "_" CC_TARGET "${RUST_TARGET}")
file(GLOB DOCX_FONTS CONFIGURE_DEPENDS "${DOCX_DIR}/fonts/*")
set(DOCX_BUILD ${CMAKE_CURRENT_BINARY_DIR}/docx)
add_custom_command(OUTPUT ${DOCX_LIB}
    COMMAND ${CMAKE_COMMAND} -DOUT=${DOCX_BUILD} -P ${DOCX_DIR}/prepare.cmake
    COMMAND ${CMAKE_COMMAND} -E env
        "CC_${CC_TARGET}=${CMAKE_C_COMPILER} --target=${RUST_TARGET}26"
        "AR_${CC_TARGET}=${CMAKE_AR}"
        "DOCX_FONTS=${DOCX_DIR}/fonts"
        ${CARGO} build --release --locked --target ${RUST_TARGET}
        --manifest-path ${DOCX_BUILD}/Cargo.toml --target-dir ${CMAKE_CURRENT_BINARY_DIR}/cargo
    WORKING_DIRECTORY ${DOCX_DIR}
    DEPENDS ${DOCX_FONTS} docx/prepare.cmake docx/docxide-pdf-0.23.0.crate docx/src/lib.rs docx/Cargo.lock docx/Cargo.toml
    VERBATIM)
add_library(xnotesdocx SHARED docx_jni.c ${DOCX_LIB})
target_link_libraries(xnotesdocx PRIVATE ${DOCX_LIB} dl m log)
target_link_options(xnotesdocx PRIVATE ${XNOTES_LINK_OPTIONS} -Wl,--exclude-libs,ALL)
