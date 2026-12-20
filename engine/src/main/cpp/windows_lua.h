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

// Lua raises errors with setjmp and longjmp (ldo.c). For the MSVC ABI the
// x64 _setjmp takes a second argument, the frame for longjmp to unwind to,
// which clang supplies only while setjmp is a compiler builtin. The build's
// -fno-builtin turns that off: _setjmp then saved whatever was in the
// register, and the UCRT's longjmp, unwinding to it, stopped the JVM with
// STATUS_BAD_FUNCTION_TABLE (0xC00000FF) on the first Lua error. Pass no
// frame: the UCRT's longjmp then restores the saved registers without an
// unwind, as longjmp does on macOS and Linux. Lua's C frames hold nothing to
// clean up. ErrorTest raises errors through the bridge. No number changes.
__attribute__((returns_twice)) int tw_setjmp(void *buffer, void *frame) __asm__("_setjmp");
#define LUAI_THROW(L,c) longjmp((c)->b, 1)
#define LUAI_TRY(L,c,a) if (tw_setjmp((c)->b, (void *)0) == 0) { a }
#define luai_jmpbuf jmp_buf
#endif
