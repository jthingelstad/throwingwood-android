// steam_port.h over the Steamworks SDK's flat API. Built only where the developer has the
// SDK (docs/STEAM.md "Build the bridge"). Nothing of the SDK is in this repository.
#include "steam_port.h"
#include <cstdio>
#include <cstring>
#include "steam/steam_api.h"
#include "steam/isteaminput.h"
#include "steam/steam_api_flat.h"

static HSteamPipe steam_pipe;
static ISteamInput *input() { return SteamAPI_SteamInput_v007(); }

int tw_steam_start(char *why, int size) {
    SteamErrMsg message = {0};
    if (SteamAPI_InitFlat(&message) != k_ESteamAPIInitResult_OK) {
        snprintf(why, size, "%s", message);
        return 0;
    }
    SteamAPI_ManualDispatch_Init();
    steam_pipe = SteamAPI_GetHSteamPipe();
    // Null when the running client is older than this SDK's interfaces.
    if (!SteamAPI_SteamUser_v023() || !SteamAPI_SteamFriends_v018() || !input()) {
        SteamAPI_Shutdown();
        snprintf(why, size, "The Steam client needs an update.");
        return 0;
    }
    // tw_steam_pads runs Steam Input's frames, right before it reads them.
    SteamAPI_ISteamInput_Init(input(), true);
    return 1;
}

void tw_steam_stop(void) {
    SteamAPI_ISteamInput_Shutdown(input());
    SteamAPI_Shutdown();
}

int tw_steam_restart(uint32_t app) { return SteamAPI_RestartAppIfNecessary(app); }

// Answers the game has not read yet. It reads them right after every pump and asks for one
// ticket at a time, so the oldest is only ever dropped when nobody is reading.
static GetTicketForWebApiResponse_t answers[4];
static int answered;

int tw_steam_ticket(const char *identity) {
    return (int)SteamAPI_ISteamUser_GetAuthTicketForWebApi(SteamAPI_SteamUser_v023(), identity);
}
void tw_steam_ticket_cancel(int ticket) {
    SteamAPI_ISteamUser_CancelAuthTicket(SteamAPI_SteamUser_v023(), (HAuthTicket)ticket);
}
int tw_steam_ticket_next(int *ticket, uint8_t *bytes) {
    if (!answered) return -1;
    const GetTicketForWebApiResponse_t &a = answers[0];
    int size = a.m_eResult == k_EResultOK && a.m_cubTicket > 0 && a.m_cubTicket <= TW_STEAM_TICKET ? a.m_cubTicket : 0;
    *ticket = (int)a.m_hAuthTicket;
    memcpy(bytes, a.m_rgubTicket, size);
    memmove(answers, answers + 1, --answered * sizeof *answers);
    return size;
}
static_assert(GetTicketForWebApiResponse_t::k_nCubTicketMaxLength <= TW_STEAM_TICKET, "steam_port.h's ticket is too small");

static void keep(const GetTicketForWebApiResponse_t *answer) {
    if (answered == 4) memmove(answers, answers + 1, --answered * sizeof *answers);
    answers[answered++] = *answer;
}

void tw_steam_pump(void) {
    SteamAPI_ManualDispatch_RunFrame(steam_pipe);
    CallbackMsg_t message;
    while (SteamAPI_ManualDispatch_GetNextCallback(steam_pipe, &message)) {
        if (message.m_iCallback == GetTicketForWebApiResponse_t::k_iCallback)
            keep((const GetTicketForWebApiResponse_t *)message.m_pubParam);
        SteamAPI_ManualDispatch_FreeLastCallback(steam_pipe);
    }
}

uint64_t tw_steam_user(void) { return SteamAPI_ISteamUser_GetSteamID(SteamAPI_SteamUser_v023()); }
const char *tw_steam_name(void) { return SteamAPI_ISteamFriends_GetPersonaName(SteamAPI_SteamFriends_v018()); }

