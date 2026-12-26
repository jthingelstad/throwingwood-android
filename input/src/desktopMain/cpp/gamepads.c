#include <jni.h>
#include <SDL3/SDL.h>

#define JNI(name) Java_com_throwingwood_input_Gamepads_##name

// Each event is {id, family, nanoseconds, axis?, axis or button, value}; a button's value
// is 1 down and 0 up (the up only ends a held d-pad's repeat). Removal is {id, -1}.
// Language preferences changed is {0, -2}. AWT owns the window and keyboard.
// All calls, including hotplug and shutdown, are serialized on the UI thread.
JNIEXPORT jboolean JNICALL JNI(start)(JNIEnv *env, jobject self) {
    SDL_SetHint(SDL_HINT_JOYSTICK_ALLOW_BACKGROUND_EVENTS, "1");
    if (!SDL_InitSubSystem(SDL_INIT_GAMEPAD)) {
        (*env)->ThrowNew(env, (*env)->FindClass(env,"java/lang/IllegalStateException"), SDL_GetError());
        return JNI_FALSE;
    }
    return JNI_TRUE;
}
JNIEXPORT jlong JNICALL JNI(ticks)(JNIEnv *env, jobject self) { return SDL_GetTicksNS(); }
JNIEXPORT void JNICALL JNI(stop)(JNIEnv *env, jobject self) { SDL_QuitSubSystem(SDL_INIT_GAMEPAD); }

// SDL supplies the ordered list that the JVM default locale loses. Only the
// base languages are needed for the pilot, never send the list to the service.
JNIEXPORT jobjectArray JNICALL JNI(preferredLanguages)(JNIEnv *env, jobject self) {
    int count = 0;
    SDL_Locale **locales = SDL_GetPreferredLocales(&count);
    if (!locales) return NULL;
    jclass string = (*env)->FindClass(env,"java/lang/String");
    jobjectArray result = string ? (*env)->NewObjectArray(env,count,string,NULL) : NULL;
    for (int i = 0; result && i < count; i++) {
        jstring language = (*env)->NewStringUTF(env,locales[i]->language);
        if (!language) break;
        (*env)->SetObjectArrayElement(env,result,i,language);
        (*env)->DeleteLocalRef(env,language);
        if ((*env)->ExceptionCheck(env)) break;
    }
    SDL_free(locales);
    return result;
}

JNIEXPORT jboolean JNICALL JNI(next)(JNIEnv *env, jobject self, jlongArray out) {
    SDL_Event e;
    while (SDL_PollEvent(&e)) {
        if (e.type == SDL_EVENT_LOCALE_CHANGED) {
            jlong changed[6] = {0, -2};
            (*env)->SetLongArrayRegion(env,out,0,6,changed);
            return JNI_TRUE;
        }
        bool axis = e.type == SDL_EVENT_GAMEPAD_AXIS_MOTION;
        bool up = e.type == SDL_EVENT_GAMEPAD_BUTTON_UP;
        if (e.type == SDL_EVENT_GAMEPAD_ADDED) {
            SDL_OpenGamepad(e.gdevice.which);
            continue;
        }
        if (e.type != SDL_EVENT_GAMEPAD_BUTTON_DOWN && !up && !axis && e.type != SDL_EVENT_GAMEPAD_REMOVED) continue;
        SDL_JoystickID id = e.gdevice.which;
        SDL_Gamepad *pad = SDL_GetGamepadFromID(id);
        if (e.type == SDL_EVENT_GAMEPAD_REMOVED) {
            if (pad) SDL_CloseGamepad(pad);
            jlong removed[6] = {id, -1};
            (*env)->SetLongArrayRegion(env,out,0,6,removed);
            return JNI_TRUE;
        }
        if (!pad) continue;
        SDL_GamepadType type = SDL_GetGamepadType(pad);
        int family = type >= SDL_GAMEPAD_TYPE_PS3 && type <= SDL_GAMEPAD_TYPE_PS5 ? 1 :
            type >= SDL_GAMEPAD_TYPE_NINTENDO_SWITCH_PRO && type <= SDL_GAMEPAD_TYPE_NINTENDO_SWITCH_JOYCON_PAIR ? 2 : 0;
        jlong result[6] = { id, family, e.common.timestamp, axis,
            axis ? e.gaxis.axis : e.gbutton.button, axis ? e.gaxis.value : !up };
        (*env)->SetLongArrayRegion(env,out,0,6,result);
        return JNI_TRUE;
    }
    return JNI_FALSE;
}
