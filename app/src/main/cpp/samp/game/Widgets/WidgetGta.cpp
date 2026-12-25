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
#include "game/RW/RenderWare.h"
#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstring>
#include <mutex>
#include <unordered_map>
#include <vector>

extern CNetGame *pNetGame;
extern CGame *pGame;
extern CSettings *pSettings;
extern bool bGameInited;
extern bool ShouldHideFireButtons();
extern bool IsAimToggleActive();

namespace {

enum HudIconSlot : int {
    ICON_NONE = -1,
    ICON_RUN = 0,
    ICON_JUMP = 1,
    ICON_CROUCH = 2,
    ICON_FIST = 3,
    ICON_SHOOT = 4,
    ICON_RELOAD = 5,
    ICON_SWAP_GUN = 6,
    ICON_ENTER_CAR = 7,
    ICON_EXIT_CAR = 8,
    ICON_STEER_LEFT = 9,
    ICON_STEER_RIGHT = 10,
    ICON_GAS = 11,
    ICON_BRAKE = 12,
    ICON_HANDBRAKE = 13,
    ICON_HORN = 14,
    ICON_CAMERA = 15,
    ICON_DIVE = 16,
    ICON_PARACHUTE = 17,
    ICON_AIM = 18,
    ICON_COUNT = 19
};

struct PendingIcon {
    int width = 0;
    int height = 0;
    std::vector<uint8_t> rgba;
    bool ready = false;
};

static std::mutex s_iconMtx;
static std::atomic<bool> s_anyIconPending{false};
static PendingIcon s_pendingIcons[ICON_COUNT];
static RwRaster* s_iconRasters[ICON_COUNT] = {};
static int s_iconSrcW[ICON_COUNT] = {};
static int s_iconSrcH[ICON_COUNT] = {};
static std::unordered_map<const CWidgetButton*, int> s_widgetIconMap;

static void UploadPendingIcons()
{
    if (!s_anyIconPending.load(std::memory_order_acquire)) return;
    std::lock_guard<std::mutex> lock(s_iconMtx);
    s_anyIconPending.store(false, std::memory_order_release);
    for (int i = 0; i < ICON_COUNT; i++) {
        PendingIcon& p = s_pendingIcons[i];
        if (!p.ready) continue;
        p.ready = false;
        if (p.width <= 0 || p.height <= 0 || p.rgba.size() < static_cast<size_t>(p.width) * static_cast<size_t>(p.height) * 4u) {
            p.rgba.clear();
            continue;
        }
        RwImage* img = RwImageCreate(p.width, p.height, 32);
        if (!img) {
            p.rgba.clear();
            continue;
        }
        RwImageAllocatePixels(img);
        if (!img->cpPixels || img->stride <= 0) {
            RwImageDestroy(img);
            p.rgba.clear();
            continue;
        }
        const size_t srcStride = static_cast<size_t>(p.width) * 4u;
        const size_t copyBytes = std::min(srcStride, static_cast<size_t>(img->stride));
        for (int y = 0; y < p.height && y < img->height; y++) {
            memcpy(img->cpPixels + static_cast<size_t>(y) * static_cast<size_t>(img->stride),
                   p.rgba.data() + static_cast<size_t>(y) * srcStride,
                   copyBytes);
        }
        RwInt32 rw = 0, rh = 0, rd = 0, rflags = 0;
        RwImageFindRasterFormat(img, rwRASTERTYPETEXTURE, &rw, &rh, &rd, &rflags);
        RwRaster* raster = RwRasterCreate(rw, rh, rd, rflags);
        if (raster) {
            RwRaster* updated = RwRasterSetFromImage(raster, img);
            if (updated) {
                if (s_iconRasters[i]) {
                    RwRasterDestroy(s_iconRasters[i]);
                }
                s_iconRasters[i] = updated;
                s_iconSrcW[i] = p.width;
                s_iconSrcH[i] = p.height;
                if (updated->width != p.width || updated->height != p.height) {
                    FLog("WidgetIcons[%d]: src=%dx%d raster=%dx%d", i, p.width, p.height, updated->width, updated->height);
                }
            } else {
                RwRasterDestroy(raster);
            }
        }
        RwImageDestroy(img);
        p.rgba.clear();
        p.rgba.shrink_to_fit();
    }
}

static void SetWidgetVert(RwIm2DVertex& v, float x, float y, float u, float tv, uint8_t r, uint8_t g, uint8_t b, uint8_t a)
{
    RwIm2DVertexSetScreenX(&v, x);
    RwIm2DVertexSetScreenY(&v, y);
    RwIm2DVertexSetScreenZ(&v, 0.0f);
    RwIm2DVertexSetRecipCameraZ(&v, 1.0f);
    RwIm2DVertexSetIntRGBA(&v, r, g, b, a);
    RwIm2DVertexSetU(&v, u, 1.0f);
    RwIm2DVertexSetV(&v, tv, 1.0f);
}

static void DrawGlassDisc(float cx, float cy, float radius, float borderW,
                          uint8_t fr, uint8_t fg, uint8_t fb, uint8_t fa,
                          uint8_t br, uint8_t bg, uint8_t bb, uint8_t ba)
{
    constexpr int kSegs = 40;
    constexpr float kTwoPi = 6.2831853f;
    RwIm2DVertex fillVerts[kSegs * 3];
    RwIm2DVertex ringVerts[kSegs * 6];
    const float rIn = std::max(1.0f, radius - borderW);
    int fi = 0, ri = 0;
    for (int i = 0; i < kSegs; i++) {
        float a0 = (kTwoPi * i) / kSegs;
        float a1 = (kTwoPi * (i + 1)) / kSegs;
        float c0 = cosf(a0), s0 = sinf(a0);
        float c1 = cosf(a1), s1 = sinf(a1);
        SetWidgetVert(fillVerts[fi++], cx, cy, 0.0f, 0.0f, fr, fg, fb, fa);
        SetWidgetVert(fillVerts[fi++], cx + c0 * rIn, cy + s0 * rIn, 0.0f, 0.0f, fr, fg, fb, fa);
        SetWidgetVert(fillVerts[fi++], cx + c1 * rIn, cy + s1 * rIn, 0.0f, 0.0f, fr, fg, fb, fa);

        float ix0 = cx + c0 * rIn, iy0 = cy + s0 * rIn;
        float ox0 = cx + c0 * radius, oy0 = cy + s0 * radius;
        float ix1 = cx + c1 * rIn, iy1 = cy + s1 * rIn;
        float ox1 = cx + c1 * radius, oy1 = cy + s1 * radius;
        SetWidgetVert(ringVerts[ri++], ix0, iy0, 0.0f, 0.0f, br, bg, bb, ba);
        SetWidgetVert(ringVerts[ri++], ox0, oy0, 0.0f, 0.0f, br, bg, bb, ba);
        SetWidgetVert(ringVerts[ri++], ox1, oy1, 0.0f, 0.0f, br, bg, bb, ba);
        SetWidgetVert(ringVerts[ri++], ix0, iy0, 0.0f, 0.0f, br, bg, bb, ba);
        SetWidgetVert(ringVerts[ri++], ox1, oy1, 0.0f, 0.0f, br, bg, bb, ba);
        SetWidgetVert(ringVerts[ri++], ix1, iy1, 0.0f, 0.0f, br, bg, bb, ba);
    }
    RwIm2DRenderPrimitive(rwPRIMTYPETRILIST, fillVerts, fi);
    RwIm2DRenderPrimitive(rwPRIMTYPETRILIST, ringVerts, ri);
}

static void DrawIconQuad(RwRaster* raster, int srcW, int srcH, float cx, float cy, float halfSz, uint8_t r, uint8_t g, uint8_t b, uint8_t a)
{
    if (!raster) return;
    float uMax = (raster->width > 0 && srcW > 0) ? std::min(1.0f, static_cast<float>(srcW) / static_cast<float>(raster->width)) : 1.0f;
    float vMax = (raster->height > 0 && srcH > 0) ? std::min(1.0f, static_cast<float>(srcH) / static_cast<float>(raster->height)) : 1.0f;
    RwRenderStateSet(rwRENDERSTATETEXTUREFILTER, RWRSTATE(rwFILTERLINEAR));
    RwRenderStateSet(rwRENDERSTATETEXTURERASTER, RWRSTATE(raster));
    RwIm2DVertex q[6];
    float x1 = cx - halfSz, y1 = cy - halfSz;
    float x2 = cx + halfSz, y2 = cy + halfSz;
    SetWidgetVert(q[0], x1, y1, 0.0f, 0.0f, r, g, b, a);
    SetWidgetVert(q[1], x2, y1, uMax, 0.0f, r, g, b, a);
    SetWidgetVert(q[2], x2, y2, uMax, vMax, r, g, b, a);
    SetWidgetVert(q[3], x1, y1, 0.0f, 0.0f, r, g, b, a);
    SetWidgetVert(q[4], x2, y2, uMax, vMax, r, g, b, a);
    SetWidgetVert(q[5], x1, y2, 0.0f, vMax, r, g, b, a);
    RwIm2DRenderPrimitive(rwPRIMTYPETRILIST, q, 6);
    RwRenderStateSet(rwRENDERSTATETEXTURERASTER, RWRSTATE(NULL));
}

static int MapNameToIcon(const char* name)
{
    if (!name || !name[0]) return ICON_NONE;
    if (!strcmp(name, "accelerate")) return ICON_GAS;
    if (!strcmp(name, "brake")) return ICON_BRAKE;
    if (!strcmp(name, "handbrake")) return ICON_HANDBRAKE;
    if (!strcmp(name, "horn")) return ICON_HORN;
    if (!strcmp(name, "hud_car")) return ICON_ENTER_CAR;
    if (!strcmp(name, "punch")) return ICON_FIST;
    if (!strcmp(name, "shoot") || !strcmp(name, "leftshoot")) return ICON_SHOOT;
    if (!strcmp(name, "cam-toggle")) return ICON_CAMERA;
    if (!strcmp(name, "hud_swapgun")) return ICON_SWAP_GUN;
    if (!strcmp(name, "hud_dive")) return ICON_DIVE;
    if (!strcmp(name, "hud_parachute")) return ICON_PARACHUTE;
    if (!strcmp(name, "hud_reload")) return ICON_RELOAD;
    if (!strcmp(name, "hud_jump")) return ICON_JUMP;
    if (!strcmp(name, "hud_crouch")) return ICON_CROUCH;
    if (!strcmp(name, "hud_sprint")) return ICON_RUN;
    return ICON_NONE;
}

static int ResolveWidgetIcon(CWidgetButton* thiz)
{
    if (!thiz) return ICON_NONE;
    int slot = ICON_NONE;

    switch (thiz->m_HIDMapping) {
        case HID_MAPPING_SPRINT: slot = ICON_RUN; break;
        case HID_MAPPING_JUMP: slot = ICON_JUMP; break;
        case HID_MAPPING_CROUCH: slot = ICON_CROUCH; break;
        case HID_MAPPING_ATTACK: slot = ICON_FIST; break;
        case HID_MAPPING_ALT_ATTACK: slot = ICON_SHOOT; break;
        case HID_MAPPING_ENTER_CAR: slot = ICON_ENTER_CAR; break;
        case HID_MAPPING_BRAKE: slot = ICON_BRAKE; break;
        case HID_MAPPING_HANDBRAKE: slot = ICON_HANDBRAKE; break;
        case HID_MAPPING_ACCELERATE: slot = ICON_GAS; break;
        case HID_MAPPING_HORN: slot = ICON_HORN; break;
        case HID_MAPPING_VEHICLE_STEER_LEFT: slot = ICON_STEER_LEFT; break;
        case HID_MAPPING_VEHICLE_STEER_RIGHT: slot = ICON_STEER_RIGHT; break;
        case HID_MAPPING_SWAP_WEAPONS_AND_PURCHASE: slot = ICON_SWAP_GUN; break;
        case HID_MAPPING_CAMERA_CLOSER:
        case HID_MAPPING_CAMERA_FARTHER: slot = ICON_CAMERA; break;
        case HID_MAPPING_ENTER_AND_EXIT_TARGETING: slot = ICON_AIM; break;
        default: break;
    }

    if (slot == ICON_NONE && CTouchInterface::m_pWidgets) {
        auto** w = CTouchInterface::m_pWidgets;
        if (thiz == w[WidgetIDs::WIDGET_ENTER_CAR]) slot = ICON_ENTER_CAR;
        else if (thiz == w[WidgetIDs::WIDGET_ATTACK]) slot = ICON_FIST;
        else if (thiz == w[WidgetIDs::WIDGET_VC_SHOOT] || thiz == w[WidgetIDs::WIDGET_VC_SHOOT_ALT]) slot = ICON_SHOOT;
        else if (thiz == w[WidgetIDs::WIDGET_ACCELERATE]) slot = ICON_GAS;
        else if (thiz == w[WidgetIDs::WIDGET_BRAKE]) slot = ICON_BRAKE;
        else if (thiz == w[WidgetIDs::WIDGET_HANDBRAKE]) slot = ICON_HANDBRAKE;
        else if (thiz == w[WidgetIDs::WIDGET_VEHICLE_STEER_LEFT]) slot = ICON_STEER_LEFT;
        else if (thiz == w[WidgetIDs::WIDGET_VEHICLE_STEER_RIGHT]) slot = ICON_STEER_RIGHT;
        else if (thiz == w[WidgetIDs::WIDGET_HORN]) slot = ICON_HORN;
        else if (thiz == w[WidgetIDs::WIDGET_CAM_TOGGLE]) slot = ICON_CAMERA;
        else if (thiz == w[WidgetIDs::WIDGET_SWAP_WEAPONS]) slot = ICON_SWAP_GUN;
        else if (thiz == w[WidgetIDs::WIDGET_BUTTON_SPRINT] || thiz == w[WidgetIDs::WIDGET_BUTTON_SWIM]) slot = ICON_RUN;
        else if (thiz == w[WidgetIDs::WIDGET_BUTTON_CROUCH]) slot = ICON_CROUCH;
        else if (thiz == w[WidgetIDs::WIDGET_BUTTON_DIVE]) slot = ICON_DIVE;
        else if (thiz == w[WidgetIDs::WIDGET_ENTER_TARGETING] || thiz == w[WidgetIDs::WIDGET_EXIT_TARGETING]) slot = ICON_AIM;
    }

    if (slot == ICON_NONE) {
        auto it = s_widgetIconMap.find(thiz);
        if (it != s_widgetIconMap.end()) slot = it->second;
    }

    // Dynamic contextual icons (NEVER call FindPlayerPed before game pools & netgame are ready!)
    if (pNetGame && bGameInited && pGame) {
        CPlayerPed* ped = pGame->FindPlayerPed();
        if (ped && ped->m_pPed) {
            if (slot == ICON_ENTER_CAR && ped->IsInVehicle()) {
                slot = ICON_EXIT_CAR;
            } else if (slot == ICON_FIST) {
                uint8_t curWep = ped->GetCurrentWeapon();
                if (curWep >= 22 && curWep <= 38) {
                    slot = ICON_SHOOT;
                }
            }
        }
    }
    return slot;
}

static bool DrawStyledWidgetButton(CWidgetButton* thiz, int iconSlot)
{
    if (iconSlot < 0 || iconSlot >= ICON_COUNT) return false;
    if (!thiz->m_bEnabled || thiz->m_Color.a == 0) return true;

    UploadPendingIcons();
    RwRaster* raster = s_iconRasters[iconSlot];
    if (!raster) return false; // Fall back to stock draw until icon finishes loading

    float x1 = std::min(thiz->m_RectScreen.left, thiz->m_RectScreen.right);
    float x2 = std::max(thiz->m_RectScreen.left, thiz->m_RectScreen.right);
    float y1 = std::min(thiz->m_RectScreen.top, thiz->m_RectScreen.bottom);
    float y2 = std::max(thiz->m_RectScreen.top, thiz->m_RectScreen.bottom);
    float bw = x2 - x1;
    float bh = y2 - y1;
    if (bw < 10.0f || bh < 10.0f || bw > 600.0f || bh > 600.0f) return false;

    float cx = (x1 + x2) * 0.5f;
    float cy = (y1 + y2) * 0.5f;
    // Use 0.37 of button rect so adjacent circles have clean separation while hitboxes stay generous
    float radius = std::min(bw, bh) * 0.37f;
    bool pressed = thiz->IsTouched(nullptr);
    if (pressed) radius *= 0.94f;
    float borderW = std::max(1.6f, radius * (pressed ? 0.056f : 0.042f));
    float alphaMul = std::max(0.0f, std::min(1.0f, thiz->m_Color.a / 255.0f));

    uintptr_t prevZTest = 0, prevZWrite = 0, prevAlpha = 0;
    uintptr_t prevSrc = 0, prevDst = 0, prevCull = 0, prevFilter = 0, prevRaster = 0;
    RwRenderStateGet(rwRENDERSTATEZTESTENABLE, &prevZTest);
    RwRenderStateGet(rwRENDERSTATEZWRITEENABLE, &prevZWrite);
    RwRenderStateGet(rwRENDERSTATEVERTEXALPHAENABLE, &prevAlpha);
    RwRenderStateGet(rwRENDERSTATESRCBLEND, &prevSrc);
    RwRenderStateGet(rwRENDERSTATEDESTBLEND, &prevDst);
    RwRenderStateGet(rwRENDERSTATECULLMODE, &prevCull);
    RwRenderStateGet(rwRENDERSTATETEXTUREFILTER, &prevFilter);
    RwRenderStateGet(rwRENDERSTATETEXTURERASTER, &prevRaster);

    RwRenderStateSet(rwRENDERSTATEZTESTENABLE, RWRSTATE(FALSE));
    RwRenderStateSet(rwRENDERSTATEZWRITEENABLE, RWRSTATE(FALSE));
    RwRenderStateSet(rwRENDERSTATEVERTEXALPHAENABLE, RWRSTATE(TRUE));
    RwRenderStateSet(rwRENDERSTATESRCBLEND, RWRSTATE(rwBLENDSRCALPHA));
    RwRenderStateSet(rwRENDERSTATEDESTBLEND, RWRSTATE(rwBLENDINVSRCALPHA));
    RwRenderStateSet(rwRENDERSTATECULLMODE, RWRSTATE(rwCULLMODECULLNONE));
    RwRenderStateSet(rwRENDERSTATETEXTURERASTER, RWRSTATE(NULL));

    if (pressed) {
        DrawGlassDisc(cx, cy, radius, borderW,
            20, 48, 30, static_cast<uint8_t>(208.0f * alphaMul),
            30, 215, 96, static_cast<uint8_t>(255.0f * alphaMul));
        DrawIconQuad(raster, s_iconSrcW[iconSlot], s_iconSrcH[iconSlot], cx, cy, radius * 0.56f, 255, 255, 255, static_cast<uint8_t>(255.0f * alphaMul));
    } else {
        DrawGlassDisc(cx, cy, radius, borderW,
            18, 22, 26, static_cast<uint8_t>(166.0f * alphaMul),
            255, 255, 255, static_cast<uint8_t>(51.0f * alphaMul));
        DrawIconQuad(raster, s_iconSrcW[iconSlot], s_iconSrcH[iconSlot], cx, cy, radius * 0.56f, 245, 246, 248, static_cast<uint8_t>(248.0f * alphaMul));
    }

    RwRenderStateSet(rwRENDERSTATETEXTURERASTER, RWRSTATE(prevRaster));
    RwRenderStateSet(rwRENDERSTATETEXTUREFILTER, RWRSTATE(prevFilter));
    RwRenderStateSet(rwRENDERSTATECULLMODE, RWRSTATE(prevCull));
    RwRenderStateSet(rwRENDERSTATEDESTBLEND, RWRSTATE(prevDst));
    RwRenderStateSet(rwRENDERSTATESRCBLEND, RWRSTATE(prevSrc));
    RwRenderStateSet(rwRENDERSTATEVERTEXALPHAENABLE, RWRSTATE(prevAlpha));
    RwRenderStateSet(rwRENDERSTATEZWRITEENABLE, RWRSTATE(prevZWrite));
    RwRenderStateSet(rwRENDERSTATEZTESTENABLE, RWRSTATE(prevZTest));
    return true;
}

} // namespace

