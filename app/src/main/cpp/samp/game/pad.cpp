#include <atomic>
#include <cmath>
#include "../main.h"
#include "game.h"
#include "Timer.h"
#include "../net/netgame.h"
#include "../gui/gui.h"
#include "../vendor/armhook/patch.h"
#include "World.h"

extern UI* pUI;
extern CGame* pGame;
extern CNetGame* pNetGame;

extern uint8_t byteCurPlayer;
extern uintptr_t dwCurPlayerActor;

PAD_KEYS LocalPlayerKeys;
PAD_KEYS RemotePlayerKeys[PLAYER_PED_SLOTS];

uint16_t(*CPad__GetPedWalkLeftRight)(uintptr_t thiz);
uint16_t CPad__GetPedWalkLeftRight_hook(uintptr_t thiz)
{
	if (CWorld::PlayerInFocus)
	{
		// Remote player
		uint16_t dwResult = RemotePlayerKeys[byteCurPlayer].wKeyLR;
		if ((dwResult == 0xFF80 || dwResult == 0x80) &&
			RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_WALK])
		{
			dwResult = 0x20;
		}
		return dwResult;
	}
	else
	{
		// Local player
		LocalPlayerKeys.wKeyLR = CPad__GetPedWalkLeftRight(thiz);
		return LocalPlayerKeys.wKeyLR;
	}
}

uint16_t(*CPad__GetPedWalkUpDown)(uintptr_t thiz);
uint16_t CPad__GetPedWalkUpDown_hook(uintptr_t thiz)
{
	if (CWorld::PlayerInFocus)
	{
		// Remote player
		uint16_t dwResult = RemotePlayerKeys[byteCurPlayer].wKeyUD;
		if ((dwResult == 0xFF80 || dwResult == 0x80) &&
			RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_WALK])
		{
			dwResult = 0x20;
		}
		return dwResult;
	}
	else
	{
		// Local player
		LocalPlayerKeys.wKeyUD = CPad__GetPedWalkUpDown(thiz);
		return LocalPlayerKeys.wKeyUD;
	}
}

uint32_t(*CPad__GetSprint)(uintptr_t thiz, uint32_t unk);
uint32_t CPad__GetSprint_hook(uintptr_t thiz, uint32_t unk)
{
	if (CWorld::PlayerInFocus)
	{
		return RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_SPRINT];
	}
	else
	{
		LocalPlayerKeys.bKeys[ePadKeys::KEY_SPRINT] = CPad__GetSprint(thiz, unk);
		return LocalPlayerKeys.bKeys[ePadKeys::KEY_SPRINT];
	}
}

uint32_t(*CPad__JumpJustDown)(uintptr_t thiz);
uint32_t CPad__JumpJustDown_hook(uintptr_t thiz)
{
	if (CWorld::PlayerInFocus)
	{
		if (!RemotePlayerKeys[byteCurPlayer].bIgnoreJump &&
			RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_JUMP] &&
			!RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_HANDBRAKE])
		{
			RemotePlayerKeys[byteCurPlayer].bIgnoreJump = true;
			return RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_JUMP];
		}

		return 0;
	}
	else
	{
		LocalPlayerKeys.bKeys[ePadKeys::KEY_JUMP] = CPad__JumpJustDown(thiz);
		return LocalPlayerKeys.bKeys[ePadKeys::KEY_JUMP];
	}
}

uint32_t(*CPad__GetJump)(uintptr_t thiz);
uint32_t CPad__GetJump_hook(uintptr_t thiz)
{
	if (CWorld::PlayerInFocus)
	{
		if (RemotePlayerKeys[byteCurPlayer].bIgnoreJump) return 0;
		return RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_JUMP];
	}
	else
	{
		LocalPlayerKeys.bKeys[ePadKeys::KEY_JUMP] = CPad__GetJump(thiz);
		return LocalPlayerKeys.bKeys[ePadKeys::KEY_JUMP];
	}
}

uint32_t(*CPad__GetAutoClimb)(uintptr_t thiz);
uint32_t CPad__GetAutoClimb_hook(uintptr_t thiz)
{
	if (CWorld::PlayerInFocus)
	{
		return RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_JUMP];
	}
	else
	{
		LocalPlayerKeys.bKeys[ePadKeys::KEY_JUMP] = CPad__GetAutoClimb(thiz);
		return LocalPlayerKeys.bKeys[ePadKeys::KEY_JUMP];
	}
}

uint32_t(*CPad__GetAbortClimb)(uintptr_t thiz);
uint32_t CPad__GetAbortClimb_hook(uintptr_t thiz)
{
	if (CWorld::PlayerInFocus)
	{
		return RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_SECONDARY_ATTACK];
	}
	else
	{
		LocalPlayerKeys.bKeys[ePadKeys::KEY_SECONDARY_ATTACK] = CPad__GetAbortClimb(thiz);
		return LocalPlayerKeys.bKeys[ePadKeys::KEY_SECONDARY_ATTACK];
	}
}

uint32_t(*CPad__DiveJustDown)();
uint32_t CPad__DiveJustDown_hook()
{
	if (CWorld::PlayerInFocus)
	{
		// remote player
		return RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_FIRE];
	}
	else
	{
		LocalPlayerKeys.bKeys[ePadKeys::KEY_FIRE] = CPad__DiveJustDown();
		return LocalPlayerKeys.bKeys[ePadKeys::KEY_FIRE];
	}
}

uint32_t(*CPad__SwimJumpJustDown)(uintptr_t thiz);
uint32_t CPad__SwimJumpJustDown_hook(uintptr_t thiz)
{
	if (CWorld::PlayerInFocus)
	{
		return RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_JUMP];
	}
	else
	{
		LocalPlayerKeys.bKeys[ePadKeys::KEY_JUMP] = CPad__SwimJumpJustDown(thiz);
		return LocalPlayerKeys.bKeys[ePadKeys::KEY_JUMP];
	}
}

uint32_t(*CPad__DuckJustDown)(uintptr_t thiz, int unk);
uint32_t CPad__DuckJustDown_hook(uintptr_t thiz, int unk)
{
	if (CWorld::PlayerInFocus)
	{
		return 0;
	}
	else
	{
		return CPad__DuckJustDown(thiz, unk);
	}
}

uint32_t(*CPad__MeleeAttackJustDown)(uintptr_t thiz);
uint32_t CPad__MeleeAttackJustDown_hook(uintptr_t thiz)
{
	/*
		0 - �� ����
		1 - ������� ���� (���)
		2 - ������� ���� (��� + F)
	*/

	if (CWorld::PlayerInFocus)
	{
		if (RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_HANDBRAKE] &&
			RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_SECONDARY_ATTACK])
			return 2;

		return RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_FIRE];
	}
	else
	{
		uint32_t dwResult = CPad__MeleeAttackJustDown(thiz);
		//LocalPlayerKeys.bKeys[ePadKeys::KEY_HANDBRAKE] = true;

		//if(dwResult == 2) 
		//{
		//	LocalPlayerKeys.bKeys[ePadKeys::KEY_SECONDARY_ATTACK] = true;
		//}
		//else if(dwResult == 1)
		//{
		LocalPlayerKeys.bKeys[ePadKeys::KEY_FIRE] = dwResult;
		//	LocalPlayerKeys.bKeys[ePadKeys::KEY_HANDBRAKE] = false;
		//}

		return dwResult;
	}
}

