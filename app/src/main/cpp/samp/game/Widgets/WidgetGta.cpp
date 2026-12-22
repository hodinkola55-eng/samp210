//
// Created by x1y2z on 03.02.2023.
//

#include "WidgetGta.h"
#include "main.h"
#include "game/game.h"
#include "net/netgame.h"
#include "vendor/armhook/patch.h"
#include "WidgetRegionLook.h"
#include "TouchInterface.h"
#include "WidgetButton.h"
#include "settings.h"

extern CNetGame *pNetGame;
extern CGame *pGame;
extern CSettings *pSettings;
extern bool ShouldHideFireButtons();
extern bool IsAimToggleActive();

static bool IsFreeAimFireMode()
{
    return !pSettings || !pSettings->Get().bAutoAim;
}

static bool IsFireWidget(CWidgetGta* pWidget)
{
    if (!pWidget || !CTouchInterface::m_pWidgets) return false;
    return pWidget == CTouchInterface::m_pWidgets[WidgetIDs::WIDGET_ATTACK]
        || pWidget == CTouchInterface::m_pWidgets[WidgetIDs::WIDGET_VC_SHOOT]
        || pWidget == CTouchInterface::m_pWidgets[WidgetIDs::WIDGET_VC_SHOOT_ALT]
        || pWidget == CTouchInterface::m_pWidgets[WidgetIDs::WIDGET_SHOOT_LOOK];
}

static bool IsActiveAimFireWidget(CWidgetGta* pWidget)
{
    if (!pWidget || !CTouchInterface::m_pWidgets) return false;
    if (IsFreeAimFireMode())
    {
        return pWidget == CTouchInterface::m_pWidgets[WidgetIDs::WIDGET_VC_SHOOT];
    }
    return pWidget == CTouchInterface::m_pWidgets[WidgetIDs::WIDGET_ATTACK];
}

static bool ShouldForceHideWidget(CWidgetGta* pWidget)
{
    if (!IsFireWidget(pWidget)) return false;
    if (ShouldHideFireButtons()) return true;
    // While aiming a firearm on foot, show EXACTLY ONE fire button matching aim mode
    if (IsAimToggleActive() && !IsActiveAimFireWidget(pWidget)) return true;
    return false;
}

static bool ShouldForceShowWidget(CWidgetGta* pWidget)
{
    return IsAimToggleActive() && IsActiveAimFireWidget(pWidget);
}

static void ForceHideFireWidget(CWidgetGta* pWidget)
{
    if (!pWidget) return;
    pWidget->m_bEnabled = false;
    pWidget->m_bCachedEnabled = false;
    pWidget->m_Color.a = 0;
    pWidget->m_nTouchIndex = -1;
}

static bool IsPlayerOnFoot()
{
    if (!pGame) return false;
    CPlayerPed* ped = pGame->FindPlayerPed();
    return ped && !ped->IsInVehicle() && !ped->IsInJetpackMode();
}

static bool g_bFireWidgetsWereHidden = false;
static int g_iFireRestoreFrames = 0;

CWidgetGta* m_pWidgets[WidgetIDs::NUM_WIDGETS];

enum eWidgetState {
    STATE_NONE,
    STATE_FIXED
};

WidgetIDs GetWidgetTypeFromWidget(CWidgetGta* pWidget)
{
    if(pWidget)
    {
        if(m_pWidgets[WidgetIDs::WIDGET_ATTACK] && pWidget == m_pWidgets[WidgetIDs::WIDGET_ATTACK]) return WidgetIDs::WIDGET_ATTACK;
        if(m_pWidgets[WidgetIDs::WIDGET_SPRINT] && pWidget == m_pWidgets[WidgetIDs::WIDGET_SPRINT]) return WidgetIDs::WIDGET_SPRINT;
        if(m_pWidgets[WidgetIDs::WIDGET_ACCELERATE] && pWidget == m_pWidgets[WidgetIDs::WIDGET_ACCELERATE]) return WidgetIDs::WIDGET_ACCELERATE;
        if(m_pWidgets[WidgetIDs::WIDGET_ENTER_CAR] && pWidget == m_pWidgets[WidgetIDs::WIDGET_ENTER_CAR]) return WidgetIDs::WIDGET_ENTER_CAR;
        if(m_pWidgets[WidgetIDs::WIDGET_BRAKE] && pWidget == m_pWidgets[WidgetIDs::WIDGET_BRAKE]) return WidgetIDs::WIDGET_BRAKE;
    }

    return static_cast<WidgetIDs>(-1);
}

