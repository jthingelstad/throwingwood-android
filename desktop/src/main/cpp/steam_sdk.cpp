// steam_port.h over the Steamworks SDK's flat API. Built only where the developer has the
// SDK (docs/STEAM.md "Build the bridge"). Nothing of the SDK is in this repository.
#include "steam_port.h"
#include <cstdio>
#include "steam/steam_api.h"
#include "steam/steam_api_flat.h"

static HSteamPipe steam_pipe;

int tw_steam_start(char *why, int size) {
    SteamErrMsg message = {0};
    if (SteamAPI_InitFlat(&message) != k_ESteamAPIInitResult_OK) {
        snprintf(why, size, "%s", message);
        return 0;
    }
    SteamAPI_ManualDispatch_Init();
    steam_pipe = SteamAPI_GetHSteamPipe();
    // Null when the running client is older than this SDK's interfaces.
    if (!SteamAPI_SteamUser_v023() || !SteamAPI_SteamFriends_v018()) {
        SteamAPI_Shutdown();
        snprintf(why, size, "The Steam client needs an update.");
        return 0;
    }
    return 1;
}

void tw_steam_stop(void) { SteamAPI_Shutdown(); }

int tw_steam_restart(uint32_t app) { return SteamAPI_RestartAppIfNecessary(app); }

void tw_steam_pump(void) {
    SteamAPI_ManualDispatch_RunFrame(steam_pipe);
    CallbackMsg_t message;
    while (SteamAPI_ManualDispatch_GetNextCallback(steam_pipe, &message))
        SteamAPI_ManualDispatch_FreeLastCallback(steam_pipe);
}

uint64_t tw_steam_user(void) { return SteamAPI_ISteamUser_GetSteamID(SteamAPI_SteamUser_v023()); }
const char *tw_steam_name(void) { return SteamAPI_ISteamFriends_GetPersonaName(SteamAPI_SteamFriends_v018()); }