uint32_t(*CPad__GetBlock)(uintptr_t thiz);
uint32_t CPad__GetBlock_hook(uintptr_t thiz)
{
	if (CWorld::PlayerInFocus)
	{
		if (RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_JUMP] &&
			RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_HANDBRAKE])
			return 1;

		return 0;
	}
	else
	{
		return CPad__GetBlock(thiz);
	}
}

int16_t(*CPad__GetSteeringLeftRight)(uintptr_t thiz);
int16_t CPad__GetSteeringLeftRight_hook(uintptr_t thiz)
{
	if (CWorld::PlayerInFocus)
	{
		return (int16_t)RemotePlayerKeys[byteCurPlayer].wKeyLR;
	}
	else
	{
		int16_t raw = CPad__GetSteeringLeftRight(thiz);
		// Smooth progressive, speed-sensitive steering so cars feel responsive & planted instead of stiff/twitchy
		static float s_smoothSteer = 0.0f;
		float target = static_cast<float>(raw);
		CPlayerPed* pPlayerPed = pGame ? pGame->FindPlayerPed() : nullptr;
		if (pPlayerPed && pPlayerPed->IsInVehicle() && !pPlayerPed->IsAPassenger())
		{
			CVehicleGTA* pVeh = pPlayerPed->GetGtaVehicle();
			float speedKmh = 0.0f;
			if (pVeh) {
				CVector& v = pVeh->GetMoveSpeed();
				speedKmh = sqrtf(v.x * v.x + v.y * v.y + v.z * v.z) * 180.0f;
			}
			// Keep 100% lock below 50 km/h; smoothly ease max lock at highway speeds (min 72%)
			float speedScale = 1.0f;
			if (speedKmh > 50.0f) {
				float t = (speedKmh - 50.0f) / 140.0f;
				if (t > 1.0f) t = 1.0f;
				speedScale = 1.0f - 0.28f * t;
			}
			target *= speedScale;

			float dt = CTimer::ms_fTimeStep * 0.02f;
			if (dt < 0.005f) dt = 0.005f;
			if (dt > 0.05f) dt = 0.05f;
			// Faster return-to-center / counter-steer than turn-in for crisp drift recovery
			bool centering = (fabsf(target) < fabsf(s_smoothSteer)) || (target * s_smoothSteer < 0.0f);
			float rate = centering ? 18.0f : 11.5f;
			float alpha = 1.0f - expf(-rate * dt);
			s_smoothSteer += (target - s_smoothSteer) * alpha;
			if (fabsf(raw) == 0 && fabsf(s_smoothSteer) < 2.0f) s_smoothSteer = 0.0f;

			int16_t out = static_cast<int16_t>(s_smoothSteer);
			LocalPlayerKeys.wKeyLR = static_cast<uint16_t>(out);
			return out;
		}
		s_smoothSteer = 0.0f;
		LocalPlayerKeys.wKeyLR = static_cast<uint16_t>(raw);
		return raw;
	}
}

uint16_t(*CPad__GetSteeringUpDown)(uintptr_t thiz);
uint16_t CPad__GetSteeringUpDown_hook(uintptr_t thiz)
{
	if (CWorld::PlayerInFocus)
	{
		// remote player
		return RemotePlayerKeys[byteCurPlayer].wKeyUD;
	}
	else
	{
		// local player
		LocalPlayerKeys.wKeyUD = CPad__GetSteeringUpDown(thiz);
		return LocalPlayerKeys.wKeyUD;
	}
}

uint16_t(*CPad__GetAccelerate)(uintptr_t thiz);
uint16_t CPad__GetAccelerate_hook(uintptr_t thiz)
{
	if (CWorld::PlayerInFocus)
	{
		// remote player
		return RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_SPRINT] ? 0xFF : 0x00;
	}
	else
	{
		// local player
		CPlayerPed* pPlayerPed = pGame->FindPlayerPed();
		if (pPlayerPed)
		{
			if (!pPlayerPed->IsInVehicle() || pPlayerPed->IsAPassenger())
				return 0;
		}

		// local player
		uint16_t wAccelerate = CPad__GetAccelerate(thiz);
		LocalPlayerKeys.bKeys[ePadKeys::KEY_SPRINT] = wAccelerate;
		if (wAccelerate == 0xFF)
		{
			if (pPlayerPed)
			{
                CVehicleGTA* pGtaVehicle = pPlayerPed->GetGtaVehicle();
				if (pGtaVehicle)
				{
					if (pGtaVehicle->m_nVehicleFlags.bEngineOn == 0)
					{
						wAccelerate = 0;
					}
				}
			}
		}

		return wAccelerate;
	}
}

uint16_t(*CPad__GetBrake)(uintptr_t thiz);
uint16_t CPad__GetBrake_hook(uintptr_t thiz)
{
	if (CWorld::PlayerInFocus)
	{
		// remote player
		return RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_JUMP] ? 0xFF : 0x00;
	}
	else
	{
        CPlayerPed* pPlayerPed = pGame->FindPlayerPed();
        if (pPlayerPed)
        {
            if (!pPlayerPed->IsInVehicle() || pPlayerPed->IsAPassenger())
                return 0;
        }

		// local player
		uint16_t wBrake = CPad__GetBrake(thiz);
		LocalPlayerKeys.bKeys[ePadKeys::KEY_JUMP] = wBrake;
        if (wBrake == 0xFF)
        {
            if (pPlayerPed)
            {
                CVehicleGTA* pGtaVehicle = pPlayerPed->GetGtaVehicle();
                if (pGtaVehicle && pGtaVehicle->m_nVehicleFlags.bEngineOn == 0)
                {
                    // Allow braking while rolling forward with engine off; only block reverse throttle at rest
                    CVector& v = pGtaVehicle->GetMoveSpeed();
                    float spd = sqrtf(v.x * v.x + v.y * v.y);
                    if (spd < 0.04f) {
                        wBrake = 0;
                    }
                }
            }
        }
		return wBrake;
	}
}

uint32_t(*CPad__GetHandBrake)(uintptr_t thiz);
uint32_t CPad__GetHandBrake_hook(uintptr_t thiz)
{
	if (CWorld::PlayerInFocus)
	{
		// remote player
		return RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_HANDBRAKE] ? 0xFF : 0x00;
	}
	else
	{
		// local player
		uint32_t handBrake = CPad__GetHandBrake(thiz);
		LocalPlayerKeys.bKeys[ePadKeys::KEY_HANDBRAKE] = handBrake;
		return handBrake;
	}
}

