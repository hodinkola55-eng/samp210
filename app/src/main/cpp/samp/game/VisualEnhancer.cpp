#include "VisualEnhancer.h"

#include <atomic>
#include <cmath>
#include <cstdint>
#include <dlfcn.h>
#include <mutex>
#include <string>
#include <unordered_map>

#include "../main.h"
#include "../settings.h"
#include "../vendor/armhook/patch.h"
#include "ColourSet.h"
#include "TimeCycle.h"
#include "game.h"

extern uintptr_t g_libGTASA;
extern CSettings* pSettings;
extern CGame* pGame;
extern std::atomic<bool> g_bCustomMapOpen;
void FLog(const char* fmt, ...);

namespace {

inline float ClampF(float v, float lo, float hi) {
    if (v < lo) return lo;
    if (v > hi) return hi;
    return v;
}

inline uint16_t ClampU16(float v) {
    if (v < 0.0f) return 0;
    if (v > 255.0f) return 255;
    return static_cast<uint16_t>(v + 0.5f);
}

inline float Lerp(float a, float b, float t) {
    return a + (b - a) * t;
}

inline float SmoothStep01(float t) {
    t = ClampF(t, 0.0f, 1.0f);
    return t * t * (3.0f - 2.0f * t);
}

struct Rgb {
    float r, g, b;
};

inline Rgb LerpRgb(const Rgb& a, const Rgb& b, float t) {
    return { Lerp(a.r, b.r, t), Lerp(a.g, b.g, t), Lerp(a.b, b.b, t) };
}

struct MoscowKeyframe {
    float hour;
    Rgb amb;        // World / road / building shadow fill (cool slate -> natural depth)
    Rgb ambObj;     // Cars & peds ambient bounce (lifted slightly so vehicles pop cleanly)
    Rgb dir;        // Direct sunlight / horizon key light
    Rgb skyTop;     // Zenith sky
    Rgb skyBot;     // Horizon sky & atmospheric fog
    Rgb cloudsLow;
    Rgb cloudsHi;
    Rgb water;
    float sunSize;
    float spriteBri;
    float groundLights;
    float shadowStr;
    float lightShadowStr;
    float poleShadowStr;
    float farClip;
    float fogStart;
    float illumination;
};

inline MoscowKeyframe LerpKey(const MoscowKeyframe& a, const MoscowKeyframe& b, float t) {
    MoscowKeyframe o{};
    o.hour = Lerp(a.hour, b.hour, t);
    o.amb = LerpRgb(a.amb, b.amb, t);
    o.ambObj = LerpRgb(a.ambObj, b.ambObj, t);
    o.dir = LerpRgb(a.dir, b.dir, t);
    o.skyTop = LerpRgb(a.skyTop, b.skyTop, t);
    o.skyBot = LerpRgb(a.skyBot, b.skyBot, t);
    o.cloudsLow = LerpRgb(a.cloudsLow, b.cloudsLow, t);
    o.cloudsHi = LerpRgb(a.cloudsHi, b.cloudsHi, t);
    o.water = LerpRgb(a.water, b.water, t);
    o.sunSize = Lerp(a.sunSize, b.sunSize, t);
    o.spriteBri = Lerp(a.spriteBri, b.spriteBri, t);
    o.groundLights = Lerp(a.groundLights, b.groundLights, t);
    o.shadowStr = Lerp(a.shadowStr, b.shadowStr, t);
    o.lightShadowStr = Lerp(a.lightShadowStr, b.lightShadowStr, t);
    o.poleShadowStr = Lerp(a.poleShadowStr, b.poleShadowStr, t);
    o.farClip = Lerp(a.farClip, b.farClip, t);
    o.fogStart = Lerp(a.fogStart, b.fogStart, t);
    o.illumination = Lerp(a.illumination, b.illumination, t);
    return o;
}

// 24-hour realistic Moscow palette modeled directly after gc_auth_bg.jpg:
// slate-blue zenith, dusty pewter horizon, deep graphite asphalt, cool shadows, crisp warm lamps.
const MoscowKeyframe kMoscow24h[] = {
    // 00:00 — Deep readable Moscow indigo night
    {  0.0f, { 34, 42, 58}, { 62, 70, 86}, { 46, 56, 74},
             { 12, 18, 30}, { 28, 38, 54}, { 22, 30, 44}, { 36, 46, 62}, { 16, 26, 40},
             0.35f, 2.35f, 2.95f, 150.0f, 140.0f, 130.0f, 680.0f, 115.0f, 1.02f },
    // 04:00 — Pre-dawn deep slate
    {  4.0f, { 36, 44, 60}, { 64, 72, 88}, { 56, 64, 80},
             { 18, 26, 42}, { 44, 52, 68}, { 34, 42, 56}, { 52, 58, 74}, { 22, 32, 46},
             0.55f, 2.25f, 2.80f, 155.0f, 145.0f, 135.0f, 700.0f, 125.0f, 1.03f },
    // 05:30 — Blue hour dawn (gc_auth_bg.jpg mood)
    {  5.5f, { 46, 54, 68}, { 76, 84, 98}, {116, 98, 88},
             { 45, 63, 85}, {112,110,118}, { 74, 80, 92}, {128,118,120}, { 38, 52, 68},
             0.90f, 2.05f, 2.45f, 188.0f, 170.0f, 160.0f, 780.0f, 165.0f, 1.06f },
    // 07:30 — Crisp European morning
    {  7.5f, { 60, 70, 84}, { 90, 98,110}, {210,186,160},
             { 62, 96,136}, {152,162,174}, {148,154,162}, {210,204,198}, { 48, 74, 96},
             1.05f, 1.25f, 1.20f, 200.0f, 182.0f, 170.0f, 880.0f, 225.0f, 1.08f },
    // 10:30 — Clean late morning
    { 10.5f, { 68, 78, 92}, { 98,106,118}, {228,220,206},
             { 58,100,148}, {162,176,192}, {168,176,186}, {224,226,228}, { 50, 82,108},
             1.00f, 1.05f, 0.90f, 208.0f, 190.0f, 175.0f, 940.0f, 255.0f, 1.10f },
    // 13:30 — Realistic midday (cool shadows + neutral-warm sun = GTA 5 feel)
    { 13.5f, { 70, 80, 94}, {100,108,120}, {236,228,214},
             { 56,102,154}, {164,180,196}, {174,182,192}, {230,232,234}, { 48, 84,112},
             1.00f, 1.00f, 0.85f, 212.0f, 192.0f, 178.0f, 960.0f, 265.0f, 1.11f },
    // 16:30 — Late afternoon clarity
    { 16.5f, { 62, 72, 88}, { 94,102,114}, {244,210,170},
             { 58, 94,138}, {162,158,162}, {154,150,154}, {224,200,182}, { 46, 72, 96},
             1.15f, 1.30f, 1.15f, 210.0f, 188.0f, 176.0f, 920.0f, 235.0f, 1.09f },
    // 18:15 — Golden hour dusk
    { 18.25f,{ 54, 64, 82}, { 86, 94,108}, {232,166,120},
             { 48, 72,106}, {148,128,124}, {118,108,112}, {198,158,136}, { 40, 58, 78},
             1.25f, 1.75f, 1.95f, 200.0f, 178.0f, 168.0f, 840.0f, 190.0f, 1.07f },
    // 19:45 — EXACT gc_auth_bg.jpg Moscow blue-hour evening
    { 19.75f,{ 44, 52, 66}, { 74, 82, 96}, {112, 96, 88},
             { 45, 63, 85}, {108,106,114}, { 70, 76, 88}, {118,112,116}, { 32, 46, 62},
             0.80f, 2.20f, 2.70f, 192.0f, 175.0f, 162.0f, 780.0f, 160.0f, 1.05f },
    // 21:30 — Deep evening with bright lamps & crisp asphalt
    { 21.5f, { 38, 46, 62}, { 68, 76, 90}, { 64, 68, 82},
             { 22, 32, 48}, { 54, 62, 78}, { 40, 48, 62}, { 62, 70, 86}, { 22, 34, 50},
             0.45f, 2.35f, 2.90f, 165.0f, 152.0f, 142.0f, 710.0f, 130.0f, 1.03f },
    // 24:00 — Wrap to 00:00
    { 24.0f, { 34, 42, 58}, { 62, 70, 86}, { 46, 56, 74},
             { 12, 18, 30}, { 28, 38, 54}, { 22, 30, 44}, { 36, 46, 62}, { 16, 26, 40},
             0.35f, 2.35f, 2.95f, 150.0f, 140.0f, 130.0f, 680.0f, 115.0f, 1.02f }
};

MoscowKeyframe SampleMoscow24h(float hour) {
    hour = std::fmod(hour, 24.0f);
    if (hour < 0.0f) hour += 24.0f;

    const int n = static_cast<int>(sizeof(kMoscow24h) / sizeof(kMoscow24h[0]));
    for (int i = 0; i < n - 1; ++i) {
        if (hour >= kMoscow24h[i].hour && hour <= kMoscow24h[i + 1].hour) {
            float span = kMoscow24h[i + 1].hour - kMoscow24h[i].hour;
            float t = (span > 0.001f) ? SmoothStep01((hour - kMoscow24h[i].hour) / span) : 0.0f;
            return LerpKey(kMoscow24h[i], kMoscow24h[i + 1], t);
        }
    }
    return kMoscow24h[0];
}

// Locked blue-hour Moscow evening keyframe matching gc_auth_bg.jpg 24/7
MoscowKeyframe SampleMoscowEveningLocked(float hour) {
    MoscowKeyframe base = kMoscow24h[8]; // 19:45 gc_auth_bg.jpg
    float nightness = 0.0f;
    if (hour >= 22.0f || hour < 5.0f) nightness = 0.35f;
    else if (hour >= 10.0f && hour <= 16.0f) nightness = -0.18f;
    float s = 1.0f - nightness * 0.45f;
    base.amb = { base.amb.r * s, base.amb.g * s, base.amb.b * s };
    base.ambObj = { base.ambObj.r * s, base.ambObj.g * s, base.ambObj.b * s };
    base.skyTop = { base.skyTop.r * s, base.skyTop.g * s, base.skyTop.b * s };
    base.skyBot = { base.skyBot.r * s, base.skyBot.g * s, base.skyBot.b * s };
    return base;
}

bool IsOvercastOrRainWeather(uint16_t w) {
    // GTA SA weather IDs: 4=Fog, 7=Cloudy, 8=Rain, 9=Foggy, 12=Cloudy, 15=Cloudy, 16=Rain, 19=Sandstorm
    return w == 4 || w == 7 || w == 8 || w == 9 || w == 12 || w == 15 || w == 16 || w == 19;
}

bool IsRainWeather(uint16_t w) {
    return w == 8 || w == 16;
}

void ApplyKeyframeToColourSet(CColourSet& c, const MoscowKeyframe& k, float briMult, float boost, float weatherWet, bool isSunnyGta5) {
    float satLift = isSunnyGta5 ? (1.0f + 0.10f * boost) : (0.94f + 0.06f * boost);

    c.m_fAmbientRed = ClampF(k.amb.r * briMult, 0.0f, 255.0f);
    c.m_fAmbientGreen = ClampF(k.amb.g * briMult, 0.0f, 255.0f);
    c.m_fAmbientBlue = ClampF(k.amb.b * briMult, 0.0f, 255.0f);

    // Lifted cool sky bounce for cars & skins so metallic curves pop cleanly off dark asphalt
    c.m_fAmbientRed_Obj = ClampF(k.ambObj.r * briMult, 0.0f, 255.0f);
    c.m_fAmbientGreen_Obj = ClampF(k.ambObj.g * briMult, 0.0f, 255.0f);
    c.m_fAmbientBlue_Obj = ClampF(k.ambObj.b * briMult, 0.0f, 255.0f);

    // Directional key light (sun/moon/horizon rim)
    float dirBoost = briMult * (1.0f + 0.10f * boost);
    if (weatherWet > 0.0f) dirBoost *= (1.0f - 0.35f * weatherWet);
    c.m_fAmbientBeforeBrightnessRed = ClampF(k.dir.r * dirBoost, 0.0f, 255.0f);
    c.m_fAmbientBeforeBrightnessGreen = ClampF(k.dir.g * dirBoost, 0.0f, 255.0f);
    c.m_fAmbientBeforeBrightnessBlue = ClampF(k.dir.b * dirBoost, 0.0f, 255.0f);

    // Sky gradient (smooth overcast desaturation if rain/fog)
    Rgb top = k.skyTop;
    Rgb bot = k.skyBot;
    if (isSunnyGta5) {
        top.r *= 0.88f; top.g *= 1.04f; top.b = ClampF(top.b * 1.14f + 8.0f, 0.0f, 255.0f);
        bot.b = ClampF(bot.b * 1.05f, 0.0f, 255.0f);
    }
    if (weatherWet > 0.0f) {
        top = LerpRgb(top, { 52.0f, 62.0f, 76.0f }, 0.65f * weatherWet);
        bot = LerpRgb(bot, { 92.0f, 98.0f, 108.0f }, 0.60f * weatherWet);
    }
    c.m_nSkyTopRed = ClampU16(top.r);
    c.m_nSkyTopGreen = ClampU16(top.g);
    c.m_nSkyTopBlue = ClampU16(top.b);
    c.m_nSkyBottomRed = ClampU16(bot.r);
    c.m_nSkyBottomGreen = ClampU16(bot.g);
    c.m_nSkyBottomBlue = ClampU16(bot.b);

    // Match below-horizon grey to eliminate harsh seam behind distant buildings & water
    CTimeCycle::m_BelowHorizonGrey.red = static_cast<uint8_t>(ClampU16(bot.r * 0.68f));
    CTimeCycle::m_BelowHorizonGrey.green = static_cast<uint8_t>(ClampU16(bot.g * 0.68f));
    CTimeCycle::m_BelowHorizonGrey.blue = static_cast<uint8_t>(ClampU16(bot.b * 0.72f));
    CTimeCycle::m_BelowHorizonGrey.alpha = 255;

    // Clouds match real atmosphere
    c.m_nLowCloudsRed = ClampU16(k.cloudsLow.r);
    c.m_nLowCloudsGreen = ClampU16(k.cloudsLow.g);
    c.m_nLowCloudsBlue = ClampU16(k.cloudsLow.b);
    c.m_nFluffyCloudsBottomRed = ClampU16(k.cloudsHi.r);
    c.m_nFluffyCloudsBottomGreen = ClampU16(k.cloudsHi.g);
    c.m_nFluffyCloudsBottomBlue = ClampU16(k.cloudsHi.b);

    // Coherent realistic river water
    c.m_fWaterRed = ClampF(k.water.r, 0.0f, 255.0f);
    c.m_fWaterGreen = ClampF(k.water.g, 0.0f, 255.0f);
    c.m_fWaterBlue = ClampF(k.water.b, 0.0f, 255.0f);
    c.m_fWaterAlpha = 215.0f;

    // Crisp sun & lamp pools on dark asphalt
    c.m_fSunSize = k.sunSize * (1.0f - 0.55f * weatherWet);
    c.m_fSpriteBrightness = ClampF(k.spriteBri * (1.0f + 0.12f * boost + 0.25f * weatherWet), 0.3f, 3.6f);
    c.m_fLightsOnGroundBrightness = ClampF(k.groundLights * (1.0f + 0.15f * boost + 0.35f * weatherWet), 0.3f, 4.0f);

    // Shadows (calibrated further below by user shadow setting)
    c.m_nShadowStrength = ClampU16(k.shadowStr * (1.0f - 0.25f * weatherWet));
    c.m_nLightShadowStrength = ClampU16(k.lightShadowStr * (1.0f - 0.20f * weatherWet));
    c.m_nPoleShadowStrength = ClampU16(k.poleShadowStr * (1.0f - 0.20f * weatherWet));

    // Car/world highlight clarity
    c.m_fIllumination = ClampF(k.illumination * (1.0f + 0.08f * boost), 0.85f, 1.45f);
    c.m_nHighLightMinIntensity = isSunnyGta5 ? 12 : 8;

    // Subtle balanced color grading (cool shadows, clean neutral-warm highlights)
    c.m_vRedGrade.x = ClampF(0.99f + (isSunnyGta5 ? 0.05f : 0.02f) * boost, 0.85f, 1.25f);
    c.m_vGreenGrade.y = ClampF(satLift, 0.85f, 1.25f);
    c.m_vBlueGrade.z = ClampF(1.02f + (isSunnyGta5 ? 0.04f : 0.06f) * boost, 0.85f, 1.30f);

    // Keep base farClip / fogStart realistic (scaled cleanly by user drawDistance slider below)
    c.m_fFarClip = k.farClip;
    c.m_fFogStart = k.fogStart * (weatherWet > 0.0f ? (1.0f - 0.32f * weatherWet) : 1.0f);
}

// ======================= Safe GLSL ES 1.00 Realism Shader Hook =======================

constexpr uint32_t kFlagEnvMap       = 0x0000040u;
constexpr uint32_t kFlagFog          = 0x0000400u;
constexpr uint32_t kFlagWater        = 0x0080000u;
constexpr uint32_t kFlagSphereEnvMap = 0x1000000u;

using RQShaderBuildSourceFn = int (*)(uint32_t flags, const char** pxlsrc, const char** vtxsrc);
RQShaderBuildSourceFn g_origBuildSource = nullptr;
std::mutex g_shaderCacheMtx;
std::unordered_map<uint32_t, std::string> g_patchedPxlCache;
std::atomic<bool> g_loggedSpherePatch{false};
std::atomic<bool> g_loggedWorldPatch{false};

bool HasBalancedBraces(const std::string& s) {
    int depth = 0;
    for (char ch : s) {
        if (ch == '{') ++depth;
        else if (ch == '}') {
            if (--depth < 0) return false;
        }
    }
    return depth == 0;
}

bool ReplaceFirst(std::string& s, const char* target, const char* replacement) {
    size_t pos = s.find(target);
    if (pos == std::string::npos) return false;
    s.replace(pos, std::char_traits<char>::length(target), replacement);
    return true;
}

bool InjectBeforeAnchor(std::string& s, const char* snippet) {
    const char* a1 = "gl_FragColor = fcolor;";
    size_t pos = s.find(a1);
    if (pos == std::string::npos) {
        const char* a2 = "gl_FragColor=fcolor;";
        pos = s.find(a2);
    }
    if (pos == std::string::npos) return false;
    s.insert(pos, snippet);
    return true;
}

std::string PatchPixelShader(uint32_t flags, const char* origPxl) {
    std::string src(origPxl);
    bool modified = false;

    const bool hasFragFcolor = (src.find("gl_FragColor = fcolor;") != std::string::npos) ||
                               (src.find("gl_FragColor=fcolor;") != std::string::npos);
    if (!hasFragFcolor) return "";

    // 1. Boost metallic sun/streetlamp specular highlight on vehicles
    if (ReplaceFirst(src, "fcolor.xyz += Out_Spec;", "fcolor.xyz += Out_Spec * 1.55;") ||
        ReplaceFirst(src, "fcolor.xyz+=Out_Spec;", "fcolor.xyz += Out_Spec * 1.55;")) {
        modified = true;
    }

    // 2. Car paint & glass Fresnel clearcoat (real-time sphere envmap)
    if ((flags & kFlagSphereEnvMap) != 0 &&
        src.find("Out_Refl") != std::string::npos &&
        src.find("EnvMap") != std::string::npos &&
        src.find("EnvMapCoefficient") != std::string::npos) {
        static const char* kCarClearcoatSphere =
            "{\n"
            "  mediump vec3 gcRn = normalize(Out_Refl + vec3(0.0, 0.0, 0.001));\n"
            "  mediump float gcNdV = clamp(abs(gcRn.z), 0.0, 1.0);\n"
            "  mediump float gcFr = 1.0 - gcNdV;\n"
            "  mediump float gcFr2 = gcFr * gcFr;\n"
            "  mediump float gcFr3 = gcFr2 * gcFr;\n"
            "  mediump float gcXyL = max(length(gcRn.xy), 0.001);\n"
            "  mediump vec2 gcEp = (gcRn.xy / gcXyL) * (gcRn.z * 0.5 + 0.5);\n"
            "  gcEp = clamp(gcEp * 0.5 + vec2(0.5, 0.5), 0.002, 0.998);\n"
            "  mediump vec3 gcEnv = texture2D(EnvMap, gcEp).rgb;\n"
            "  mediump float gcL = clamp(dot(fcolor.rgb, vec3(0.299, 0.587, 0.114)) + 0.22, 0.20, 1.0);\n"
            "  mediump vec3 gcSky = mix(vec3(0.16, 0.20, 0.27), vec3(0.42, 0.52, 0.66), clamp(gcRn.z * 0.5 + 0.5, 0.0, 1.0)) * gcL;\n"
            "  mediump vec3 gcCoat = max(gcEnv, gcSky);\n"
            "  mediump float gcReflAmt = clamp(EnvMapCoefficient * 0.55 + gcFr3 * 0.42, 0.0, 0.58);\n"
            "  fcolor.rgb = mix(fcolor.rgb, gcCoat, gcReflAmt);\n"
            "  fcolor.rgb += gcSky * (gcFr2 * gcFr2 * 0.20);\n"
            "}\n";
        if (InjectBeforeAnchor(src, kCarClearcoatSphere)) {
            modified = true;
            if (!g_loggedSpherePatch.exchange(true)) {
                FLog("[RealismShader] Patched sphere envmap car clearcoat (flags=0x%x)", flags);
            }
        }
    } else if ((flags & kFlagEnvMap) != 0 &&
               src.find("Out_Tex1") != std::string::npos &&
               src.find("EnvMap") != std::string::npos &&
               src.find("EnvMapCoefficient") != std::string::npos) {
        // Static envmap car finish enhancement
        static const char* kCarStaticEnv =
            "{\n"
            "  mediump vec3 gcEnvS = texture2D(EnvMap, Out_Tex1).rgb;\n"
            "  mediump float gcLS = clamp(dot(fcolor.rgb, vec3(0.299, 0.587, 0.114)) + 0.20, 0.22, 1.0);\n"
            "  fcolor.rgb = mix(fcolor.rgb, max(fcolor.rgb, gcEnvS * gcLS * 1.25), clamp(EnvMapCoefficient * 0.45, 0.0, 0.32));\n"
            "}\n";
        if (InjectBeforeAnchor(src, kCarStaticEnv)) {
            modified = true;
        }
    }

    // 3. Realistic Moscow river water tint (3D world water only)
    if ((flags & kFlagWater) != 0 && (flags & kFlagFog) != 0) {
        static const char* kWaterReal =
            "{\n"
            "  mediump float gcWl = dot(fcolor.rgb, vec3(0.299, 0.587, 0.114));\n"
            "  fcolor.rgb = mix(fcolor.rgb, vec3(gcWl) * vec3(0.76, 0.88, 1.04), 0.38);\n"
            "}\n";
        if (InjectBeforeAnchor(src, kWaterReal)) {
            modified = true;
        }
    } else if ((flags & kFlagFog) != 0) {
        // 4. Lightweight soft ACES filmic curve + Moscow cool-shadow split toning (3D world only; never 2D UI)
        static const char* kWorldFilmic =
            "{\n"
            "  mediump vec3 gcC = max(fcolor.rgb * 1.12, vec3(0.0));\n"
            "  mediump float gcLum = dot(gcC, vec3(0.299, 0.587, 0.114));\n"
            "  gcC = mix(vec3(gcLum), gcC, 0.94);\n"
            "  mediump vec3 gcTint = mix(vec3(0.93, 0.97, 1.05), vec3(1.03, 1.00, 0.96), clamp(gcLum * 1.25, 0.0, 1.0));\n"
            "  gcC *= gcTint;\n"
            "  mediump vec3 gcAces = (gcC * (2.51 * gcC + 0.03)) / (gcC * (2.43 * gcC + 0.59) + 0.14);\n"
            "  fcolor.rgb = mix(fcolor.rgb, clamp(gcAces, 0.0, 1.0), 0.52);\n"
            "}\n";
        if (InjectBeforeAnchor(src, kWorldFilmic)) {
            modified = true;
            if (!g_loggedWorldPatch.exchange(true)) {
                FLog("[RealismShader] Patched world filmic tone curve (flags=0x%x)", flags);
            }
        }
    }

    if (!modified || !HasBalancedBraces(src)) return "";
    return src;
}

int RQShader_BuildSource_hook(uint32_t flags, const char** pxlsrc, const char** vtxsrc) {
    if (!g_origBuildSource) return 0;
    int res = g_origBuildSource(flags, pxlsrc, vtxsrc);
    if (!res || !pxlsrc || !*pxlsrc) return res;

    // Fast path: skip 2D UI / untagged shaders
    if ((flags & (kFlagFog | kFlagEnvMap | kFlagSphereEnvMap)) == 0) {
        return res;
    }

    std::lock_guard<std::mutex> lock(g_shaderCacheMtx);
    auto it = g_patchedPxlCache.find(flags);
    if (it != g_patchedPxlCache.end()) {
        if (!it->second.empty()) {
            *pxlsrc = it->second.c_str();
        }
        return res;
    }

    std::string patched = PatchPixelShader(flags, *pxlsrc);
    auto [insIt, _] = g_patchedPxlCache.emplace(flags, std::move(patched));
    if (!insIt->second.empty()) {
        *pxlsrc = insIt->second.c_str();
    }
    return res;
}

} // namespace

