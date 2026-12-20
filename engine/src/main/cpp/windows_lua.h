// Included before every Lua file on Windows only (CMakeLists.txt), as
// linux_math.h is on Linux. The vendored Lua is not edited.
//
// luaconf.h turns on LUA_USE_WINDOWS whenever _WIN32 is defined, and that
// turns on LUA_USE_C89. C89 mode changes numbers, not just the io library:
// math.log(x, 2) becomes log(x)/log(2) instead of log2(x), and hex numerals
// go through Lua's own converter. Every other build, and the web's wasmoon,
// is C99, so Windows must be too. luaconf.h skips LUA_USE_WINDOWS when
// _WIN32_WCE is defined; nothing else Lua includes reads it. lua_check.c
// fails the build if C89 mode comes back.
#ifndef TW_WINDOWS_LUA_H
#define TW_WINDOWS_LUA_H
#define _WIN32_WCE 0

// Lua raises errors with setjmp and longjmp (ldo.c). For the MSVC ABI, clang
// passes the frame to _setjmp only when setjmp is a compiler builtin, and the
// build's -fno-builtin turns that off: _setjmp then saves a garbage frame and
// the UCRT's longjmp, which unwinds through it, stops the JVM with
// STATUS_BAD_FUNCTION_TABLE (0xC00000FF) on the first Lua error. The
// compiler's own setjmp saves the registers the Windows ABI preserves and
// jumps back without unwinding, as longjmp does on macOS and Linux. Lua's
// frames hold nothing to clean up. No number changes.
typedef void *tw_jmpbuf[5];
#define luai_jmpbuf tw_jmpbuf
#define LUAI_THROW(L,c) __builtin_longjmp((c)->b, 1)
#define LUAI_TRY(L,c,a) if (__builtin_setjmp((c)->b) == 0) { a }
#endif
