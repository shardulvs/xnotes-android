# Prepare a private copy per ABI. Never edit Cargo's global registry.
set(crate "${CMAKE_CURRENT_LIST_DIR}/docxide-pdf-0.23.0.crate")
file(SHA256 "${crate}" digest)
if(NOT digest STREQUAL "ba4c87d92598e8192b6a6747548ac5b3e466bf45088f955a3be1a14f74804822")
    message(FATAL_ERROR "Unexpected docxide-pdf source archive")
endif()
file(ARCHIVE_EXTRACT INPUT "${crate}" DESTINATION "${OUT}")
file(COPY "${CMAKE_CURRENT_LIST_DIR}/Cargo.toml" "${CMAKE_CURRENT_LIST_DIR}/Cargo.lock"
    "${CMAKE_CURRENT_LIST_DIR}/src" DESTINATION "${OUT}")
set(resolve "${OUT}/docxide-pdf-0.23.0/src/fonts/resolve.rs")
file(READ "${resolve}" source)
# Prefer the supplied serif faces when a requested face is unavailable. The same
# lists are used to rescue missing Han glyphs in an otherwise available face.
string(REPLACE "(SimplifiedChinese, false) => &[" "(SimplifiedChinese, false) => &[\n            \"Noto Serif CJK SC\"," source "${source}")
string(REPLACE "(Unknown, false) => &[" "(Unknown, false) => &[\n            \"Noto Serif CJK SC\"," source "${source}")
string(REPLACE "const LAST_RESORT_FONTS: &[&str] = &[" "const LAST_RESORT_FONTS: &[&str] = &[\n    \"Liberation Serif\"," source "${source}")
# A single unavailable face can be shared by Latin and Han runs. Resolve
# Latin first in that case and let per-glyph rescue supply the Han characters.
string(REPLACE "if !needs_cjk {" "if !needs_cjk || ctx.used_chars.iter().any(|ch| ch.is_ascii_alphabetic()) {" source "${source}")
file(WRITE "${resolve}" "// XNotes: offline serif font fallbacks.\n${source}")
