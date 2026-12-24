// The few things the desktop app asks of Steam, in our own words. steam_sdk.cpp answers
// them with the Steamworks SDK, steam_stub.c with a script for the tests (docs/STEAM.md).
// steam_jni.c is the only caller, so what CI tests against the stub is what ships.
// Every call comes from one thread at a time: main, then the UI thread.
#ifndef TW_STEAM_PORT_H
#define TW_STEAM_PORT_H
#include <stdint.h>
#ifdef __cplusplus
extern "C" {
#endif

// True once connected to a running Steam client. Otherwise `why` says what is missing.
int tw_steam_start(char *why, int size);
void tw_steam_stop(void);
// True when Steam is starting the game again itself, so that this copy must leave.
int tw_steam_restart(uint32_t app);
// Lets Steam do its work and hands over what it has finished. Call it often.
void tw_steam_pump(void);

uint64_t tw_steam_user(void);
const char *tw_steam_name(void);

// Steam Input. A pad is one controller Steam handles, an action or a set is a name in
// desktop/steam/game_actions.vdf; each is a number of Steam's, 0 when it knows none.
enum { TW_STEAM_PADS = 16, TW_STEAM_ORIGINS = 8 };
enum { TW_STEAM_XBOX, TW_STEAM_PLAYSTATION, TW_STEAM_SWITCH, TW_STEAM_DECK };
// Reads the controllers' newest state and lists them with the family each belongs to.
int tw_steam_pads(uint64_t *pads, int *families);
uint64_t tw_steam_set(const char *name);
uint64_t tw_steam_digital(const char *name);
uint64_t tw_steam_analog(const char *name);
void tw_steam_activate(uint64_t pad, uint64_t set);
int tw_steam_pressed(uint64_t pad, uint64_t digital);
// Right and up are positive. Both are 0 when the action is not in the active set.
void tw_steam_stick(uint64_t pad, uint64_t analog, float *x, float *y);
// The physical controls the player's own bindings give an action.
int tw_steam_digital_origins(uint64_t pad, uint64_t set, uint64_t digital, int *origins);
int tw_steam_analog_origins(uint64_t pad, uint64_t set, uint64_t analog, int *origins);
// What is printed on that control ("A", "R2"), and Steam's own picture of it, a PNG's path.
const char *tw_steam_label(int origin);
const char *tw_steam_picture(int origin);

// Sign-in tickets, for one web service by name. The number is 0 when Steam refuses at once;
// otherwise the answer comes in a later tw_steam_pump. Cancel every ticket once it is used.
enum { TW_STEAM_TICKET = 2560 };
int tw_steam_ticket(const char *identity);
void tw_steam_ticket_cancel(int ticket);
// The next answer: its length, 0 when Steam said no, or -1 when none is waiting.
int tw_steam_ticket_next(int *ticket, uint8_t *bytes);

#ifdef __cplusplus
}
#endif
#endif
