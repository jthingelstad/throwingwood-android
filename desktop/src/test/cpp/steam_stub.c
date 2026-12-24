// A Steam client that is only a script: steam_port.h for the tests, driven by SteamStub.kt.
#include <jni.h>
#include <stdio.h>
#include "steam_port.h"

#define JNI(name) Java_com_throwingwood_desktop_SteamStub_##name

static int running, relaunches, started, pumps;

int tw_steam_start(char *why, int size) {
    if (!running) { snprintf(why, size, "No Steam client"); return 0; }
    started++;
    return 1;
}
void tw_steam_stop(void) { started--; }
int tw_steam_restart(uint32_t app) { return relaunches && app == 480; }
void tw_steam_pump(void) { pumps++; }
uint64_t tw_steam_user(void) { return 76561197960287930u; }
const char *tw_steam_name(void) { return "Tall Pine \xF0\x9F\x8C\xB2"; }

JNIEXPORT void JNICALL JNI(reset)(JNIEnv *env, jobject self, jboolean run, jboolean relaunch) {
    running = run; relaunches = relaunch; started = pumps = 0;
}
JNIEXPORT jint JNICALL JNI(started)(JNIEnv *env, jobject self) { return started; }
JNIEXPORT jint JNICALL JNI(pumps)(JNIEnv *env, jobject self) { return pumps; }
