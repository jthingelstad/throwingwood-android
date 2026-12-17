// Keep the boundary byte-oriented. JNI modified UTF-8 would change non-BMP
// characters and cannot represent a NUL in arbitrary session text.
#include <jni.h>
#include <stdint.h>
#include <limits.h>
#include <time.h>
#include "lua.h"
#include "lualib.h"
#include "lauxlib.h"

#define ENGINE(name) Java_com_throwingwood_engine_Engine_##name

static int milliseconds(lua_State *L) {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    lua_pushnumber(L, ts.tv_sec * 1000.0 + ts.tv_nsec / 1e6);
    return 1;
}
static int push(JNIEnv *e, lua_State *L, jbyteArray a) {
    jsize n = (*e)->GetArrayLength(e, a);
    jbyte *bytes = (*e)->GetByteArrayElements(e, a, NULL);
    if (!bytes) return 0;
    lua_pushlstring(L, (const char *)bytes, n);
    (*e)->ReleaseByteArrayElements(e, a, bytes, JNI_ABORT);
    return 1;
}
static void fail(JNIEnv *e, lua_State *L) {
    lua_settop(L, 0);
    (*e)->ThrowNew(e, (*e)->FindClass(e, "java/lang/IllegalStateException"),
                   "Kubb engine execution failed");
}

JNIEXPORT jlong JNICALL ENGINE(create)(JNIEnv *e, jobject self) {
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
    lua_State *L = (lua_State *)(intptr_t)p;
    lua_getglobal(L, "__kubbSources");
    if (push(e, L, key) && push(e, L, text)) lua_rawset(L, -3);
    lua_settop(L, 0);
}

JNIEXPORT jbyteArray JNICALL ENGINE(invoke)(JNIEnv *e, jobject self, jlong p,
                                             jbyteArray method, jbyteArray text) {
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
    lua_close((lua_State *)(intptr_t)p);
}
