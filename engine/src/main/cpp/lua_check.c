// Compiled with Lua's flags on every desktop and Android build. Fails the
// build if Lua is configured differently from the web's (wasmoon 1.16, C99,
// 64-bit integers and doubles), whatever the platform's defaults.
#include "lua.h"

#if defined(LUA_USE_C89) || defined(LUA_USE_WINDOWS) || LUA_C89_NUMBERS
#error "Lua must be built as C99: C89 mode changes math.log and hex numerals"
#endif
_Static_assert(sizeof(lua_Integer) == 8, "lua_Integer must be 64 bits");
_Static_assert(sizeof(lua_Number) == 8, "lua_Number must be a double");