void SetWidgetFromId(int idWidget, CWidgetGta* pWidget)
{
    m_pWidgets[idWidget] = pWidget;
}

void SetWidgetFromName(const char* name, CWidgetGta* pWidget)
{
    if(!strcmp("accelerate", name)) SetWidgetFromId(WidgetIDs::WIDGET_ACCELERATE, pWidget);
    if(!strcmp("hud_car", name)) SetWidgetFromId(WidgetIDs::WIDGET_ENTER_CAR, pWidget);
    if(!strcmp("brake", name)) SetWidgetFromId(WidgetIDs::WIDGET_BRAKE, pWidget);
}

eWidgetState ProcessFixedWidget(CWidgetGta* pWidget)
{
    WidgetIDs widgetType = GetWidgetTypeFromWidget(pWidget);

    CPlayerPed *pPlayerPed = pGame->FindPlayerPed();
    switch(widgetType)
    {
        case -1:
            return STATE_NONE;
        case WidgetIDs::WIDGET_ATTACK:
        case WidgetIDs::WIDGET_SPRINT:
            if(pPlayerPed->IsInVehicle() ||
               pPlayerPed->IsInJetpackMode())
            {
                return STATE_FIXED;
            }
            break;
        case WidgetIDs::WIDGET_ACCELERATE:
        case WidgetIDs::WIDGET_BRAKE:
            if(!pPlayerPed->IsInVehicle() &&
               !pPlayerPed->IsInJetpackMode())
            {
                return STATE_FIXED;
            }
            break;
        case WidgetIDs::WIDGET_ENTER_CAR:
            if(pPlayerPed->IsInJetpackMode()) return STATE_NONE;

            if(pNetGame)
            {
                CVehiclePool *pVehiclePool = pNetGame->GetVehiclePool();
                if(pVehiclePool)
                {
                    VEHICLEID vehicleId = pVehiclePool->FindNearestToLocalPlayerPed();
                    if(vehicleId == INVALID_VEHICLE_ID) return STATE_FIXED;

                    if(vehicleId != INVALID_VEHICLE_ID)
                    {
                        CVehicle *pVehicle = pVehiclePool->GetAt(vehicleId);
                        if(pVehicle)
                        {
                            if(!pPlayerPed->IsInVehicle() &&
                               pVehicle->m_pVehicle->GetDistanceFromLocalPlayerPed() > 10.0f)
                            {
                                return STATE_FIXED;
                            }
                        }
                    }
                }
            }
            break;
    }

    return STATE_NONE;
}

void CWidgetGta::SetEnabled(bool bEnabled) {
    m_bEnabled = bEnabled;
}

bool (*CWidget__IsTouched)(uintptr_t *thiz, CVector2D *pVecOut);
bool CWidget__IsTouched_hook(uintptr_t *thiz, CVector2D *pVecOut) {
//    if(*thiz == CWidgetGta::pWidgets[WIDGET_POSITION_HORN]) {
//        return true;
//    }
//    if(!CHUD::bIsShow)
//        return false;


    return CWidget__IsTouched(thiz, pVecOut);
}

uintptr_t (*CWidget)(CWidgetButton* thiz, const char* name, uintptr_t* a3, int a4, uintptr_t* a5);
uintptr_t CWidget_hook(CWidgetButton* thiz, const char* name, uintptr_t*  a3, int a4, uintptr_t* a5)
{
    FLog("New Widget: \"%s\" 0x%X", name, thiz-g_libGTASA);

    SetWidgetFromName(name, thiz);
    return CWidget(thiz, name, a3, a4, a5);
}

void (*CWidget__SetEnabled)(CWidgetGta* pWidget, bool bEnabled);
void CWidget__SetEnabled_hook(CWidgetGta* pWidget, bool bEnabled)
{
    if(pNetGame)
    {
        if (ShouldForceHideWidget(pWidget))
        {
            g_bFireWidgetsWereHidden = true;
            g_iFireRestoreFrames = 4;
            CWidget__SetEnabled(pWidget, false);
            ForceHideFireWidget(pWidget);
            return;
        }
        else if (ShouldForceShowWidget(pWidget))
        {
            bEnabled = true;
        }
        else switch(ProcessFixedWidget(pWidget))
        {
            case STATE_NONE: break;
            case STATE_FIXED:
                bEnabled = false;
                break;
        }
    }

    CWidget__SetEnabled(pWidget, bEnabled);
}