uint32_t(*CPad__GetHorn)(uintptr_t thiz);
uint32_t CPad__GetHorn_hook(uintptr_t thiz)
{
	if (CWorld::PlayerInFocus)
	{
		// remote player
		return RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_CROUCH];
	}
	else
	{
		// local player
		uint32_t horn = CPad__GetHorn(thiz);
		//Log("horn: %d", horn);
		LocalPlayerKeys.bKeys[ePadKeys::KEY_CROUCH] = CPad__GetHorn(thiz);
		return LocalPlayerKeys.bKeys[ePadKeys::KEY_CROUCH];
	}
}

/*extern bool g_bLockEnterVehicleWidget;
extern bool g_bForceEnterVehicle;
uint32_t(*CPad__ExitVehicleJustDown)(uintptr_t thiz, int a2, uintptr_t vehicle, int a4, uintptr_t vec);
uint32_t CPad__ExitVehicleJustDown_hook(uintptr_t thiz, int a2, uintptr_t vehicle, int a4, uintptr_t vec)
{
	int result = CPad__ExitVehicleJustDown(thiz, a2, vehicle, a4, vec);

	if (g_bForceEnterVehicle)
	{
		g_bForceEnterVehicle = false;
		return true;
	}

	if (g_bLockEnterVehicleWidget) return false;

	return result;
}
*/

uint32_t(*CPad__ExitVehicleJustDown)(uintptr_t thiz, int a2, uintptr_t vehicle, int a4, uintptr_t vec);
uint32_t CPad__ExitVehicleJustDown_hook(uintptr_t thiz, int a2, uintptr_t vehicle, int a4, uintptr_t vec)
{
	static uint32_t dwPassengerEnterExit = GetTickCount();

	if (GetTickCount() - dwPassengerEnterExit < 1000)
		return 0;

	if (pNetGame)
	{
		CPlayerPool* pPlayerPool = pNetGame->GetPlayerPool();
		if (pPlayerPool)
		{
			CLocalPlayer* pLocalPlayer = pPlayerPool->GetLocalPlayer();
			if (pLocalPlayer) {
				if (pLocalPlayer->HandlePassengerEntry())
				{
					dwPassengerEnterExit = GetTickCount();
					return 0;
				}
			}
		}
	}

	return CPad__ExitVehicleJustDown(thiz, a2, vehicle, a4, vec);
}

uint32_t(*CPad__GetExitVehicle)(uintptr_t thiz);
uint32_t CPad__GetExitVehicle_hook(uintptr_t thiz)
{
    return 0;
}


/* Weapons */

static std::atomic<bool> g_bAimToggled{false};
static std::atomic<bool> g_bAimEnterPulse{false};
static std::atomic<bool> g_bAimPendingClear{false};
static std::atomic<bool> g_bAllowClearAim{false};
static std::atomic<int> g_iAimExitFrames{0};
static std::atomic<int> g_iAimReenterCooldown{0};

static bool IsLocalAimable()
{
    if (!pGame) return false;
    CPlayerPed* ped = pGame->FindPlayerPed();
    if (!ped || !ped->m_pPed || ped->IsInVehicle()) return false;
    CWeapon* slot = ped->GetCurrentWeaponSlot();
    if (!slot) return false;
    int w = static_cast<int>(slot->dwType);
    return (w >= 22 && w <= 38) || w == 43;
}

void SetAimToggleState(bool enabled)
{
    if (enabled && IsLocalAimable())
    {
        g_bAimPendingClear.store(false);
        g_iAimExitFrames.store(0);
        g_iAimReenterCooldown.store(0);
        g_bAimToggled.store(true);
        g_bAimEnterPulse.store(true);
    }
    else
    {
        g_bAimEnterPulse.store(false);
        g_iAimReenterCooldown.store(0);
        g_bAimToggled.store(false);
        g_iAimExitFrames.store(10);
        g_bAimPendingClear.store(true);
    }
}

bool IsAimToggleActive()
{
    if (g_bAimToggled.load() && !IsLocalAimable())
    {
        g_bAimToggled.store(false);
        g_bAimEnterPulse.store(false);
        g_iAimExitFrames.store(6);
        g_bAimPendingClear.store(true);
        return false;
    }
    return g_bAimToggled.load();
}

bool ShouldHideFireButtons()
{
    return IsLocalAimable() && !g_bAimToggled.load();
}

static void ClearLocalFreeAimFlag(CPedGTA* pPed)
{
#if !VER_x32
    if (!pPed) return;
    uintptr_t pPlayerData = *reinterpret_cast<uintptr_t*>(reinterpret_cast<uintptr_t>(pPed) + 0x540);
    if (!pPlayerData) return;
    uint8_t* pFlags = reinterpret_cast<uint8_t*>(pPlayerData + 0x48);
    *pFlags &= static_cast<uint8_t>(~0x08u); // CPlayerPedData::m_bFreeAiming
#else
    (void)pPed;
#endif
}

static uintptr_t GetLocalUseGunTask(CPedGTA* pPed)
{
#if !VER_x32
    if (!pPed) return 0;
    uintptr_t pIntell = *reinterpret_cast<uintptr_t*>(reinterpret_cast<uintptr_t>(pPed) + 0x538);
    if (!pIntell) return 0;
    return CHook::CallFunction<uintptr_t>(g_libGTASA + 0x5BCB80, pIntell); // CPedIntelligence::GetTaskUseGun
#else
    (void)pPed;
    return 0;
#endif
}

static bool (*CTaskSimpleUseGun__PlayerPassiveControlGun_orig)(uintptr_t thiz);
static bool CTaskSimpleUseGun__PlayerPassiveControlGun_hook(uintptr_t thiz)
{
#if !VER_x32
    if (g_bAimToggled.load() && IsLocalAimable() && pGame)
    {
        CPlayerPed* ped = pGame->FindPlayerPed();
        if (ped && ped->m_pPed && GetLocalUseGunTask(ped->m_pPed) == thiz)
        {
            // Prevent GTA from writing eGunCommand::END_LEISURE (6) after releasing a single tap shot!
            int8_t* pNextCmd = reinterpret_cast<int8_t*>(thiz + 0x17);
            if (*pNextCmd <= 0 || *pNextCmd == 6 || *pNextCmd == 7)
            {
                *pNextCmd = 1; // eGunCommand::AIM
            }
            return true;
        }
    }
#endif
    return CTaskSimpleUseGun__PlayerPassiveControlGun_orig(thiz);
}

