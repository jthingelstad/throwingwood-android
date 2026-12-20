// Compiled with musl's flags and headers on every desktop and Android build.
// musl's generated bits/alltypes.h is aarch64's, written for LP64; Windows is
// LLP64 and gets a derived copy (CMakeLists.txt). Fails the build if musl's
// 64-bit types are not 64 bits, which would silently change its maths.
#include <stdint.h>

_Static_assert(sizeof(int64_t) == 8 && sizeof(uint64_t) == 8, "musl int64_t must be 64 bits");
_Static_assert(sizeof(uintptr_t) == sizeof(void *), "musl uintptr_t must hold a pointer");
_Static_assert(sizeof(double) == 8, "double must be IEEE binary64");
