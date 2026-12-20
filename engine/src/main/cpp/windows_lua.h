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
#endif