static bool (*CTaskSimpleUseGun__ControlGun_orig)(uintptr_t thiz, CPedGTA* pPed, CEntityGTA* pTarget, int8_t nCommand);
static bool CTaskSimpleUseGun__ControlGun_hook(uintptr_t thiz, CPedGTA* pPed, CEntityGTA* pTarget, int8_t nCommand)
{
#if !VER_x32
    if (!g_bAllowClearAim.load() && g_bAimToggled.load() && IsLocalAimable() && pPed == GamePool_FindPlayerPed())
    {
        // Keep aim locked instead of letting walk/idle branches send END_LEISURE (6) or END_NOW (7)
        if (nCommand == 6 || nCommand == 7)
        {
            nCommand = 1; // eGunCommand::AIM
        }
    }
#endif
    return CTaskSimpleUseGun__ControlGun_orig(thiz, pPed, pTarget, nCommand);
}

static void (*CCamera__ClearPlayerWeaponMode_orig)(uintptr_t thiz);
static void CCamera__ClearPlayerWeaponMode_hook(uintptr_t thiz)
{
    if (!g_bAllowClearAim.load() && g_bAimToggled.load() && IsLocalAimable())
    {
        return; // Keep aim locked while aim toggle button is active
    }
    CCamera__ClearPlayerWeaponMode_orig(thiz);
}

void ProcessAimControlOnGameThread()
{
    bool bAimable = IsLocalAimable();
    if (g_bAimToggled.load() && !bAimable)
    {
        g_bAimToggled.store(false);
        g_bAimEnterPulse.store(false);
        g_iAimReenterCooldown.store(0);
        g_iAimExitFrames.store(10);
        g_bAimPendingClear.store(true);
    }

    if (!pGame) return;
    CPlayerPed* ped = pGame->FindPlayerPed();
    CPedGTA* pPed = ped ? ped->m_pPed : nullptr;

    // Always keep m_bFreeAiming cleared when aim toggle is OFF so sprint/jump never get stuck hidden.
    if (!g_bAimToggled.load() && pPed)
    {
        ClearLocalFreeAimFlag(pPed);
    }

    if (!g_bAimPendingClear.exchange(false))
    {
        return;
    }

    // ONE-SHOT graceful exit (never spam MakeAbortable/SetTaskSecondary every frame!)
    LocalPlayerKeys.bKeys[ePadKeys::KEY_HANDBRAKE] = false;
#if !VER_x32
    static CCamera& TheCamera = *reinterpret_cast<CCamera*>(g_libGTASA + 0xBBA8D0);
    g_bAllowClearAim.store(true);
    if (pPed)
    {
        ClearLocalFreeAimFlag(pPed);
        CHook::CallFunction<void>(g_libGTASA + 0x59F3EC, pPed, nullptr); // CPed::SetWeaponLockOnTarget(nullptr)
        uintptr_t pGunTask = GetLocalUseGunTask(pPed);
        if (pGunTask)
        {
            // Ask GTA's own task loop to finish cleanly via END_NOW (7) — preserves walk/sprint/jump state.
            *reinterpret_cast<int8_t*>(pGunTask + 0x17) = 7;
            if (CTaskSimpleUseGun__ControlGun_orig)
            {
                CTaskSimpleUseGun__ControlGun_orig(pGunTask, pPed, nullptr, 7);
            }
            else
            {
                CHook::CallFunction<bool>(g_libGTASA + 0x5DFB64, pGunTask, pPed, nullptr, 7);
            }
        }
    }
    if (CCamera__ClearPlayerWeaponMode_orig)
    {
        CCamera__ClearPlayerWeaponMode_orig(reinterpret_cast<uintptr_t>(&TheCamera));
    }
    else
    {
        CHook::CallFunction<void>(g_libGTASA + 0x4B81DC, &TheCamera);
    }
    CHook::CallFunction<void>(g_libGTASA + 0x708D5C, 0); // CWeaponEffects::ClearCrossHair(0)
    g_bAllowClearAim.store(false);
#endif
}

bool (*CPad__GetEnterTargeting)(uintptr_t thiz);
bool CPad__GetEnterTargeting_hook(uintptr_t thiz)
{
    if (CWorld::PlayerInFocus)
    {
        return RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_HANDBRAKE];
    }
    else
    {
        if (IsLocalAimable())
        {
            if (g_bAimToggled.load())
            {
                static CCamera& TheCamera = *reinterpret_cast<CCamera*>(g_libGTASA + (VER_x32 ? 0x00951FA8 : 0xBBA8D0));
                bool bIsTargeting = CHook::CallFunction<bool>(g_libGTASA + (VER_x32 ? 0x3D9F54 + 1 : 0x4B8154), &TheCamera);
                LocalPlayerKeys.bKeys[ePadKeys::KEY_HANDBRAKE] = true;
                if (g_bAimEnterPulse.exchange(false))
                {
                    g_iAimReenterCooldown.store(8);
                    return true;
                }
                if (!bIsTargeting)
                {
                    int cd = g_iAimReenterCooldown.load();
                    if (cd <= 0)
                    {
                        g_iAimReenterCooldown.store(8);
                        return true;
                    }
                    g_iAimReenterCooldown.store(cd - 1);
                }
                else
                {
                    g_iAimReenterCooldown.store(0);
                }
                return false;
            }
            // Authoritative off: never fall through to vanilla touch-latching!
            LocalPlayerKeys.bKeys[ePadKeys::KEY_HANDBRAKE] = false;
            return false;
        }
        if (g_bAimToggled.load())
        {
            g_bAimToggled.store(false);
            g_bAimEnterPulse.store(false);
            g_iAimExitFrames.store(10);
            g_bAimPendingClear.store(true);
        }
        if (g_iAimExitFrames.load() > 0)
        {
            LocalPlayerKeys.bKeys[ePadKeys::KEY_HANDBRAKE] = false;
            return false;
        }
        uint8_t old = CWorld::PlayerInFocus;
        CWorld::PlayerInFocus = byteCurPlayer;
        uintptr_t result = CPad__GetEnterTargeting(thiz);
        LocalPlayerKeys.bKeys[ePadKeys::KEY_HANDBRAKE] = result;
        CWorld::PlayerInFocus = old;
        return result;
    }
}

bool (*CPad__GetExitTargeting)(uintptr_t thiz);
bool CPad__GetExitTargeting_hook(uintptr_t thiz)
{
    if (!CWorld::PlayerInFocus)
    {
        if (g_bAimToggled.load())
        {
            if (IsLocalAimable())
            {
                return false;
            }
            g_bAimToggled.store(false);
            g_bAimPendingClear.store(true);
            return true;
        }
        if (IsLocalAimable())
        {
            static CCamera& TheCamera = *reinterpret_cast<CCamera*>(g_libGTASA + (VER_x32 ? 0x00951FA8 : 0xBBA8D0));
            bool bIsTargeting = CHook::CallFunction<bool>(g_libGTASA + (VER_x32 ? 0x3D9F54 + 1 : 0x4B8154), &TheCamera);
            int frames = g_iAimExitFrames.load();
            if (frames > 0)
            {
                g_iAimExitFrames.store(frames - 1);
            }
            if (bIsTargeting || frames > 0)
            {
                LocalPlayerKeys.bKeys[ePadKeys::KEY_HANDBRAKE] = false;
                return true;
            }
            return false;
        }
        if (g_iAimExitFrames.load() > 0)
        {
            g_iAimExitFrames.fetch_sub(1);
            LocalPlayerKeys.bKeys[ePadKeys::KEY_HANDBRAKE] = false;
            return true;
        }
    }
    return CPad__GetExitTargeting(thiz);
}