static int family(ESteamInputType type) {
    switch (type) {
        case k_ESteamInputType_PS3Controller:
        case k_ESteamInputType_PS4Controller:
        case k_ESteamInputType_PS5Controller: return TW_STEAM_PLAYSTATION;
        case k_ESteamInputType_SwitchJoyConPair:
        case k_ESteamInputType_SwitchJoyConSingle:
        case k_ESteamInputType_SwitchProController:
        case k_ESteamInputType_Switch2ProController: return TW_STEAM_SWITCH;
        // The 2026 Steam Controller is labelled as the Deck is.
        case k_ESteamInputType_SteamDeckController:
        case k_ESteamInputType_SteamController2026: return TW_STEAM_DECK;
        default: return TW_STEAM_XBOX;
    }
}

int tw_steam_pads(uint64_t *pads, int *families) {
    InputHandle_t handles[STEAM_INPUT_MAX_COUNT];
    SteamAPI_ISteamInput_RunFrame(input(), true);
    int count = SteamAPI_ISteamInput_GetConnectedControllers(input(), handles);
    for (int i = 0; i < count; i++) {
        pads[i] = handles[i];
        families[i] = family(SteamAPI_ISteamInput_GetInputTypeForHandle(input(), handles[i]));
    }
    return count;
}
static_assert(STEAM_INPUT_MAX_COUNT <= TW_STEAM_PADS && STEAM_INPUT_MAX_ORIGINS <= TW_STEAM_ORIGINS, "steam_port.h's arrays are too small");

uint64_t tw_steam_set(const char *name) { return SteamAPI_ISteamInput_GetActionSetHandle(input(), name); }
uint64_t tw_steam_digital(const char *name) { return SteamAPI_ISteamInput_GetDigitalActionHandle(input(), name); }
uint64_t tw_steam_analog(const char *name) { return SteamAPI_ISteamInput_GetAnalogActionHandle(input(), name); }
void tw_steam_activate(uint64_t pad, uint64_t set) { SteamAPI_ISteamInput_ActivateActionSet(input(), pad, set); }

int tw_steam_pressed(uint64_t pad, uint64_t digital) {
    InputDigitalActionData_t data = SteamAPI_ISteamInput_GetDigitalActionData(input(), pad, digital);
    return data.bActive && data.bState;
}
void tw_steam_stick(uint64_t pad, uint64_t analog, float *x, float *y) {
    InputAnalogActionData_t data = SteamAPI_ISteamInput_GetAnalogActionData(input(), pad, analog);
    *x = data.bActive ? data.x : 0;
    *y = data.bActive ? data.y : 0;
}

static int copy(const EInputActionOrigin *from, int count, int *to) {
    for (int i = 0; i < count; i++) to[i] = from[i];
    return count;
}
int tw_steam_digital_origins(uint64_t pad, uint64_t set, uint64_t digital, int *origins) {
    EInputActionOrigin found[STEAM_INPUT_MAX_ORIGINS];
    return copy(found, SteamAPI_ISteamInput_GetDigitalActionOrigins(input(), pad, set, digital, found), origins);
}
int tw_steam_analog_origins(uint64_t pad, uint64_t set, uint64_t analog, int *origins) {
    EInputActionOrigin found[STEAM_INPUT_MAX_ORIGINS];
    return copy(found, SteamAPI_ISteamInput_GetAnalogActionOrigins(input(), pad, set, analog, found), origins);
}

