// A Steam client that is only a script: steam_port.h for the tests, driven by SteamStub.kt.
#include <jni.h>
#include <stdio.h>
#include <string.h>
#include "steam_port.h"

#define JNI(name) Java_com_throwingwood_desktop_SteamStub_##name

static int running, relaunches, started, pumps;

// One namespace of names, as numbers from 1: sets, actions and, as text, bindings.
enum { NAMES = 64 };
static char names[NAMES][64];
static int count;
// Until known is set Steam has not loaded the game's actions and answers 0.
static int known;
static char folder[512];
static struct { int here, family; uint64_t set; char down[NAMES + 1]; float x[NAMES + 1], y[NAMES + 1]; int bound[NAMES + 1][2]; } pads[3];

static int number(const char *name) {
    for (int i = 0; i < count; i++) if (!strcmp(names[i], name)) return i + 1;
    if (count == NAMES) return 0;
    snprintf(names[count], sizeof names[count], "%s", name);
    return ++count;
}

// Tickets are numbered from 1; each is answered in the pump after it was asked for.
enum { REFUSE_AT_ONCE, REFUSE, ACCEPT, SILENT };
static int issued, answering, cancelled, reply = ACCEPT;
static char asked[64];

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
    known = count = 0;
    memset(pads, 0, sizeof pads);
    issued = cancelled = 0;
    reply = ACCEPT;
    asked[0] = 0;
}
JNIEXPORT jint JNICALL JNI(started)(JNIEnv *env, jobject self) { return started; }
JNIEXPORT jint JNICALL JNI(pumps)(JNIEnv *env, jobject self) { return pumps; }

int tw_steam_pads(uint64_t *out, int *families) {
    int n = 0;
    for (int i = 1; i < 3; i++) if (pads[i].here) { out[n] = i; families[n++] = pads[i].family; }
    return n;
}
uint64_t tw_steam_set(const char *name) { return known ? number(name) : 0; }
uint64_t tw_steam_digital(const char *name) { return known ? number(name) : 0; }
uint64_t tw_steam_analog(const char *name) { return known ? number(name) : 0; }
void tw_steam_activate(uint64_t pad, uint64_t set) { pads[pad].set = set; }
// The test says which actions are down; as Steam does, one action goes by its name in any set.
int tw_steam_pressed(uint64_t pad, uint64_t digital) { return pads[pad].down[digital]; }
void tw_steam_stick(uint64_t pad, uint64_t analog, float *x, float *y) { *x = pads[pad].x[analog]; *y = pads[pad].y[analog]; }
static int bound(uint64_t pad, uint64_t action, int *out) {
    int n = 0;
    for (int i = 0; i < 2; i++) if (pads[pad].bound[action][i]) out[n++] = pads[pad].bound[action][i];
    return n;
}
int tw_steam_digital_origins(uint64_t pad, uint64_t set, uint64_t digital, int *out) { return bound(pad, digital, out); }
int tw_steam_analog_origins(uint64_t pad, uint64_t set, uint64_t analog, int *out) { return bound(pad, analog, out); }
const char *tw_steam_label(int origin) { return names[origin - 1]; }
const char *tw_steam_picture(int origin) {
    static char path[600];
    if (!folder[0]) return NULL;
    snprintf(path, sizeof path, "%s/%s.png", folder, names[origin - 1]);
    return path;
}

static int named(JNIEnv *env, jstring name) {
    const char *s = (*env)->GetStringUTFChars(env, name, NULL);
    int n = number(s);
    (*env)->ReleaseStringUTFChars(env, name, s);
    return n;
}
JNIEXPORT void JNICALL JNI(know)(JNIEnv *env, jobject self, jstring pictures) {
    known = 1;
    folder[0] = 0;
    if (pictures) {
        const char *s = (*env)->GetStringUTFChars(env, pictures, NULL);
        snprintf(folder, sizeof folder, "%s", s);
        (*env)->ReleaseStringUTFChars(env, pictures, s);
    }
}
JNIEXPORT void JNICALL JNI(connect)(JNIEnv *env, jobject self, jint pad, jint family, jboolean here) {
    pads[pad].here = here; pads[pad].family = family;
}
JNIEXPORT void JNICALL JNI(press)(JNIEnv *env, jobject self, jint pad, jstring action, jboolean down) {
    pads[pad].down[named(env, action)] = down;
}
JNIEXPORT void JNICALL JNI(tilt)(JNIEnv *env, jobject self, jint pad, jstring action, jfloat x, jfloat y) {
    int n = named(env, action);
    pads[pad].x[n] = x; pads[pad].y[n] = y;
}
JNIEXPORT void JNICALL JNI(bind)(JNIEnv *env, jobject self, jint pad, jstring action, jstring first, jstring second) {
    int n = named(env, action);
    pads[pad].bound[n][0] = named(env, first);
    pads[pad].bound[n][1] = second ? named(env, second) : 0;
}
JNIEXPORT jstring JNICALL JNI(active)(JNIEnv *env, jobject self, jint pad) {
    return (*env)->NewStringUTF(env, pads[pad].set ? names[pads[pad].set - 1] : "");
}

int tw_steam_ticket(const char *identity) {
    if (reply == REFUSE_AT_ONCE) return 0;
    snprintf(asked, sizeof asked, "%s", identity);
    answering = 0;
    return ++issued;
}
void tw_steam_ticket_cancel(int ticket) { cancelled |= 1 << ticket; }
int tw_steam_ticket_next(int *ticket, uint8_t *bytes) {
    if (!issued || answering == issued || reply == SILENT) return -1;
    *ticket = answering = issued;
    if (reply == REFUSE) return 0;
    bytes[0] = 0x0a; bytes[1] = 0xff; bytes[2] = (uint8_t)issued;
    return 3;
}
JNIEXPORT void JNICALL JNI(tickets)(JNIEnv *env, jobject self, jint how) { reply = how; }
JNIEXPORT jstring JNICALL JNI(asked)(JNIEnv *env, jobject self) { return (*env)->NewStringUTF(env, asked); }
JNIEXPORT jboolean JNICALL JNI(cancelled)(JNIEnv *env, jobject self, jint ticket) { return cancelled >> ticket & 1; }