uint32_t(*CPad__CycleWeaponRightJustDown)(uintptr_t thiz);
uint32_t CPad__CycleWeaponRightJustDown_hook(uintptr_t thiz)
{
	if (CWorld::PlayerInFocus)
	{
		return 0;
	}
	else
	{
		return CPad__CycleWeaponRightJustDown(thiz);
	}
}

uint32_t(*CPad__CycleWeaponLeftJustDown)(uintptr_t thiz);
uint32_t CPad__CycleWeaponLeftJustDown_hook(uintptr_t thiz)
{
	if (CWorld::PlayerInFocus)
	{
		return 0;
	}
	else
	{
		return CPad__CycleWeaponLeftJustDown(thiz);
	}
}

bool (*CPad__GetWeapon)(uintptr_t thiz, CPedGTA* pPed);
bool CPad__GetWeapon_hook(uintptr_t thiz, CPedGTA* pPed)
{
	if (CWorld::PlayerInFocus)
	{
		return RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_FIRE];
	}
	else
	{
		if (ShouldHideFireButtons())
		{
			LocalPlayerKeys.bKeys[ePadKeys::KEY_FIRE] = false;
			return false;
		}
		LocalPlayerKeys.bKeys[ePadKeys::KEY_FIRE] = CPad__GetWeapon(thiz, pPed);
		return LocalPlayerKeys.bKeys[ePadKeys::KEY_FIRE];
	}
}

uint32_t(*CCamera_IsTargetingActive)(uintptr_t thiz, CPedGTA* pPed);
uint32_t CCamera_IsTargetingActive_hook(uintptr_t thiz, CPedGTA* pPed)
{
    if (pPed != GamePool_FindPlayerPed())
    {
        return RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_HANDBRAKE] ? 1 : 0;
    }
    else
    {
        /* CCamera::IsTargetingActive */
        static CCamera& TheCamera = *reinterpret_cast<CCamera*>(g_libGTASA + (VER_x32 ? 0x00951FA8 : 0xBBA8D0));
        uint32_t bIsTargeting = CHook::CallFunction<bool>(g_libGTASA + (VER_x32 ? 0x3D9F54 + 1 : 0x4B8154), &TheCamera);
        if (g_bAimToggled.load() && IsLocalAimable())
        {
            bIsTargeting = 1;
        }
        LocalPlayerKeys.bKeys[ePadKeys::KEY_HANDBRAKE] = bIsTargeting;
        return bIsTargeting;
    }
}

uint32_t(*CPad__GetDisplayVitalStats)(uint32_t thiz);
uint32_t CPad__GetDisplayVitalStats_hook(uint32_t thiz)
{
	uint32_t result = CPad__GetDisplayVitalStats(thiz);

	if (pUI) {
		if (result) pUI->playertablist()->show();
	}

	return 0;
}

uint32_t(*CPad__GetLookBehindForPed)(uint32_t thiz);
uint32_t CPad__GetLookBehindForPed_hook(uint32_t thiz)
{
	uint32_t result = CPad__GetLookBehindForPed(thiz);

	VoiceButton* vbutton = pUI->voicebutton();
	if (vbutton->countdown > 50) return 0;

	//return 0;
}

int (*CPad__GetNitroFired)(uintptr_t thiz);
int CPad__GetNitroFired_hook(uintptr_t thiz)
{
    if(CWorld::PlayerInFocus)
    {
        if(RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_FIRE])
            return 1;
    }
    else
    {
        LocalPlayerKeys.bKeys[ePadKeys::KEY_FIRE] = CPad__GetNitroFired(thiz);
        return LocalPlayerKeys.bKeys[ePadKeys::KEY_FIRE];
    }
}

uint32_t (*CPad__GetLookLeft)(uintptr_t thiz);
uint32_t CPad__GetLookLeft_hook(uintptr_t thiz)
{
    if(CWorld::PlayerInFocus)
    {
        if(RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_FIRE])
            return 1;
    }
    else
    {
        LocalPlayerKeys.bKeys[ePadKeys::KEY_FIRE] = CPad__GetLookLeft(thiz);
        return LocalPlayerKeys.bKeys[ePadKeys::KEY_FIRE];
    }
}

uint32_t (*CPad__GetLookRight)(uintptr_t thiz);
uint32_t CPad__GetLookRight_hook(uintptr_t thiz)
{
    if(CWorld::PlayerInFocus)
    {
        if(RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_FIRE])
            return 1;
    }
    else
    {
        LocalPlayerKeys.bKeys[ePadKeys::KEY_FIRE] = CPad__GetLookRight(thiz);
        return LocalPlayerKeys.bKeys[ePadKeys::KEY_FIRE];
    }
}

uint16_t(*CPad__GetCarGunLeftRight)(unsigned int a1, int a2, int a3);
uint16_t CPad__GetCarGunLeftRight_hook(unsigned int a1, int a2, int a3)
{
	if (CWorld::PlayerInFocus)
	{
		// Remote player
		uint16_t dwResult = RemotePlayerKeys[byteCurPlayer].wKeyLR;
		if (RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_FIRE])
		{
			dwResult = 0xFFFFFF80;
		}
		return dwResult;
	}
	else
	{
		// Local player
		uint16_t dwResult = CPad__GetCarGunLeftRight(a1, a2, a3);

		if ( dwResult == 0x80 )
		{
			LocalPlayerKeys.wKeyLR = 1;
			dwResult = 0x80;
		}
		else if ( dwResult == 0xFFFFFF80 )
		{
			LocalPlayerKeys.wKeyLR = 1;
			dwResult = 0xFFFFFF80;
		}
		else
		{
			LocalPlayerKeys.wKeyLR = 0;
		}

		return dwResult;
	}
}

uint16_t(*CPad__GetCarGunUpDown)(unsigned int a1, int a2, void *a3, float a4, int a5);
uint16_t CPad__GetCarGunUpDown_hook(unsigned int a1, int a2, void *a3, float a4, int a5)
{
	if (CWorld::PlayerInFocus)
	{
		// Remote player
		uint16_t dwResult = RemotePlayerKeys[byteCurPlayer].wKeyUD;
		if (RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_FIRE])
		{
			dwResult = 0xFFFFFF80;
		}
		return dwResult;
	}
	else
	{
		// Local player
		uint16_t dwResult = CPad__GetCarGunUpDown(a1, a2, a3, a4, a5);

		if ( dwResult == 0x80 )
		{
			LocalPlayerKeys.wKeyUD = 1;
			dwResult = 0x80;
		}
		else if ( dwResult == 0xFFFFFF80 )
		{
			LocalPlayerKeys.wKeyUD = 1;
			dwResult = 0xFFFFFF80;
		}
		else
		{
			LocalPlayerKeys.wKeyUD = 0;
		}

		return dwResult;
	}
}