void InstallRealismShaderHook() {
#if !VER_x32
    if (!CHook::lib) return;
    void* sym = dlsym(CHook::lib, "_ZN8RQShader11BuildSourceEjPPKcS2_");
    if (!sym) {
        FLog("[RealismShader] BuildSource symbol not found; running Timecyc realism only");
        return;
    }
    CHook::InlineHook(sym, (void*)RQShader_BuildSource_hook, (void**)&g_origBuildSource);
    FLog("[RealismShader] BuildSource hook installed at %p", sym);
#endif
}

void ApplyVisualEnhancer() {
    if (!pSettings || !g_libGTASA || g_bCustomMapOpen.load()) return;

    const stSettings& s = pSettings->Get();
    CColourSet& c = CTimeCycle::m_CurrentColours;

    const bool inInterior = (pGame != nullptr && pGame->GetActiveInterior() != 0);

    float ddNorm = ClampF(static_cast<float>(s.iDrawDistance) / 100.0f, 0.30f, 1.0f);
    float briMult = 0.78f + (ClampF(static_cast<float>(s.iBrightness), 20.0f, 100.0f) / 100.0f) * 0.44f;
    float boost = ClampF(static_cast<float>(s.iColorBoost) / 100.0f, 0.0f, 1.0f);

    if (!inInterior && s.iAtmosphere >= 1 && s.iAtmosphere <= 3) {
        float gameHour = 19.75f;
        uint16_t oldW = 0, newW = 0;
#if !VER_x32
        uint8_t hh = *reinterpret_cast<uint8_t*>(g_libGTASA + 0xBBBC1A);
        uint8_t mm = *reinterpret_cast<uint8_t*>(g_libGTASA + 0xBBBC1B);
        gameHour = static_cast<float>(hh % 24) + static_cast<float>(mm % 60) / 60.0f;
        oldW = *reinterpret_cast<uint16_t*>(g_libGTASA + 0xD216F0);
        newW = *reinterpret_cast<uint16_t*>(g_libGTASA + 0xD216F2);
#endif
        float weatherWet = 0.0f;
        if (IsRainWeather(oldW) || IsRainWeather(newW)) weatherWet = 0.85f;
        else if (IsOvercastOrRainWeather(oldW) || IsOvercastOrRainWeather(newW)) weatherWet = 0.50f;

        if (s.iAtmosphere == 1) {
            // Реализм: full 24h Moscow photorealism matching gc_auth_bg.jpg
            MoscowKeyframe k = SampleMoscow24h(gameHour);
            ApplyKeyframeToColourSet(c, k, briMult, boost, weatherWet, false);
        } else if (s.iAtmosphere == 2) {
            // GTA 5: crisp sunlit clarity, steel-blue shadows, vivid clearcoat reflections
            MoscowKeyframe k = SampleMoscow24h(gameHour);
            ApplyKeyframeToColourSet(c, k, briMult * 1.03f, boost, weatherWet * 0.7f, true);
        } else {
            // Вечер MSK: locked gc_auth_bg.jpg blue-hour atmosphere 24/7
            MoscowKeyframe k = SampleMoscowEveningLocked(gameHour);
            ApplyKeyframeToColourSet(c, k, briMult, boost, weatherWet, false);
        }
    } else {
        // Vanilla / Interior: clean user brightness without overriding interior lighting
        if (fabsf(briMult - 1.0f) > 0.02f) {
            c.m_fAmbientRed = ClampF(c.m_fAmbientRed * briMult, 0.0f, 255.0f);
            c.m_fAmbientGreen = ClampF(c.m_fAmbientGreen * briMult, 0.0f, 255.0f);
            c.m_fAmbientBlue = ClampF(c.m_fAmbientBlue * briMult, 0.0f, 255.0f);
        }
    }

    // Balanced mobile-friendly draw distance & atmospheric fog pushback
    if (!inInterior) {
        float farScale = 0.62f + ddNorm * 0.76f; // capped sensibly for smooth Mali FPS + deep fog
        c.m_fFarClip = ClampF(c.m_fFarClip * farScale, 320.0f, 1280.0f);
        float fogScale = 0.60f + ddNorm * 0.90f;
        c.m_fFogStart = ClampF(c.m_fFogStart * fogScale, 45.0f, c.m_fFarClip * 0.72f);
        c.m_fLodDistMult = ClampF(0.85f + ddNorm * 0.95f, 0.8f, 1.85f);
    }

    // Realistic shadow strength tuning
    if (s.iShadows <= 0) {
        c.m_nShadowStrength = 0;
        c.m_nLightShadowStrength = 0;
        c.m_nPoleShadowStrength = 0;
    } else if (s.iShadows == 1) {
        c.m_nShadowStrength = ClampU16(c.m_nShadowStrength * 0.85f);
        c.m_nLightShadowStrength = ClampU16(c.m_nLightShadowStrength * 0.85f);
        c.m_nPoleShadowStrength = ClampU16(c.m_nPoleShadowStrength * 0.85f);
    } else {
        c.m_nShadowStrength = ClampU16(std::fmax(static_cast<float>(c.m_nShadowStrength), 170.0f) * 1.12f);
        c.m_nLightShadowStrength = ClampU16(std::fmax(static_cast<float>(c.m_nLightShadowStrength), 155.0f) * 1.12f);
        c.m_nPoleShadowStrength = ClampU16(std::fmax(static_cast<float>(c.m_nPoleShadowStrength), 145.0f) * 1.10f);
        if (c.m_nShadowStrength > 228) c.m_nShadowStrength = 228;
        if (c.m_nLightShadowStrength > 210) c.m_nLightShadowStrength = 210;
        if (c.m_nPoleShadowStrength > 195) c.m_nPoleShadowStrength = 195;
    }
}