// The short labels Glyphs (Actions.kt) uses, for the controls a default binding or a
// likely rebinding names. Null for the rest.
#define IS(name) case k_EInputActionOrigin_##name:
static const char *printed(EInputActionOrigin origin) {
    switch (origin) {
        IS(XBox360_A) IS(XBoxOne_A) IS(SteamController_A) IS(SteamDeck_A) IS(SteamController2026_A) IS(Switch_A) IS(Switch2_A) return "A";
        IS(XBox360_B) IS(XBoxOne_B) IS(SteamController_B) IS(SteamDeck_B) IS(SteamController2026_B) IS(Switch_B) IS(Switch2_B) return "B";
        IS(XBox360_X) IS(XBoxOne_X) IS(SteamController_X) IS(SteamDeck_X) IS(SteamController2026_X) IS(Switch_X) IS(Switch2_X) return "X";
        IS(XBox360_Y) IS(XBoxOne_Y) IS(SteamController_Y) IS(SteamDeck_Y) IS(SteamController2026_Y) IS(Switch_Y) IS(Switch2_Y) return "Y";
        IS(PS4_X) IS(PS5_X) return "\u00D7";
        IS(PS4_Circle) IS(PS5_Circle) return "\u25CB";
        IS(PS4_Triangle) IS(PS5_Triangle) return "\u25B3";
        IS(PS4_Square) IS(PS5_Square) return "\u25A1";
        IS(XBox360_LeftBumper) IS(XBoxOne_LeftBumper) IS(SteamController_LeftBumper) return "LB";
        IS(XBox360_RightBumper) IS(XBoxOne_RightBumper) IS(SteamController_RightBumper) return "RB";
        IS(PS4_LeftBumper) IS(PS5_LeftBumper) IS(SteamDeck_L1) IS(SteamController2026_L1) return "L1";
        IS(PS4_RightBumper) IS(PS5_RightBumper) IS(SteamDeck_R1) IS(SteamController2026_R1) return "R1";
        IS(Switch_LeftBumper) IS(Switch2_LeftBumper) return "L";
        IS(Switch_RightBumper) IS(Switch2_RightBumper) return "R";
        IS(XBox360_LeftTrigger_Pull) IS(XBox360_LeftTrigger_Click) IS(XBoxOne_LeftTrigger_Pull) IS(XBoxOne_LeftTrigger_Click)
        IS(SteamController_LeftTrigger_Pull) IS(SteamController_LeftTrigger_Click) return "LT";
        IS(XBox360_RightTrigger_Pull) IS(XBox360_RightTrigger_Click) IS(XBoxOne_RightTrigger_Pull) IS(XBoxOne_RightTrigger_Click)
        IS(SteamController_RightTrigger_Pull) IS(SteamController_RightTrigger_Click) return "RT";
        IS(PS4_LeftTrigger_Pull) IS(PS4_LeftTrigger_Click) IS(PS5_LeftTrigger_Pull) IS(PS5_LeftTrigger_Click)
        IS(SteamDeck_L2) IS(SteamDeck_L2_SoftPull) IS(SteamController2026_L2) IS(SteamController2026_L2_SoftPull) return "L2";
        IS(PS4_RightTrigger_Pull) IS(PS4_RightTrigger_Click) IS(PS5_RightTrigger_Pull) IS(PS5_RightTrigger_Click)
        IS(SteamDeck_R2) IS(SteamDeck_R2_SoftPull) IS(SteamController2026_R2) IS(SteamController2026_R2_SoftPull) return "R2";
        IS(Switch_LeftTrigger_Pull) IS(Switch_LeftTrigger_Click) IS(Switch2_LeftTrigger_Pull) IS(Switch2_LeftTrigger_Click) return "ZL";
        IS(Switch_RightTrigger_Pull) IS(Switch_RightTrigger_Click) IS(Switch2_RightTrigger_Pull) IS(Switch2_RightTrigger_Click) return "ZR";
        IS(XBox360_Start) IS(XBoxOne_Menu) IS(SteamController_Start) IS(PS4_Options) IS(PS5_Option)
        IS(SteamDeck_Menu) IS(SteamController2026_Menu) return "\u2630";
        IS(Switch_Plus) IS(Switch2_Plus) return "+";
        IS(SteamDeck_L4) IS(SteamController2026_L4) return "L4";
        IS(SteamDeck_R4) IS(SteamController2026_R4) return "R4";
        IS(SteamDeck_L5) IS(SteamController2026_L5) return "L5";
        IS(SteamDeck_R5) IS(SteamController2026_R5) return "R5";
        default: return nullptr;
    }
}

const char *tw_steam_label(int number) {
    EInputActionOrigin origin = (EInputActionOrigin)number;
    if (const char *label = printed(origin)) return label;
    // A controller newer than this SDK, as the nearest one it knows; then Steam's own words.
    EInputActionOrigin known = SteamAPI_ISteamInput_TranslateActionOrigin(input(), k_ESteamInputType_Unknown, origin);
    if (const char *label = printed(known)) return label;
    return SteamAPI_ISteamInput_GetStringForActionOrigin(input(), origin);
}
const char *tw_steam_picture(int origin) {
    // White detail on nothing, for the dark plate the hints sit on.
    return SteamAPI_ISteamInput_GetGlyphPNGForActionOrigin(input(), (EInputActionOrigin)origin,
        k_ESteamInputGlyphSize_Medium, ESteamInputGlyphStyle_Knockout);
}