uint32_t (*CPad__GetCarGunFired)(uintptr_t thiz);
uint32_t CPad__GetCarGunFired_hook(uintptr_t thiz)
{
	if(CWorld::PlayerInFocus)
	{
		return RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_FIRE];
	}
	else
	{
		LocalPlayerKeys.bKeys[ePadKeys::KEY_FIRE] = CPad__GetCarGunFired(thiz);
		return LocalPlayerKeys.bKeys[ePadKeys::KEY_FIRE];
	}
}

bool (*CPad__GetTurretRight)(uintptr_t *thiz);
bool CPad__GetTurretRight_hook(uintptr_t *thiz)
{
	if(CWorld::PlayerInFocus)
	{
		return RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_LOOK_RIGHT];
	}
	else
	{
		LocalPlayerKeys.bKeys[ePadKeys::KEY_LOOK_RIGHT] = CPad__GetTurretRight(thiz);
		return LocalPlayerKeys.bKeys[ePadKeys::KEY_LOOK_RIGHT];
	}
}

bool (*CPad__GetTurretLeft)(uintptr_t *thiz);
bool CPad__GetTurretLeft_hook(uintptr_t *thiz)
{
	if(CWorld::PlayerInFocus)
	{
		return RemotePlayerKeys[byteCurPlayer].bKeys[ePadKeys::KEY_LOOK_LEFT];
	}
	else
	{
		LocalPlayerKeys.bKeys[ePadKeys::KEY_LOOK_LEFT] = CPad__GetTurretLeft(thiz);
		return LocalPlayerKeys.bKeys[ePadKeys::KEY_LOOK_LEFT];
	}
}

extern uint8_t byteInternalPlayer;
void AllVehicles__ProcessControl_hook(uintptr_t thiz)
{
    auto* pVehicle = (CVehicleGTA*)thiz;
    uintptr_t this_vtable = *(uintptr_t*)pVehicle;
    this_vtable -= g_libGTASA;

    uintptr_t call_addr = 0;

    switch(this_vtable)
    {
#if VER_x32
        // CAutomobile
		case 0x0066D678:
		call_addr = 0x00553E44;
		break;

		// CBoat
		case 0x0066DA20:
		call_addr = 0x0056BEC0;
		break;

		// CBike
		case 0x0066D7F0:
		call_addr = 0x00561A90;
		break;

		// CPlane
		case 0x0066DD84:
		call_addr = 0x00575CF8;
		break;

		// CHeli
		case 0x0066DB34:
		call_addr = 0x005712A8;
		break;

		// CBmx
		case 0x0066D908:
		call_addr = 0x00568B84;
		break;

		// CMonsterTruck
		case 0x0066DC5C:
		call_addr = 0x00574864;
		break;

		// CQuadBike
		case 0x0066DEAC:
		call_addr = 0x0057A2F0;
		break;

		// CTrain
		case 0x0066E0FC:
		call_addr = 0x0057D0A0;
		break;
#else
        // CAutomobile
        case 0x83BB50:
            call_addr = 0x67459C;
            break;

            // CBoat
        case 0x83C2A0:
            call_addr = 0x68DCE8;
            break;

            // CBike
        case 0x83BE40:
            call_addr = 0x682BC8;
            break;

            // CPlane
        case 0x83C968:
            call_addr = 0x6993B8;
            break;

            // CHeli
        case 0x83C4C8:
            call_addr = 0x693978;
            break;

            // CBmx
        case 0x83C070:
            call_addr = 0x693978;
            break;

            // CMonsterTruck
        case 0x83C718:
            call_addr = 0x698090;
            break;

            // CQuadBike
        case 0x83CBB8:
            call_addr = 0x69DB44;
            break;

            // CTrain
        case 0x83D058:
            call_addr = 0x6A0A20;
            break;
#endif
    }

    if(pVehicle && pVehicle->pDriver)
    {
        byteCurPlayer = FindPlayerNumFromPedPtr(pVehicle->pDriver);
    }

    if(pVehicle->pDriver && pVehicle->pDriver->m_nPedType == 0 &&
       pVehicle->pDriver != GamePool_FindPlayerPed() &&
            CWorld::PlayerInFocus  == 0) // CWorld::PlayerInFocus
    {
        CWorld::PlayerInFocus = 0;

        pVehicle->pDriver->m_nPedType = static_cast<ePedType>(4);
        //CAEVehicleAudioEntity::Service
        (( void (*)(uintptr_t))(g_libGTASA + (VER_x32 ? 0x003ACE04 + 1: 0x489B78)))(reinterpret_cast<uintptr_t>(&pVehicle->m_VehicleAudioEntity));
        pVehicle->pDriver->m_nPedType = static_cast<ePedType>(0);
    }
    else
    {
        (( void (*)(uintptr_t))(g_libGTASA + (VER_x32 ? 0x003ACE04 + 1 : 0x489B78)))(reinterpret_cast<uintptr_t>(&pVehicle->m_VehicleAudioEntity));
    }

    // Tyre burst fix
    if (pVehicle->pDriver)
    {
        if (pVehicle->m_nVehicleFlags.bTyresDontBurst)
        {
            pVehicle->m_nVehicleFlags.bTyresDontBurst = 0;
        }
        if(!pVehicle->m_nVehicleFlags.bCanBeDamaged) pVehicle->m_nVehicleFlags.bCanBeDamaged = true;
    }
    else
    {
        if (!pVehicle->m_nVehicleFlags.bTyresDontBurst)
        {
            pVehicle->m_nVehicleFlags.bTyresDontBurst = 1;
        }
        if (pVehicle->m_nVehicleFlags.bCanBeDamaged) pVehicle->m_nVehicleFlags.bCanBeDamaged = false;
    }

    // VEHTYPE::ProcessControl()
    (( void (*)(CVehicleGTA*))(g_libGTASA + call_addr + (VER_x32 ? 1 : 0)))(pVehicle);
}