namespace WidgetIcons {
void QueueIcon(int slot, int width, int height, const uint8_t* rgba, size_t byteLen)
{
    if (slot < 0 || slot >= ICON_COUNT || width <= 0 || height <= 0 || !rgba) return;
    size_t expected = static_cast<size_t>(width) * static_cast<size_t>(height) * 4u;
    if (byteLen < expected) return;

    std::lock_guard<std::mutex> lock(s_iconMtx);
    s_pendingIcons[slot].width = width;
    s_pendingIcons[slot].height = height;
    s_pendingIcons[slot].rgba.assign(rgba, rgba + expected);
    s_pendingIcons[slot].ready = true;
    s_anyIconPending.store(true, std::memory_order_release);
}

void DestroyRasters()
{
    for (int i = 0; i < ICON_COUNT; i++) {
        if (s_iconRasters[i]) {
            RwRasterDestroy(s_iconRasters[i]);
            s_iconRasters[i] = nullptr;
        }
        s_iconSrcW[i] = 0;
        s_iconSrcH[i] = 0;
    }
    s_widgetIconMap.clear();
}
}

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
    FLog("New Widget: \"%s\" 0x%llX", name, static_cast<unsigned long long>(reinterpret_cast<uintptr_t>(thiz) - g_libGTASA));

    SetWidgetFromName(name, thiz);
    int iconSlot = MapNameToIcon(name);
    if (iconSlot != ICON_NONE) {
        s_widgetIconMap[thiz] = iconSlot;
    }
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
    if (!pNetGame || !bGameInited)
    {
        CWidgetButton__Draw(thiz);
        return;
    }
    if (ShouldForceHideWidget(thiz))
    {
        ForceHideFireWidget(thiz);
        return;
    }
    int iconSlot = ResolveWidgetIcon(thiz);
    if (iconSlot != ICON_NONE && DrawStyledWidgetButton(thiz, iconSlot))
    {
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


