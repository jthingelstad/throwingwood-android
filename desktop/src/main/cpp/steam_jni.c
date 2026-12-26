#include <jni.h>
#include <string.h>
#include "steam_port.h"

#define JNI(name) Java_com_throwingwood_desktop_SteamBridge_##name

// Text goes over as UTF-8 bytes: JNI's own strings cannot hold a name with an emoji.
static jbyteArray text(JNIEnv *env, const char *s) {
    jsize n = s ? (jsize)strlen(s) : 0;
    jbyteArray out = (*env)->NewByteArray(env, n);
    if (out && n) (*env)->SetByteArrayRegion(env, out, 0, n, (const jbyte *)s);
    return out;
}

// Null when connected, otherwise the reason.
JNIEXPORT jbyteArray JNICALL JNI(start)(JNIEnv *env, jobject self) {
    char why[1024] = "";
    return tw_steam_start(why, sizeof why) ? NULL : text(env, why);
}
JNIEXPORT void JNICALL JNI(stop)(JNIEnv *env, jobject self) { tw_steam_stop(); }
JNIEXPORT jboolean JNICALL JNI(restart)(JNIEnv *env, jobject self, jint app) { return tw_steam_restart((uint32_t)app) != 0; }
JNIEXPORT void JNICALL JNI(pump)(JNIEnv *env, jobject self) { tw_steam_pump(); }
JNIEXPORT jlong JNICALL JNI(user)(JNIEnv *env, jobject self) { return (jlong)tw_steam_user(); }
JNIEXPORT jbyteArray JNICALL JNI(name)(JNIEnv *env, jobject self) { return text(env, tw_steam_name()); }

// pads and families are arrays of TW_STEAM_PADS; the count comes back.
JNIEXPORT jint JNICALL JNI(pads)(JNIEnv *env, jobject self, jlongArray pads, jintArray families) {
    uint64_t found[TW_STEAM_PADS];
    int kinds[TW_STEAM_PADS];
    int count = tw_steam_pads(found, kinds);
    (*env)->SetLongArrayRegion(env, pads, 0, count, (const jlong *)found);
    (*env)->SetIntArrayRegion(env, families, 0, count, (const jint *)kinds);
    return count;
}

static jlong named(JNIEnv *env, jstring name, uint64_t (*find)(const char *)) {
    const char *s = (*env)->GetStringUTFChars(env, name, NULL);
    if (!s) return 0;
    jlong found = (jlong)find(s);
    (*env)->ReleaseStringUTFChars(env, name, s);
    return found;
}
JNIEXPORT jlong JNICALL JNI(set)(JNIEnv *env, jobject self, jstring name) { return named(env, name, tw_steam_set); }
JNIEXPORT jlong JNICALL JNI(digital)(JNIEnv *env, jobject self, jstring name) { return named(env, name, tw_steam_digital); }
JNIEXPORT jlong JNICALL JNI(analog)(JNIEnv *env, jobject self, jstring name) { return named(env, name, tw_steam_analog); }
JNIEXPORT void JNICALL JNI(activate)(JNIEnv *env, jobject self, jlong pad, jlong set) { tw_steam_activate((uint64_t)pad, (uint64_t)set); }
JNIEXPORT jboolean JNICALL JNI(pressed)(JNIEnv *env, jobject self, jlong pad, jlong digital) {
    return tw_steam_pressed((uint64_t)pad, (uint64_t)digital) != 0;
}
JNIEXPORT void JNICALL JNI(stick)(JNIEnv *env, jobject self, jlong pad, jlong analog, jfloatArray out) {
    jfloat at[2] = {0, 0};
    tw_steam_stick((uint64_t)pad, (uint64_t)analog, &at[0], &at[1]);
    (*env)->SetFloatArrayRegion(env, out, 0, 2, at);
}
JNIEXPORT jintArray JNICALL JNI(origins)(JNIEnv *env, jobject self, jlong pad, jlong set, jlong action, jboolean stick) {
    int found[TW_STEAM_ORIGINS];
    int count = (stick ? tw_steam_analog_origins : tw_steam_digital_origins)((uint64_t)pad, (uint64_t)set, (uint64_t)action, found);
    jintArray out = (*env)->NewIntArray(env, count);
    if (out) (*env)->SetIntArrayRegion(env, out, 0, count, (const jint *)found);
    return out;
}
JNIEXPORT jbyteArray JNICALL JNI(label)(JNIEnv *env, jobject self, jint origin) { return text(env, tw_steam_label(origin)); }
JNIEXPORT jbyteArray JNICALL JNI(picture)(JNIEnv *env, jobject self, jint origin) { return text(env, tw_steam_picture(origin)); }

JNIEXPORT jint JNICALL JNI(ticket)(JNIEnv *env, jobject self, jstring identity) {
    const char *s = (*env)->GetStringUTFChars(env, identity, NULL);
    if (!s) return 0;
    int ticket = tw_steam_ticket(s);
    (*env)->ReleaseStringUTFChars(env, identity, s);
    return ticket;
}
JNIEXPORT void JNICALL JNI(cancelTicket)(JNIEnv *env, jobject self, jint ticket) { tw_steam_ticket_cancel(ticket); }
// The next answer's bytes, empty for a refusal, with its ticket in out[0]. Null when none waits.
JNIEXPORT jbyteArray JNICALL JNI(nextTicket)(JNIEnv *env, jobject self, jintArray out) {
    uint8_t bytes[TW_STEAM_TICKET];
    int ticket = 0;
    int size = tw_steam_ticket_next(&ticket, bytes);
    if (size < 0) return NULL;
    jint number = ticket;
    (*env)->SetIntArrayRegion(env, out, 0, 1, &number);
    jbyteArray result = (*env)->NewByteArray(env, size);
    if (result && size) (*env)->SetByteArrayRegion(env, result, 0, size, (const jbyte *)bytes);
    return result;
}
