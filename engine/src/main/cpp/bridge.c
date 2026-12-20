// Keep the boundary byte-oriented. JNI modified UTF-8 would change non-BMP
// characters and cannot represent a NUL in arbitrary session text.
#include <jni.h>
#include <stdint.h>
#include <limits.h>
#include <string.h>
#include <time.h>
#include "lua.h"
#include "lualib.h"
#include "lauxlib.h"

// A desktop JVM may start in a localized environment. Lua uses strcoll
// when sorting JSON keys, and strtod/printf for numbers. Run Lua under
// the reference C locale without changing the process or the next JNI call.
#if !defined(__ANDROID__) && !defined(_WIN32)
#include <locale.h>
#ifdef __APPLE__
#include <xlocale.h>
#endif
static locale_t engine_locale;

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    engine_locale = newlocale(LC_ALL_MASK, "C", (locale_t)0);
    return engine_locale ? JNI_VERSION_1_6 : JNI_ERR;
}
JNIEXPORT void JNICALL JNI_OnUnload(JavaVM *vm, void *reserved) {
    freelocale(engine_locale);
}
static void restore_locale(locale_t *previous) { uselocale(*previous); }
#define LUA_LOCALE locale_t previous __attribute__((cleanup(restore_locale))) = uselocale(engine_locale)
#elif defined(_WIN32)
// The CRT has no uselocale. Make this thread's locale its own for the call,
// set it to C, then put back both the locale and the thread's mode.
#include <locale.h>
#include <stdio.h>
typedef struct { int mode; char name[512]; } saved_locale;
static saved_locale enter_c_locale(void) {
    saved_locale s;
    s.mode = _configthreadlocale(_ENABLE_PER_THREAD_LOCALE);
    const char *now = setlocale(LC_ALL, NULL);
    if (now && strlen(now) < sizeof s.name) strcpy(s.name, now); else s.name[0] = 0;
    setlocale(LC_ALL, "C");
    return s;
}
static void restore_locale(saved_locale *s) {
    if (s->name[0]) setlocale(LC_ALL, s->name);
    if (s->mode != -1) _configthreadlocale(s->mode);
}
#define LUA_LOCALE saved_locale previous __attribute__((cleanup(restore_locale))) = enter_c_locale()
#else
#define LUA_LOCALE ((void)0)
#endif

#define ENGINE(name) Java_com_throwingwood_engine_Engine_##name

#ifdef _WIN32
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
static int milliseconds(lua_State *L) {
    LARGE_INTEGER now, frequency;
    QueryPerformanceCounter(&now);
    QueryPerformanceFrequency(&frequency);
    lua_pushnumber(L, (double)(now.QuadPart / frequency.QuadPart) * 1000.0 +
                      (double)(now.QuadPart % frequency.QuadPart) * 1000.0 / (double)frequency.QuadPart);
    return 1;
}
#else
static int milliseconds(lua_State *L) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    lua_pushnumber(L, ts.tv_sec * 1000.0 + ts.tv_nsec / 1e6);
    return 1;
}
#endif
static int push(JNIEnv *e, lua_State *L, jbyteArray a) {
    jsize n = (*e)->GetArrayLength(e, a);
    jbyte *bytes = (*e)->GetByteArrayElements(e, a, NULL);
    if (!bytes) return 0;
    lua_pushlstring(L, (const char *)bytes, n);
    (*e)->ReleaseByteArrayElements(e, a, bytes, JNI_ABORT);
    return 1;
}
// The Lua error says where in the engine it failed ("session/api:88: ..."): keep its first
// 240 bytes so a report can name the place. ThrowNew takes modified UTF-8, so anything but
// printable ASCII becomes '?'.
static void fail(JNIEnv *e, lua_State *L) {
    char text[300] = "Kubb engine execution failed";
    const char *why = lua_gettop(L) > 0 ? lua_tostring(L, -1) : NULL;
    if (why) {
        size_t n = strlen(why);
        if (n > 240) n = 240;
        memcpy(text + 28, ": ", 2);
        memcpy(text + 30, why, n);
        text[30 + n] = 0;
        for (size_t i = 30; i < 30 + n; i++)
            if ((unsigned char)text[i] < 0x20 || (unsigned char)text[i] > 0x7E) text[i] = '?';
    }
    lua_settop(L, 0);
    (*e)->ThrowNew(e, (*e)->FindClass(e, "java/lang/IllegalStateException"), text);
}

JNIEXPORT jlong JNICALL ENGINE(create)(JNIEnv *e, jobject self) {
    LUA_LOCALE;
    lua_State *L = luaL_newstate();
    if (!L) return 0;
    luaL_openlibs(L);
    lua_pushcfunction(L, milliseconds);
    lua_setglobal(L, "__kubbClock");
    lua_newtable(L);
    lua_setglobal(L, "__kubbSources");
    return (jlong)(intptr_t)L;
}

JNIEXPORT void JNICALL ENGINE(module)(JNIEnv *e, jobject self, jlong p,
                                        jbyteArray key, jbyteArray text) {
    LUA_LOCALE;
    lua_State *L = (lua_State *)(intptr_t)p;
    lua_getglobal(L, "__kubbSources");
    if (push(e, L, key) && push(e, L, text)) lua_rawset(L, -3);
    lua_settop(L, 0);
}

JNIEXPORT jbyteArray JNICALL ENGINE(invoke)(JNIEnv *e, jobject self, jlong p,
                                             jbyteArray method, jbyteArray text) {
    LUA_LOCALE;
    lua_State *L = (lua_State *)(intptr_t)p;
    if (method == NULL) {
        if (!push(e, L, text)) return NULL;
        size_t size;
        const char *source = lua_tolstring(L, -1, &size);
        if (luaL_loadbufferx(L, source, size, "=host", "t") != LUA_OK) {
            fail(e, L);
            return NULL;
        }
        lua_remove(L, -2);
    } else {
        lua_getglobal(L, "kubbCall");
        if (!push(e, L, method) || !push(e, L, text)) {
            lua_settop(L, 0);
            return NULL;
        }
    }
    if (lua_pcall(L, method ? 2 : 0, 1, 0) != LUA_OK) {
        fail(e, L);
        return NULL;
    }
    size_t len;
    const char *s = lua_tolstring(L, -1, &len);
    if (!s || len > INT_MAX) {
        fail(e, L);
        return NULL;
    }
    jbyteArray output = (*e)->NewByteArray(e, (jsize)len);
    if (output) (*e)->SetByteArrayRegion(e, output, 0, (jsize)len, (const jbyte *)s);
    lua_settop(L, 0);
    return output;
}

JNIEXPORT void JNICALL ENGINE(destroy)(JNIEnv *e, jobject self, jlong p) {
    LUA_LOCALE;
    lua_close((lua_State *)(intptr_t)p);
}