extern float * pfCameraExtZoom;
void (*CPed__ProcessControl)(uintptr_t thiz);
void CPed__ProcessControl_hook(uintptr_t thiz)
{
    dwCurPlayerActor = reinterpret_cast<uintptr_t>(thiz);
    byteCurPlayer = FindPlayerNumFromPedPtr(reinterpret_cast<CPedGTA *>(dwCurPlayerActor));

    if (dwCurPlayerActor && (byteCurPlayer != 0))
    {
        // REMOTE PLAYER
        uint16_t byteSavedCameraMode;
        byteSavedCameraMode = *pbyteCameraMode;
        *pbyteCameraMode = GameGetPlayerCameraMode(byteCurPlayer);

        // aim switching
        GameStoreLocalPlayerAim();
        GameSetRemotePlayerAim(byteCurPlayer);

        GameStoreLocalPlayerCameraExtZoomAndAspect();
        GameSetRemotePlayerCameraExtZoomAndAspect(byteCurPlayer);


        uint16_t wSavedCameraMode2 = *wCameraMode2;
        *wCameraMode2 = GameGetPlayerCameraMode(byteCurPlayer);
        if (*wCameraMode2 == 4)
            *wCameraMode2 = 0;

        // CPed::UpdatePosition nulled from CPed::ProcessControl
        CHook::NOP(g_libGTASA + (VER_x32 ? 0x004A2A92 : 0x598D1C), 2);

        CWorld::PlayerInFocus = byteCurPlayer;
        // call original

        CPed__ProcessControl(thiz);

        // restore
#if VER_x32
        CHook::WriteMemory(g_libGTASA + 0x004A2A92, "\xFE\xF7\x81\xFF", 4);
#else
        CHook::WriteMemory(g_libGTASA + 0x598D1C, "\x7A\xFB\xFF\x97", 4);
#endif

        CWorld::PlayerInFocus = 0;
        *pbyteCameraMode = byteSavedCameraMode;

        GameSetLocalPlayerCameraExtZoomAndAspect();
        GameSetLocalPlayerAim();
        *wCameraMode2 = wSavedCameraMode2;
    }
    else
    {
        CPed__ProcessControl(thiz);
    }
}

uint32_t TaskUseGun(uintptr_t thiz, uintptr_t ped)
{
    dwCurPlayerActor = ped;
    byteCurPlayer = FindPlayerNumFromPedPtr(reinterpret_cast<CPedGTA *>(dwCurPlayerActor));

    uint32_t result = 0;

    if (dwCurPlayerActor &&
        (byteCurPlayer != 0)) // not local player and local player's keys set.
    {
        uint16_t byteSavedCameraMode = *pbyteCameraMode;
        *pbyteCameraMode = GameGetPlayerCameraMode(byteCurPlayer);

        uint16_t wSavedCameraMode2 = *wCameraMode2;
        *wCameraMode2 = GameGetPlayerCameraMode(byteCurPlayer);
        if (*wCameraMode2 == 4)* wCameraMode2 = 0;

        // save the camera zoom factor, apply the context
        GameStoreLocalPlayerCameraExtZoomAndAspect();
        GameSetRemotePlayerCameraExtZoomAndAspect(byteCurPlayer);

        // aim switching
        GameStoreLocalPlayerAim();
        GameSetRemotePlayerAim(byteCurPlayer);
        CWorld::PlayerInFocus = byteCurPlayer;

        result = ((uint32_t(*)(uintptr_t, uintptr_t))(g_libGTASA + (VER_x32 ? 0x004DDB70 + 1 : 0x5DFCC4)))(thiz, ped);

        // restore the camera modes, internal id and local player's aim
        *pbyteCameraMode = byteSavedCameraMode;

        // remote the local player's camera zoom factor
        GameSetLocalPlayerCameraExtZoomAndAspect();

        CWorld::PlayerInFocus = 0;
        GameSetLocalPlayerAim();
        *wCameraMode2 = wSavedCameraMode2;
    }
    else
    {
        result = ((uint32_t(*)(uintptr_t, uintptr_t))(g_libGTASA + (VER_x32 ? 0x004DDB70 + 1 : 0x5DFCC4)))(thiz, ped);
    }

    return result;
}

uint32_t CPad__TaskProcess(uintptr_t thiz, uintptr_t ped, int unk, int unk1)
{
    dwCurPlayerActor = ped;
    byteCurPlayer = FindPlayerNumFromPedPtr(reinterpret_cast<CPedGTA *>(dwCurPlayerActor));
    uint8_t old = CWorld::PlayerInFocus;
    CWorld::PlayerInFocus = byteCurPlayer;

    uint32_t result =  ((uint32_t(*)(uintptr_t, uintptr_t, int, int))(g_libGTASA + (VER_x32 ? 0x00539F9C + 1 : 0x655E28)))(thiz, ped, unk, unk1);
    CWorld::PlayerInFocus = old;
    return result;
}

