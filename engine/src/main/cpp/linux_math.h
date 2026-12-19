// glibc constructs SIMD declaration names from the function names in math.h.
// Finish those declarations before twl_config.h renames Lua's calls. Declare
// the private musl symbols with precisely the prototypes Lua normally sees.
#include <math.h>
#define DECLARE(name) extern __typeof__(name) twm_##name
DECLARE(acos);
DECLARE(asin);
DECLARE(atan);
DECLARE(atan2);
DECLARE(ceil);
DECLARE(cos);
DECLARE(exp);
DECLARE(fabs);
DECLARE(floor);
DECLARE(fmod);
DECLARE(frexp);
DECLARE(ldexp);
DECLARE(log);
DECLARE(log10);
DECLARE(log2);
DECLARE(pow);
DECLARE(scalbn);
DECLARE(sin);
DECLARE(sqrt);
DECLARE(tan);
#undef DECLARE