void (*CWidgetButton__Update)(CWidgetButton* thiz);
void CWidgetButton__Update_hook(CWidgetButton* thiz) {
    if(pNetGame)
    {
        if (ShouldForceHideWidget(thiz))
        {
            g_bFireWidgetsWereHidden = true;
            g_iFireRestoreFrames = 4;
            ForceHideFireWidget(thiz);
            return;
        }
        if (ShouldForceShowWidget(thiz) || (IsFireWidget(thiz) && !IsAimToggleActive() && g_iFireRestoreFrames > 0 && IsPlayerOnFoot()))
        {
            thiz->m_bEnabled = true;
            thiz->m_Color.a = 255;
        }
        switch(ProcessFixedWidget(thiz))
        {
            case STATE_NONE: break;
            case STATE_FIXED: return;
        }
    }

    CWidgetButton__Update(thiz);
}

void (*CWidgetButton__Draw)(CWidgetButton* thiz);
void CWidgetButton__Draw_hook(CWidgetButton* thiz)
{
    if (pNetGame && ShouldForceHideWidget(thiz))
    {
        ForceHideFireWidget(thiz);
        return;
    }
    CWidgetButton__Draw(thiz);
}

void (*CWidgetButtonAttack__Update)(CWidgetButton* thiz);
void CWidgetButtonAttack__Update_hook(CWidgetButton* thiz)
{
    if (pNetGame && ShouldForceHideWidget(thiz))
    {
        g_bFireWidgetsWereHidden = true;
        g_iFireRestoreFrames = 4;
        ForceHideFireWidget(thiz);
        return;
    }
    bool restore = (pNetGame && IsPlayerOnFoot() && (ShouldForceShowWidget(thiz) || (!IsAimToggleActive() && (g_bFireWidgetsWereHidden || g_iFireRestoreFrames > 0))));
    if (restore)
    {
        thiz->m_bEnabled = true;
    }
    CWidgetButtonAttack__Update(thiz);
    if (restore)
    {
        thiz->m_bEnabled = true;
        thiz->m_Color.a = 255;
        g_bFireWidgetsWereHidden = false;
        if (g_iFireRestoreFrames > 0) g_iFireRestoreFrames--;
    }
}

void (*CWidgetButtonVCShoot__Update)(CWidgetButton* thiz);
void CWidgetButtonVCShoot__Update_hook(CWidgetButton* thiz)
{
    if (pNetGame && ShouldForceHideWidget(thiz))
    {
        g_bFireWidgetsWereHidden = true;
        g_iFireRestoreFrames = 4;
        ForceHideFireWidget(thiz);
        return;
    }
    bool restore = (pNetGame && IsPlayerOnFoot() && ShouldForceShowWidget(thiz));
    if (restore)
    {
        thiz->m_bEnabled = true;
    }
    CWidgetButtonVCShoot__Update(thiz);
    if (restore)
    {
        thiz->m_bEnabled = true;
        thiz->m_Color.a = 255;
        g_bFireWidgetsWereHidden = false;
        if (g_iFireRestoreFrames > 0) g_iFireRestoreFrames--;
    }
}

void CWidgetGta::InjectHooks() {
    CHook::InstallPLT(g_libGTASA + (VER_x32 ? 0x00671424 : 0x842408), &CWidgetButton__Update_hook, &CWidgetButton__Update);
    CHook::InlineHook("_ZN13CWidgetButtonC2EPKcRK14WidgetPositionjj10HIDMapping", &CWidget_hook, &CWidget);
    CHook::InlineHook("_ZN7CWidget10SetEnabledEb", &CWidget__SetEnabled_hook, &CWidget__SetEnabled);
    CHook::InlineHook("_ZN13CWidgetButton4DrawEv", &CWidgetButton__Draw_hook, &CWidgetButton__Draw);
    CHook::InlineHook("_ZN19CWidgetButtonAttack6UpdateEv", &CWidgetButtonAttack__Update_hook, &CWidgetButtonAttack__Update);
    CHook::InlineHook("_ZN20CWidgetButtonVCShoot6UpdateEv", &CWidgetButtonVCShoot__Update_hook, &CWidgetButtonVCShoot__Update);
}

void CWidgetGta::SetTexture(const char *name) {
    m_Sprite.m_pTexture = CUtil::LoadTextureFromDB("mobile", name);
}

bool CWidgetGta::IsReleased(CVector2D *pVecOut) {
    return CHook::CallFunction<bool>(g_libGTASA + (VER_x32 ? 0x002B3484 + 1 : 0x372794), this, pVecOut);
}

bool CWidgetGta::IsTouched(CVector2D *pVecOut) {
    return CHook::CallFunction<bool>(g_libGTASA + (VER_x32 ? 0x002B3324 + 1 : 0x3725D0), this, pVecOut);
}