void HookCPad()
{
	memset(&LocalPlayerKeys, 0, sizeof(PAD_KEYS));

    // CPedSamp::ProcessControl
    CHook::InstallPLT(g_libGTASA + (VER_x32 ? 0x6692A4 : 0x833150), &CPed__ProcessControl_hook, &CPed__ProcessControl);

    // all vehicles ProcessControl
    CHook::InstallPLT(g_libGTASA + (VER_x32 ? 0x66D6A4 : 0x83BBA8), &AllVehicles__ProcessControl_hook); // CAutomobile::ProcessControl
    CHook::InstallPLT(g_libGTASA + (VER_x32 ? 0x66DA4C : 0x83C2F8), &AllVehicles__ProcessControl_hook); // CBoat::ProcessControl
    CHook::InstallPLT(g_libGTASA + (VER_x32 ? 0x66D81C : 0x83BE98), &AllVehicles__ProcessControl_hook); // CBike::ProcessControl
    CHook::InstallPLT(g_libGTASA + (VER_x32 ? 0x66DDB0 : 0x83C9C0), &AllVehicles__ProcessControl_hook); // CPlane::ProcessControl
    CHook::InstallPLT(g_libGTASA + (VER_x32 ? 0x66DB60 : 0x83C520), &AllVehicles__ProcessControl_hook); // CHeli::ProcessControl
    CHook::InstallPLT(g_libGTASA + (VER_x32 ? 0x66D934 : 0x83C0C8), &AllVehicles__ProcessControl_hook); // CBmx::ProcessControl
    CHook::InstallPLT(g_libGTASA + (VER_x32 ? 0x66DC88 : 0x83C770), &AllVehicles__ProcessControl_hook); // CMonsterTruck::ProcessControl
    CHook::InstallPLT(g_libGTASA + (VER_x32 ? 0x66DED8 : 0x83CC10), &AllVehicles__ProcessControl_hook); // CQuadBike::ProcessControl
    CHook::InstallPLT(g_libGTASA + (VER_x32 ? 0x66E128 : 0x83D0B0), &AllVehicles__ProcessControl_hook); // CTrain::ProcessControl

    CHook::InstallPLT(g_libGTASA + (VER_x32 ? 0x66968C : 0x833928), &TaskUseGun);
    CHook::InstallPLT(g_libGTASA + (VER_x32 ? 0x66CF4C : 0x83ACF8), &CPad__TaskProcess);

    // lr/ud (onfoot)
    CHook::InlineHook("_ZN4CPad19GetPedWalkLeftRightEv", &CPad__GetPedWalkLeftRight_hook, &CPad__GetPedWalkLeftRight);
    CHook::InlineHook("_ZN4CPad16GetPedWalkUpDownEv", &CPad__GetPedWalkUpDown_hook, &CPad__GetPedWalkUpDown);
    CHook::InlineHook("_ZN7CCamera21ClearPlayerWeaponModeEv", &CCamera__ClearPlayerWeaponMode_hook, &CCamera__ClearPlayerWeaponMode_orig);
    CHook::InlineHook("_ZN17CTaskSimpleUseGun23PlayerPassiveControlGunEv", &CTaskSimpleUseGun__PlayerPassiveControlGun_hook, &CTaskSimpleUseGun__PlayerPassiveControlGun_orig);
    CHook::InlineHook("_ZN17CTaskSimpleUseGun10ControlGunEP4CPedP7CEntitya", &CTaskSimpleUseGun__ControlGun_hook, &CTaskSimpleUseGun__ControlGun_orig);

    CHook::InlineHook("_ZN4CPad9GetSprintEi", &CPad__GetSprint_hook, &CPad__GetSprint);
    CHook::InlineHook("_ZN4CPad12JumpJustDownEv", &CPad__JumpJustDown_hook, &CPad__JumpJustDown);
    CHook::InlineHook("_ZN4CPad7GetJumpEv", &CPad__GetJump_hook, &CPad__GetJump);
    CHook::InlineHook("_ZN4CPad15GetCarGunUpDownEbP11CAutomobilefb", &CPad__GetCarGunUpDown_hook, &CPad__GetCarGunUpDown);
    CHook::InlineHook("_ZN4CPad12GetAutoClimbEv", &CPad__GetAutoClimb_hook, &CPad__GetAutoClimb);
    CHook::InlineHook("_ZN4CPad13GetAbortClimbEv", &CPad__GetAbortClimb_hook, &CPad__GetAbortClimb);

    // swimm
    CHook::InlineHook("_ZN4CPad12DiveJustDownEv", &CPad__DiveJustDown_hook, &CPad__DiveJustDown);
    CHook::InlineHook("_ZN4CPad16SwimJumpJustDownEv", &CPad__SwimJumpJustDown_hook, &CPad__SwimJumpJustDown);

    CHook::InlineHook("_ZN4CPad19MeleeAttackJustDownEv", &CPad__MeleeAttackJustDown_hook, &CPad__MeleeAttackJustDown);
    CHook::InlineHook("_ZN4CPad12DuckJustDownEP4CPed", &CPad__DuckJustDown_hook, &CPad__DuckJustDown);
    CHook::InlineHook("_ZN4CPad8GetBlockEv", &CPad__GetBlock_hook, &CPad__GetBlock);

    // steering lr/ud (incar)
    CHook::InlineHook("_ZN4CPad20GetSteeringLeftRightEv", &CPad__GetSteeringLeftRight_hook, &CPad__GetSteeringLeftRight);
    CHook::InlineHook("_ZN4CPad17GetSteeringUpDownEv", &CPad__GetSteeringUpDown_hook, &CPad__GetSteeringUpDown);

    CHook::InlineHook("_ZN4CPad13GetAccelerateEv", &CPad__GetAccelerate_hook, &CPad__GetAccelerate);
    CHook::InlineHook("_ZN4CPad8GetBrakeEv", &CPad__GetBrake_hook, &CPad__GetBrake);
    CHook::InlineHook("_ZN4CPad12GetHandBrakeEv", &CPad__GetHandBrake_hook, &CPad__GetHandBrake);
    CHook::InlineHook("_ZN4CPad7GetHornEb", &CPad__GetHorn_hook, &CPad__GetHorn);

    //CHook::InstallPLT(g_libGTASA + 0x66EB90, (uintptr_t)CPad__ExitVehicleJustDown_hook, (uintptr_t*)& CPad__ExitVehicleJustDown);
    //CHook::InstallPLT(g_libGTASA + 0x672440, (uintptr_t)CPad__GetExitVehicle_hook, (uintptr_t*)&CPad__GetExitVehicle);

    //CHook::InstallPLT(g_libGTASA + 0x675394, (uintptr_t)CPad__GetDisplayVitalStats_hook, (uintptr_t*)&CPad__GetDisplayVitalStats);
    //����ҧ������ͧ�ѹ��ѧ
    //CHook::InstallPLT(g_libGTASA + 0x67063C, (uintptr_t)CPad__GetLookBehindForPed_hook, (uintptr_t*)&CPad__GetLookBehindForPed);

    // WEAPON
    CHook::InlineHook("_ZN4CPad17GetEnterTargetingEv", &CPad__GetEnterTargeting_hook, &CPad__GetEnterTargeting);
    CHook::InlineHook("_ZN4CPad16GetExitTargetingEv", &CPad__GetExitTargeting_hook, &CPad__GetExitTargeting);
    CHook::InlineHook("_ZN4CPad9GetWeaponEP4CPedb", &CPad__GetWeapon_hook, &CPad__GetWeapon);
    CHook::InlineHook("_ZN7CCamera17IsTargetingActiveEP10CPlayerPed", &CCamera_IsTargetingActive_hook, &CCamera_IsTargetingActive);
    CHook::InlineHook("_ZN4CPad24CycleWeaponRightJustDownEv", &CPad__CycleWeaponRightJustDown_hook, &CPad__CycleWeaponRightJustDown);
    //CHook::InstallPLT(g_libGTASA + 0x66F304, (uintptr_t)CPad__CycleWeaponLeftJustDown_hook, (uintptr_t*)&CPad__CycleWeaponLeftJustDown);

    // nitro
    CHook::InlineHook("_ZN4CPad13GetNitroFiredEv", &CPad__GetNitroFired_hook, &CPad__GetNitroFired);

    //CHook::InstallPLT(g_libGTASA + 0x67324C, (uintptr_t)CPad__GetLookLeft_hook, (uintptr_t*)&CPad__GetLookLeft);
    //CHook::InstallPLT(g_libGTASA + 0x67205C, (uintptr_t)CPad__GetLookRight_hook, (uintptr_t*)&CPad__GetLookRight);

    //CHook::InstallPLT(g_libGTASA + 0x674418, (uintptr_t)CPad__GetCarGunLeftRight_hook,(uintptr_t*)&CPad__GetCarGunLeftRight);
    //CHook::InstallPLT(g_libGTASA + 0x675ABC, (uintptr_t)CPad__GetCarGunFired_hook, (uintptr_t*)&CPad__GetCarGunFired);

    CHook::InlineHook("_ZN4CPad13GetTurretLeftEv", &CPad__GetTurretLeft_hook, &CPad__GetTurretLeft);
    CHook::InlineHook("_ZN4CPad14GetTurretRightEv", &CPad__GetTurretRight_hook, &CPad__GetTurretRight);
}