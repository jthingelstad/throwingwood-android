#include <jni.h>
#include <SDL3/SDL.h>

#define JNI(name) Java_com_throwingwood_desktop_VirtualPad_##name
JNIEXPORT jint JNICALL JNI(attach)(JNIEnv *env, jobject self) {
    SDL_VirtualJoystickDesc d;
    SDL_INIT_INTERFACE(&d);
    d.type = SDL_JOYSTICK_TYPE_GAMEPAD;
    d.naxes = SDL_GAMEPAD_AXIS_COUNT;
    d.nbuttons = SDL_GAMEPAD_BUTTON_COUNT;
    d.name = "Offline gamepad test";
    return SDL_AttachVirtualJoystick(&d);
}
JNIEXPORT jboolean JNICALL JNI(set)(JNIEnv *env, jobject self, jint id, jint button, jboolean down) {
    SDL_Joystick *stick = SDL_GetJoystickFromID(id);
    if (!stick) return false;
    if (button < 0)
        return SDL_SetJoystickVirtualAxis(stick,SDL_GAMEPAD_AXIS_RIGHT_TRIGGER,down ? 32767 : -32768);
    return SDL_SetJoystickVirtualButton(stick,button,down);
}
JNIEXPORT jboolean JNICALL JNI(tilt)(JNIEnv *env, jobject self, jint id, jint axis, jint value) {
    SDL_Joystick *stick = SDL_GetJoystickFromID(id);
    return stick && SDL_SetJoystickVirtualAxis(stick,axis,(Sint16)value);
}
JNIEXPORT void JNICALL JNI(detach)(JNIEnv *env, jobject self, jint id) {
    SDL_DetachVirtualJoystick(id);
}
