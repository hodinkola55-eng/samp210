#include "GraphicsTweaks.h"

#include <GLES3/gl32.h>
#include <GLES3/gl3ext.h>
#include <atomic>
#include <cmath>
#include <cstdlib>
#include <cstring>
#include <ctime>
#include <mutex>
#include <string>
#include <vector>

#include "../main.h"
#include "../settings.h"
#include "game.h"
#include "../net/netgame.h"
#include "../vendor/armhook/patch.h"
#include "Coronas.h"
#include "TimeCycle.h"
#include "Timer.h"
#include "Entity/CEntityGTA.h"

extern CSettings* pSettings;
extern CNetGame* pNetGame;

#ifndef GL_TEXTURE_MAX_ANISOTROPY_EXT
#define GL_TEXTURE_MAX_ANISOTROPY_EXT 0x84FE
#endif
#ifndef GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT
#define GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT 0x84FF
#endif

namespace GraphicsTweaks {

namespace {

constexpr int kSkySlots = 3; // 0=day, 1=dusk, 2=night
constexpr int kSvetoforModelId = 18227;

// Traffic light modes & state (0=green, 1=yellow, 2=red, 3=off)
enum TrafficMode : int {
    TL_MODE_AUTO = 0,
    TL_MODE_MANUAL = 1,
    TL_MODE_BLINK = 2,
    TL_MODE_DEFAULT = 3
};

std::atomic<int> g_tlMode{TL_MODE_AUTO};
std::atomic<int> g_tlCars1{0};
std::atomic<int> g_tlCars2{2};
std::atomic<int> g_tlPeds{1};
std::atomic<int> g_tlCycleMs{26000};
std::atomic<int> g_tlPhaseOffsetMs{0};
std::atomic<float> g_tlBright{1.0f};

struct PendingSkyTex {
    int width = 0;
    int height = 0;
    std::vector<uint8_t> rgba;
    bool ready = false;
};

std::mutex s_skyMtx;
PendingSkyTex s_pending[kSkySlots];

GLuint s_skyTex[kSkySlots] = {0, 0, 0};
bool s_skyUploaded[kSkySlots] = {false, false, false};

GLuint s_skyProg = 0;
GLuint s_skyVao = 0;
GLuint s_skyVbo = 0;
bool s_skyProgFailed = false;
bool s_isEs3 = false;
bool s_glVerChecked = false;

GLint s_uCamRight = -1;
GLint s_uCamFwd = -1;
GLint s_uCamUp = -1;
GLint s_uTanHalf = -1;
GLint s_uRot = -1;
GLint s_uWeights = -1;
GLint s_uFogColor = -1;
GLint s_uBright = -1;
GLint s_uTexDay = -1;
GLint s_uTexDusk = -1;
GLint s_uTexNight = -1;
GLint s_uTime = -1;
GLint s_uSunDir = -1;
GLint s_uAtmoMode = -1;

// Anisotropic filtering state
bool s_anisoChecked = false;
bool s_anisoSupported = false;
float s_maxAniso = 1.0f;
float s_desiredAniso = 8.0f;

// Saved hooks
void (*s_origRenderSkyPolys)() = nullptr;
int (*s_origBuildSource)(uint32_t flags, const char** pxlsrc, const char** vtxsrc) = nullptr;
void (*s_origGlTexParameteri)(GLenum target, GLenum pname, GLint param) = nullptr;

uint8_t (*s_origLightForCars1)() = nullptr;
uint8_t (*s_origLightForCars2)() = nullptr;
uint8_t (*s_origLightForCars1Vis)() = nullptr;
uint8_t (*s_origLightForCars2Vis)() = nullptr;
uint8_t (*s_origLightForPeds)() = nullptr;

inline float ClampF(float v, float lo, float hi) {
    return (v < lo) ? lo : (v > hi) ? hi : v;
}

inline int ClampLight(int v) {
    if (v < 0) return 0;
    if (v > 3) return 3;
    return v;
}

inline int64_t NowMonotonicMs() {
    struct timespec ts{};
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return static_cast<int64_t>(ts.tv_sec) * 1000LL + static_cast<int64_t>(ts.tv_nsec / 1000000LL);
}

int GetGfxPreset() {
    if (!pSettings) return 2;
    int p = pSettings->Get().iGfxPreset;
    if (p < 0) return 0;
    if (p > 3) return 3;
    return p;
}

float ComputeTargetAniso() {
    int p = GetGfxPreset();
    if (p == 0) return 1.0f;
    if (p == 1) return 4.0f;
    if (p == 2) return 8.0f;
    return 16.0f;
}

inline void CheckGlVersionOnce() {
    if (s_glVerChecked) return;
    const char* ver = reinterpret_cast<const char*>(glGetString(GL_VERSION));
    if (!ver || !ver[0]) return;
    s_glVerChecked = true;
    if (strstr(ver, "OpenGL ES 3")) {
        s_isEs3 = true;
    }
    FLog("GraphicsTweaks: GL_VERSION=%s (es3=%d)", ver, s_isEs3 ? 1 : 0);
}

void QueryAnisotropyOnce() {
    if (s_anisoChecked) return;
    const char* ext = reinterpret_cast<const char*>(glGetString(GL_EXTENSIONS));
    if (!ext || !ext[0]) return;
    s_anisoChecked = true;
    if (strstr(ext, "GL_EXT_texture_filter_anisotropic")) {
        GLfloat maxVal = 1.0f;
        glGetFloatv(GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT, &maxVal);
        if (maxVal >= 2.0f && std::isfinite(maxVal)) {
            s_anisoSupported = true;
            s_maxAniso = ClampF(maxVal, 1.0f, 16.0f);
            FLog("GraphicsTweaks: Anisotropic filtering supported (max %.0fx)", s_maxAniso);
        }
    }
}

void Hook_glTexParameteri(GLenum target, GLenum pname, GLint param) {
    glTexParameteri(target, pname, param);

    if (target == GL_TEXTURE_2D && pname == GL_TEXTURE_MIN_FILTER) {
        if (param == GL_LINEAR_MIPMAP_LINEAR || param == GL_LINEAR_MIPMAP_NEAREST || param == GL_LINEAR) {
            QueryAnisotropyOnce();
            if (s_anisoSupported) {
                float want = ClampF(s_desiredAniso, 1.0f, s_maxAniso);
                if (want >= 1.0f) {
                    glTexParameterf(GL_TEXTURE_2D, GL_TEXTURE_MAX_ANISOTROPY_EXT, want);
                }
            }
        }
    }
}

bool ReplaceFirst(std::string& s, const char* from, const char* to) {
    size_t pos = s.find(from);
    if (pos == std::string::npos) return false;
    s.replace(pos, strlen(from), to);
    return true;
}

// Surgical pixel-shader wrapper:
//  - Vertex shader is NEVER modified (guarantees intact ped bones, limbs, skinning & animations).
//  - All discard / alphaTest / .a lines are NEVER modified (guarantees zero ped ghosting / holes).
//  - Pure 2D UI / minimap / radar shaders (no lighting & no fog) are skipped 100%.
int Hook_BuildSource(uint32_t flags, const char** pxlsrc, const char** vtxsrc) {
    int ret = s_origBuildSource(flags, pxlsrc, vtxsrc);
    if (!ret || !pxlsrc || !*pxlsrc) return ret;

    const bool hasEnvMap = (flags & (0x40u | 0x1000000u)) != 0;
    const bool isWorld3d = (flags & (0x02u | 0x400u)) != 0;
    if (!hasEnvMap && !isWorld3d) {
        return ret; // Keep minimap, radar, HUD, fonts & 2D sprites untouched!
    }

    static thread_local std::string s_pxlMod;
    s_pxlMod.assign(*pxlsrc);
    bool changed = false;

    if (hasEnvMap) {
        // Real view-angle Fresnel Automotive Clearcoat & Chrome Reflection!
        // Glancing angles reflect rich sky/city light while facing panels keep deep saturated paint.
        if (ReplaceFirst(
                s_pxlMod,
                "fcolor.xyz = mix(fcolor.xyz,ReflTexture.xyz, EnvMapCoefficient);",
                "{ mediump float gcNdv = clamp(abs(Out_Refl.z), 0.0, 1.0); "
                "mediump float gcFres = pow(max(1.0 - gcNdv, 0.0001), 2.6); "
                "mediump float gcEnvMix = clamp(EnvMapCoefficient * (0.72 + gcFres * 1.90), 0.0, 0.68); "
                "mediump vec3 gcRefl = pow(max(ReflTexture.xyz, vec3(0.0001)), vec3(0.90)) * (1.06 + gcFres * 0.58); "
                "fcolor.xyz = mix(fcolor.xyz * (1.0 - gcFres * 0.14), gcRefl, gcEnvMix); }")) {
            changed = true;
        }
        if (ReplaceFirst(
                s_pxlMod,
                "fcolor.xyz = mix(fcolor.xyz, texture2D(EnvMap, Out_Tex1).xyz, EnvMapCoefficient);",
                "{ mediump vec3 gcEnv2 = texture2D(EnvMap, Out_Tex1).xyz * 1.12; "
                "fcolor.xyz = mix(fcolor.xyz, gcEnv2, clamp(EnvMapCoefficient * 1.38, 0.0, 0.52)); }")) {
            changed = true;
        }
    }

    if (isWorld3d) {
        // Photorealistic animated water caustics, deep sapphire absorption & sky sheen
        if (ReplaceFirst(
                s_pxlMod,
                "fcolor *= vec4(Out_Color.xyz * waterDetail * 1.1, Out_Color.w);",
                "{ mediump float gcWd = clamp(waterDetail * 0.55, 0.0, 1.4); "
                "mediump vec3 gcDeepW = vec3(0.05, 0.19, 0.30); "
                "mediump vec3 gcShallowW = vec3(0.14, 0.44, 0.56); "
                "mediump vec3 gcCaust = vec3(0.75, 0.94, 1.0) * pow(max(gcWd * 0.78, 0.0001), 4.2) * 0.55; "
                "fcolor.xyz = mix(fcolor.xyz, mix(gcDeepW, gcShallowW, clamp(gcWd, 0.0, 1.0)), 0.55) * (Out_Color.xyz * (0.72 + gcWd * 0.52)) + gcCaust; "
                "fcolor.w *= Out_Color.w; }")) {
            changed = true;
        }

        // Crisp metallic/paint sunlit specular pop without harsh white blowout
        if (ReplaceFirst(
                s_pxlMod,
                "fcolor.xyz += Out_Spec;",
                "fcolor.xyz += Out_Spec * (1.28 + 0.35 * clamp(dot(Out_Spec, vec3(0.333)), 0.0, 1.0));")) {
            changed = true;
        }

        // Smooth non-linear aerial perspective fog: keeps nearby streets/cars razor sharp, melts skyline naturally
        if (ReplaceFirst(
                s_pxlMod,
                "fcolor.xyz = mix(fcolor.xyz, FogColor, Out_FogAmt);",
                "{ mediump float gcFog = clamp(Out_FogAmt, 0.0, 1.0); "
                "gcFog = gcFog * gcFog * (1.55 - 0.55 * gcFog); "
                "fcolor.xyz = mix(fcolor.xyz, FogColor, gcFog); }")) {
            changed = true;
        }

        // Mega-Realism Filmic ACES Tone Mapping + Natural Split Toning + Grounded Shadows
        // (Preserves .a / discard untouched for clean peds, foliage & UI!)
        if (ReplaceFirst(
                s_pxlMod,
                "gl_FragColor = fcolor;",
                "{ mediump vec3 gcC = max(fcolor.rgb, vec3(0.0)); "
                "gcC *= 1.18; "
                "gcC = clamp((gcC * (2.51 * gcC + 0.03)) / (gcC * (2.43 * gcC + 0.59) + 0.14), 0.0, 1.0); "
                "mediump float gcLum = dot(gcC, vec3(0.2126, 0.7152, 0.0722)); "
                "gcC = mix(vec3(gcLum), gcC, 1.14); "
                "mediump vec3 gcShd = vec3(0.962, 0.985, 1.045); "
                "mediump vec3 gcHi  = vec3(1.042, 1.005, 0.968); "
                "gcC *= mix(gcShd, gcHi, smoothstep(0.18, 0.78, gcLum)); "
                "gcC = clamp((gcC - 0.5) * 1.07 + 0.5, 0.0, 1.0); "
                "fcolor.rgb = gcC; } "
                "gl_FragColor = fcolor;")) {
            changed = true;
        }
    }

    if (changed) {
        *pxlsrc = s_pxlMod.c_str();
    }
    return ret;
}

GLuint CompileShader(GLenum type, const char* src) {
    GLuint sh = glCreateShader(type);
    if (!sh) return 0;
    glShaderSource(sh, 1, &src, nullptr);
    glCompileShader(sh);
    GLint ok = 0;
    glGetShaderiv(sh, GL_COMPILE_STATUS, &ok);
    if (!ok) {
        char log[512]{};
        glGetShaderInfoLog(sh, sizeof(log) - 1, nullptr, log);
        FLog("SkyBox shader compile error: %s", log);
        glDeleteShader(sh);
        return 0;
    }
    return sh;
}

bool EnsureSkyPipeline() {
    if (s_skyProg) return true;
    if (s_skyProgFailed) return false;
    CheckGlVersionOnce();
    if (!s_glVerChecked) return false;

    static const char* kVert =
        "#version 100\n"
        "attribute vec2 aPos;\n"
        "varying vec2 vNdc;\n"
        "void main() {\n"
        "  vNdc = aPos;\n"
        "  gl_Position = vec4(aPos, 0.999, 1.0);\n"
        "}\n";

    static const char* kFrag =
        "#version 100\n"
        "precision mediump float;\n"
        "varying vec2 vNdc;\n"
        "uniform vec3 uCamRight;\n"
        "uniform vec3 uCamFwd;\n"
        "uniform vec3 uCamUp;\n"
        "uniform vec2 uTanHalf;\n"
        "uniform float uRot;\n"
        "uniform float uTime;\n"
        "uniform vec3 uSunDir;\n"
        "uniform vec3 uWeights;\n"
        "uniform vec3 uFogColor;\n"
        "uniform float uBright;\n"
        "uniform float uAtmoMode;\n"
        "uniform sampler2D uTexDay;\n"
        "uniform sampler2D uTexDusk;\n"
        "uniform sampler2D uTexNight;\n"
        "float gcHash(vec2 p){ p = fract(p * vec2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }\n"
        "float gcNoise(vec2 p){ vec2 i = floor(p), f = fract(p); f = f*f*(3.0-2.0*f); return mix(mix(gcHash(i), gcHash(i+vec2(1.0,0.0)), f.x), mix(gcHash(i+vec2(0.0,1.0)), gcHash(i+vec2(1.0,1.0)), f.x), f.y); }\n"
        "float gcFbm(vec2 p){ float v = 0.0, a = 0.54; mat2 m = mat2(0.8, 0.6, -0.6, 0.8); for(int i=0;i<3;i++){ v += a*gcNoise(p); p = m*p*2.05 + vec2(1.7, 9.2); a *= 0.48; } return v; }\n"
        "void main() {\n"
        "  vec3 dir = normalize(uCamFwd + vNdc.x * uTanHalf.x * uCamRight + vNdc.y * uTanHalf.y * uCamUp);\n"
        "  float elev = clamp(dir.z, 0.0, 1.0);\n"
        "  float hz = pow(max(1.0 - elev, 0.0001), 3.4);\n"
        "  vec3 sunD = normalize(uSunDir);\n"
        "  float sunDot = max(dot(dir, sunD), 0.0001);\n"
        "  // True Rayleigh/Mie atmospheric sky palettes for Day / Golden Hour / Deep Night\n"
        "  vec3 daySky = mix(vec3(0.11, 0.34, 0.72), vec3(0.68, 0.82, 0.96), hz);\n"
        "  daySky += vec3(1.0, 0.88, 0.66) * pow(sunDot, 10.0) * 0.42;\n"
        "  daySky += vec3(1.0, 0.96, 0.86) * pow(sunDot, 280.0) * 1.45;\n"
        "  vec3 duskSky = mix(vec3(0.16, 0.17, 0.42), vec3(0.96, 0.52, 0.36), hz);\n"
        "  duskSky += vec3(1.0, 0.46, 0.22) * pow(sunDot, 7.0) * 0.62;\n"
        "  duskSky += vec3(1.0, 0.84, 0.52) * pow(sunDot, 160.0) * 1.5;\n"
        "  vec3 nightSky = mix(vec3(0.015, 0.025, 0.068), vec3(0.065, 0.088, 0.185), hz);\n"
        "  // Moon disc & cool lunar halo at night\n"
        "  vec3 moonD = normalize(vec3(-sunD.x, -sunD.y, 0.48));\n"
        "  float md = max(dot(dir, moonD), 0.0001);\n"
        "  nightSky += vec3(0.28, 0.46, 0.85) * pow(md, 24.0) * 0.35;\n"
        "  nightSky += vec3(0.88, 0.94, 1.0) * smoothstep(0.9965, 0.9978, md) * 1.25;\n"
        "  // Subtle Milky Way + crisp twinkling starfield\n"
        "  if (elev > 0.04) {\n"
        "    float mw = gcFbm(vec2(dir.x * 3.5 + dir.y * 2.2, elev * 4.5));\n"
        "    nightSky += vec3(0.14, 0.18, 0.34) * smoothstep(0.45, 0.88, mw) * elev * 0.55;\n"
        "    vec2 suv = floor(dir.xy / (elev + 0.16) * 95.0);\n"
        "    float st = gcHash(suv);\n"
        "    if (st > 0.986) {\n"
        "      float tw = 0.55 + 0.45 * sin(uTime * 2.6 + st * 90.0);\n"
        "      nightSky += mix(vec3(0.76, 0.88, 1.0), vec3(1.0, 0.90, 0.72), fract(st * 17.0)) * tw * smoothstep(0.04, 0.25, elev) * 0.9;\n"
        "    }\n"
        "  }\n"
        "  vec3 procSky = daySky * uWeights.x + duskSky * uWeights.y + nightSky * uWeights.z;\n"
        "  // Two-layer sunlit volumetric drifting cumulus + high wispy cirrus clouds!\n"
        "  if (elev > 0.025) {\n"
        "    vec2 cuv = dir.xy / (elev + 0.19) * 1.45 + vec2(uTime * 0.008, -uTime * 0.005);\n"
        "    float cBase = gcFbm(cuv);\n"
        "    float cLit  = gcFbm(cuv + sunD.xy * 0.18);\n"
        "    float cloud = smoothstep(0.46, 0.78, cBase) * smoothstep(0.025, 0.18, elev);\n"
        "    float shade = clamp(0.45 + (cBase - cLit) * 2.4 + pow(sunDot, 4.0) * 0.5, 0.0, 1.0);\n"
        "    vec3 cDark = vec3(0.30, 0.36, 0.48) * uWeights.x + vec3(0.28, 0.18, 0.28) * uWeights.y + vec3(0.03, 0.04, 0.09) * uWeights.z;\n"
        "    vec3 cBright = vec3(1.0, 0.98, 0.94) * uWeights.x + vec3(1.0, 0.68, 0.44) * uWeights.y + vec3(0.20, 0.28, 0.44) * uWeights.z;\n"
        "    procSky = mix(procSky, mix(cDark, cBright, shade), cloud * (0.78 * (1.0 - uWeights.z * 0.45)));\n"
        "  }\n"
        "  // Subtle blend with user skybox textures when Winter Twilight (atmo=2) is chosen\n"
        "  float eAng = asin(elev);\n"
        "  float rad = (1.0 - eAng / 1.5707963) * 0.482;\n"
        "  float az = atan(dir.y, dir.x) + uRot;\n"
        "  vec2 uv = vec2(0.5 + cos(az) * rad, 0.5 + sin(az) * rad);\n"
        "  vec3 texSky = texture2D(uTexDay, uv).rgb * uWeights.x + texture2D(uTexDusk, uv).rgb * uWeights.y + texture2D(uTexNight, uv).rgb * uWeights.z;\n"
        "  float texBlend = (uAtmoMode < 0.0) ? 0.0 : ((uAtmoMode > 1.5 && uAtmoMode < 2.5) ? 0.30 : 0.10);\n"
        "  vec3 sky = mix(procSky, texSky * uBright, texBlend) * uBright;\n"
        "  // Crisp horizon atmospheric haze integration\n"
        "  float hBlend = smoothstep(-0.045, 0.08, dir.z);\n"
        "  vec3 outCol = mix(uFogColor, sky, hBlend);\n"
        "  gl_FragColor = vec4(outCol, 1.0);\n"
        "}\n";

    GLuint vs = CompileShader(GL_VERTEX_SHADER, kVert);
    GLuint fs = CompileShader(GL_FRAGMENT_SHADER, kFrag);
    if (!vs || !fs) {
        if (vs) glDeleteShader(vs);
        if (fs) glDeleteShader(fs);
        s_skyProgFailed = true;
        return false;
    }

    GLuint prog = glCreateProgram();
    glAttachShader(prog, vs);
    glAttachShader(prog, fs);
    glBindAttribLocation(prog, 0, "aPos");
    glLinkProgram(prog);
    glDeleteShader(vs);
    glDeleteShader(fs);

    GLint linked = 0;
    glGetProgramiv(prog, GL_LINK_STATUS, &linked);
    if (!linked) {
        char log[512]{};
        glGetProgramInfoLog(prog, sizeof(log) - 1, nullptr, log);
        FLog("SkyBox link error: %s", log);
        glDeleteProgram(prog);
        s_skyProgFailed = true;
        return false;
    }

    s_skyProg = prog;
    s_uCamRight = glGetUniformLocation(prog, "uCamRight");
    s_uCamFwd = glGetUniformLocation(prog, "uCamFwd");
    s_uCamUp = glGetUniformLocation(prog, "uCamUp");
    s_uTanHalf = glGetUniformLocation(prog, "uTanHalf");
    s_uRot = glGetUniformLocation(prog, "uRot");
    s_uWeights = glGetUniformLocation(prog, "uWeights");
    s_uFogColor = glGetUniformLocation(prog, "uFogColor");
    s_uBright = glGetUniformLocation(prog, "uBright");
    s_uTexDay = glGetUniformLocation(prog, "uTexDay");
    s_uTexDusk = glGetUniformLocation(prog, "uTexDusk");
    s_uTexNight = glGetUniformLocation(prog, "uTexNight");
    s_uTime = glGetUniformLocation(prog, "uTime");
    s_uSunDir = glGetUniformLocation(prog, "uSunDir");
    s_uAtmoMode = glGetUniformLocation(prog, "uAtmoMode");

    static const float kQuad[8] = {
        -1.0f, -1.0f,
         1.0f, -1.0f,
        -1.0f,  1.0f,
         1.0f,  1.0f
    };

    GLint prevVao = 0, prevVbo = 0;
    if (s_isEs3) glGetIntegerv(GL_VERTEX_ARRAY_BINDING, &prevVao);
    glGetIntegerv(GL_ARRAY_BUFFER_BINDING, &prevVbo);

    if (s_isEs3) {
        glGenVertexArrays(1, &s_skyVao);
        glBindVertexArray(s_skyVao);
    }
    glGenBuffers(1, &s_skyVbo);
    glBindBuffer(GL_ARRAY_BUFFER, s_skyVbo);
    glBufferData(GL_ARRAY_BUFFER, sizeof(kQuad), kQuad, GL_STATIC_DRAW);
    if (s_isEs3) {
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 2 * sizeof(float), nullptr);
        glBindVertexArray(prevVao);
    }
    glBindBuffer(GL_ARRAY_BUFFER, prevVbo);

    FLog("GraphicsTweaks: SkyBox pipeline ready (es3=%d)", s_isEs3 ? 1 : 0);
    return true;
}

void FlushPendingSkyTextures() {
    for (int i = 0; i < kSkySlots; i++) {
        PendingSkyTex local;
        {
            std::lock_guard<std::mutex> lock(s_skyMtx);
            if (!s_pending[i].ready) continue;
            local = std::move(s_pending[i]);
            s_pending[i] = PendingSkyTex{};
        }
        if (local.width <= 0 || local.height <= 0 || local.rgba.size() < static_cast<size_t>(local.width) * local.height * 4) {
            continue;
        }
        if (!s_skyTex[i]) {
            glGenTextures(1, &s_skyTex[i]);
        }
        GLint prevActive = 0, prevTex = 0;
        glGetIntegerv(GL_ACTIVE_TEXTURE, &prevActive);
        glActiveTexture(GL_TEXTURE0);
        glGetIntegerv(GL_TEXTURE_BINDING_2D, &prevTex);

        glBindTexture(GL_TEXTURE_2D, s_skyTex[i]);
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, local.width, local.height, 0, GL_RGBA, GL_UNSIGNED_BYTE, local.rgba.data());
        glGenerateMipmap(GL_TEXTURE_2D);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR_MIPMAP_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
        s_skyUploaded[i] = true;

        glBindTexture(GL_TEXTURE_2D, prevTex);
        glActiveTexture(prevActive);
        FLog("GraphicsTweaks: Uploaded skybox slot %d (%dx%d)", i, local.width, local.height);
    }
}

void GetCurrentWorldHourMin(uint8_t& outHr, uint8_t& outMin) {
#if !VER_x32
    outHr = *reinterpret_cast<uint8_t*>(g_libGTASA + 0xBBBC1A);
    outMin = *reinterpret_cast<uint8_t*>(g_libGTASA + 0xBBBC1B);
#else
    outHr = 12; outMin = 0;
#endif
    if (pNetGame && pNetGame->m_pNetSet && pNetGame->m_pNetSet->byteWorldTime_Hour <= 23) {
        if (outHr == 12 && outMin == 0 && pNetGame->m_pNetSet->byteWorldTime_Hour != 12) {
            outHr = pNetGame->m_pNetSet->byteWorldTime_Hour;
            outMin = pNetGame->m_pNetSet->byteWorldTime_Minute;
        }
    }
}

void ComputeSkyWeights(float& wDay, float& wDusk, float& wNight, float& bright) {
    uint8_t hr = 12, mn = 0;
    GetCurrentWorldHourMin(hr, mn);
    float t = static_cast<float>(hr % 24) + static_cast<float>(mn % 60) / 60.0f;

    wDay = 0.0f;
    wDusk = 0.0f;
    wNight = 0.0f;
    bright = 0.98f;

    if (t >= 9.0f && t < 17.0f) {
        wDay = 1.0f;
        bright = 0.98f;
    } else if (t >= 17.0f && t < 19.5f) {
        float k = (t - 17.0f) / 2.5f;
        wDay = 1.0f - k;
        wDusk = k;
        bright = 0.96f;
    } else if (t >= 19.5f && t < 21.2f) {
        float k = (t - 19.5f) / 1.7f;
        wDusk = 1.0f - k;
        wNight = k;
        bright = 0.92f;
    } else if (t >= 5.0f && t < 7.0f) {
        float k = (t - 5.0f) / 2.0f;
        wNight = 1.0f - k;
        wDusk = k;
        bright = 0.92f;
    } else if (t >= 7.0f && t < 9.0f) {
        float k = (t - 7.0f) / 2.0f;
        wDusk = 1.0f - k;
        wDay = k;
        bright = 0.96f;
    } else {
        // Deep realistic midnight sky dome
        wNight = 1.0f;
        bright = 0.58f;
    }
}

void Hook_RenderSkyPolys() {
#if !VER_x32
    int preset = GetGfxPreset();
    if (preset <= 0) {
        s_origRenderSkyPolys();
        return;
    }

    bool canSeeOutside = CHook::CallFunction<bool>("_ZN5CGame25CanSeeOutSideFromCurrAreaEv");
    if (!canSeeOutside) {
        s_origRenderSkyPolys();
        return;
    }

    FlushPendingSkyTextures();
    // Procedural Rayleigh/Mie + volumetric cloud sky works even before skybox PNGs finish uploading!
    if (!EnsureSkyPipeline()) {
        s_origRenderSkyPolys();
        return;
    }

    uintptr_t camMatPtr = *reinterpret_cast<uintptr_t*>(g_libGTASA + 0xBBA8D0 + 0x18);
    if (!camMatPtr) {
        s_origRenderSkyPolys();
        return;
    }

    const float* mRight = reinterpret_cast<const float*>(camMatPtr + 0x00);
    const float* mFwd   = reinterpret_cast<const float*>(camMatPtr + 0x10);
    const float* mUp    = reinterpret_cast<const float*>(camMatPtr + 0x20);
    auto vecOk = [](const float* v) {
        return std::isfinite(v[0]) && std::isfinite(v[1]) && std::isfinite(v[2])
            && (v[0] * v[0] + v[1] * v[1] + v[2] * v[2]) > 0.05f;
    };
    if (!vecOk(mRight) || !vecOk(mFwd) || !vecOk(mUp)) {
        s_origRenderSkyPolys();
        return;
    }

    if (!EnsureSkyPipeline()) {
        s_origRenderSkyPolys();
        return;
    }

    GLint prevProg = 0, prevVao = 0, prevVbo = 0, prevEbo = 0, prevActive = 0;
    GLint prevTex0 = 0, prevTex1 = 0, prevTex2 = 0;
    GLint prevVp[4] = {0, 0, 0, 0};
    GLboolean prevDepthMask = GL_TRUE;
    GLboolean prevColorMask[4] = {GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE};

    glGetIntegerv(GL_CURRENT_PROGRAM, &prevProg);
    if (s_isEs3) glGetIntegerv(GL_VERTEX_ARRAY_BINDING, &prevVao);
    glGetIntegerv(GL_ARRAY_BUFFER_BINDING, &prevVbo);
    glGetIntegerv(GL_ELEMENT_ARRAY_BUFFER_BINDING, &prevEbo);
    glGetIntegerv(GL_ACTIVE_TEXTURE, &prevActive);
    glGetIntegerv(GL_VIEWPORT, prevVp);
    glGetBooleanv(GL_DEPTH_WRITEMASK, &prevDepthMask);
    glGetBooleanv(GL_COLOR_WRITEMASK, prevColorMask);

    glActiveTexture(GL_TEXTURE0);
    glGetIntegerv(GL_TEXTURE_BINDING_2D, &prevTex0);
    glActiveTexture(GL_TEXTURE1);
    glGetIntegerv(GL_TEXTURE_BINDING_2D, &prevTex1);
    glActiveTexture(GL_TEXTURE2);
    glGetIntegerv(GL_TEXTURE_BINDING_2D, &prevTex2);

    GLboolean wasDepthTest = glIsEnabled(GL_DEPTH_TEST);
    GLboolean wasCull = glIsEnabled(GL_CULL_FACE);
    GLboolean wasBlend = glIsEnabled(GL_BLEND);
    GLboolean wasScissor = glIsEnabled(GL_SCISSOR_TEST);

    glDisable(GL_DEPTH_TEST);
    glDepthMask(GL_FALSE);
    glDisable(GL_CULL_FACE);
    glDisable(GL_BLEND);
    glDisable(GL_SCISSOR_TEST);
    glColorMask(GL_TRUE, GL_TRUE, GL_TRUE, GL_TRUE);

    float fovDeg = *reinterpret_cast<float*>(g_libGTASA + 0x88E6BC);
    fovDeg = ClampF(fovDeg, 35.0f, 110.0f);
    float tanHalfH = tanf(fovDeg * 0.5f * 0.0174532925f);
    float aspect = (prevVp[3] > 0) ? (static_cast<float>(prevVp[2]) / static_cast<float>(prevVp[3])) : 1.7777f;
    aspect = ClampF(aspect, 0.5f, 4.0f);
    float tanHalfV = tanHalfH / aspect;

    float wDay = 0.0f, wDusk = 0.0f, wNight = 0.0f, bright = 1.0f;
    ComputeSkyWeights(wDay, wDusk, wNight, bright);

    float rot = 0.0f;
    if (preset >= 2) {
        static int64_t s_t0 = NowMonotonicMs();
        rot = static_cast<float>((NowMonotonicMs() - s_t0) % 6283185LL) * 0.000010f;
    }

    const CColourSet& c = CTimeCycle::m_CurrentColours;
    float fogR = ClampF(static_cast<float>(c.m_nSkyBottomRed) / 255.0f, 0.0f, 1.0f);
    float fogG = ClampF(static_cast<float>(c.m_nSkyBottomGreen) / 255.0f, 0.0f, 1.0f);
    float fogB = ClampF(static_cast<float>(c.m_nSkyBottomBlue) / 255.0f, 0.0f, 1.0f);
    // Anchor horizon color cleanly by time-of-day & atmosphere mode
    int atmoMode = pSettings ? pSettings->Get().iAtmosphere : 1;
    if (wNight > 0.0f) {
        fogR = fogR * (1.0f - wNight) + 0.055f * wNight;
        fogG = fogG * (1.0f - wNight) + 0.075f * wNight;
        fogB = fogB * (1.0f - wNight) + 0.165f * wNight;
    } else if (wDusk > 0.0f) {
        fogR = fogR * (1.0f - 0.80f * wDusk) + 0.945f * (0.80f * wDusk);
        fogG = fogG * (1.0f - 0.80f * wDusk) + 0.545f * (0.80f * wDusk);
        fogB = fogB * (1.0f - 0.80f * wDusk) + 0.425f * (0.80f * wDusk);
    } else if (atmoMode == 2) {
        fogR = fogR * 0.28f + 0.92f * 0.72f;
        fogG = fogG * 0.28f + 0.83f * 0.72f;
        fogB = fogB * 0.28f + 0.88f * 0.72f;
    } else {
        // Crisp sunlit photorealistic blue-mist horizon
        fogR = fogR * 0.22f + 0.68f * 0.78f;
        fogG = fogG * 0.22f + 0.81f * 0.78f;
        fogB = fogB * 0.22f + 0.95f * 0.78f;
    }

    static int64_t s_skyT0 = NowMonotonicMs();
    float skyTimeSec = static_cast<float>((NowMonotonicMs() - s_skyT0) % 10000000LL) * 0.001f;
    uint8_t sHr = 12, sMin = 0;
    GetCurrentWorldHourMin(sHr, sMin);
    float hrF = static_cast<float>(sHr % 24) + static_cast<float>(sMin % 60) / 60.0f;
    float sunAz = (hrF / 24.0f) * 6.2831853f - 1.57f;
    float sunEl = ClampF(sinf(((hrF - 6.0f) / 12.0f) * 3.1415926f) * 0.78f, 0.08f, 0.82f);
    float sunX = cosf(sunAz) * cosf(sunEl);
    float sunY = sinf(sunAz) * cosf(sunEl);
    float sunZ = sunEl;

    glUseProgram(s_skyProg);
    glUniform3f(s_uCamRight, mRight[0], mRight[1], mRight[2]);
    glUniform3f(s_uCamFwd, mFwd[0], mFwd[1], mFwd[2]);
    glUniform3f(s_uCamUp, mUp[0], mUp[1], mUp[2]);
    glUniform2f(s_uTanHalf, tanHalfH, tanHalfV);
    glUniform1f(s_uRot, rot);
    glUniform1f(s_uTime, skyTimeSec);
    glUniform3f(s_uSunDir, sunX, sunY, sunZ);
    const bool texReady = (s_skyUploaded[0] && s_skyUploaded[1] && s_skyUploaded[2]);
    glUniform1f(s_uAtmoMode, texReady ? static_cast<float>(atmoMode) : -1.0f);
    glUniform3f(s_uWeights, wDay, wDusk, wNight);
    glUniform3f(s_uFogColor, fogR, fogG, fogB);
    glUniform1f(s_uBright, bright);

    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, s_skyTex[0]);
    glUniform1i(s_uTexDay, 0);

    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_2D, s_skyTex[1]);
    glUniform1i(s_uTexDusk, 1);

    glActiveTexture(GL_TEXTURE2);
    glBindTexture(GL_TEXTURE_2D, s_skyTex[2]);
    glUniform1i(s_uTexNight, 2);

    if (s_isEs3) {
        glBindVertexArray(s_skyVao);
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
        glBindVertexArray(prevVao);
    } else {
        glBindBuffer(GL_ARRAY_BUFFER, s_skyVbo);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 2 * sizeof(float), nullptr);
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    }

    glBindBuffer(GL_ARRAY_BUFFER, prevVbo);
    glBindBuffer(GL_ELEMENT_ARRAY_BUFFER, prevEbo);
    glUseProgram(prevProg);

    glActiveTexture(GL_TEXTURE2);
    glBindTexture(GL_TEXTURE_2D, prevTex2);
    glActiveTexture(GL_TEXTURE1);
    glBindTexture(GL_TEXTURE_2D, prevTex1);
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, prevTex0);
    glActiveTexture(prevActive);

    if (wasDepthTest) glEnable(GL_DEPTH_TEST); else glDisable(GL_DEPTH_TEST);
    glDepthMask(prevDepthMask);
    if (wasCull) glEnable(GL_CULL_FACE); else glDisable(GL_CULL_FACE);
    if (wasBlend) glEnable(GL_BLEND); else glDisable(GL_BLEND);
    if (wasScissor) glEnable(GL_SCISSOR_TEST); else glDisable(GL_SCISSOR_TEST);
    glColorMask(prevColorMask[0], prevColorMask[1], prevColorMask[2], prevColorMask[3]);
#else
    s_origRenderSkyPolys();
#endif
}

// ---------- TRAFFIC LIGHTS ENGINE ----------

uint8_t ComputeTrafficLightState(int which) {
    // which: 0=cars1, 1=cars2, 2=peds
    int mode = g_tlMode.load();
    if (mode == TL_MODE_MANUAL) {
        return static_cast<uint8_t>(ClampLight(which == 0 ? g_tlCars1.load() : (which == 1 ? g_tlCars2.load() : g_tlPeds.load())));
    }
    if (mode == TL_MODE_BLINK) {
        bool on = ((NowMonotonicMs() / 550LL) & 1LL) != 0;
        return on ? 1u : 3u; // blinking yellow / off
    }
    if (mode == TL_MODE_AUTO) {
        int cycle = g_tlCycleMs.load();
        if (cycle < 6000) cycle = 6000;
        int offset = g_tlPhaseOffsetMs.load();
        int64_t t = (NowMonotonicMs() + offset) % cycle;
        if (t < 0) t += cycle;
        float p = static_cast<float>(t) / static_cast<float>(cycle);
        // 0.00..0.40: cars1 GREEN,  cars2 RED
        // 0.40..0.48: cars1 YELLOW, cars2 RED
        // 0.48..0.50: all-red clearance
        // 0.50..0.90: cars1 RED,    cars2 GREEN
        // 0.90..0.98: cars1 RED,    cars2 YELLOW
        // 0.98..1.00: all-red clearance
        if (which == 0) {
            if (p < 0.40f) return 0u;
            if (p < 0.48f) return 1u;
            return 2u;
        } else if (which == 1) {
            if (p >= 0.50f && p < 0.90f) return 0u;
            if (p >= 0.90f && p < 0.98f) return 1u;
            return 2u;
        } else {
            return (p >= 0.48f && p < 0.50f) || (p >= 0.98f) ? 0u : 2u;
        }
    }
    return 0u;
}

uint8_t Hook_LightForCars1() {
    if (g_tlMode.load() == TL_MODE_DEFAULT) return s_origLightForCars1();
    return ComputeTrafficLightState(0);
}
uint8_t Hook_LightForCars2() {
    if (g_tlMode.load() == TL_MODE_DEFAULT) return s_origLightForCars2();
    return ComputeTrafficLightState(1);
}
uint8_t Hook_LightForCars1Vis() {
    if (g_tlMode.load() == TL_MODE_DEFAULT) return s_origLightForCars1Vis();
    return ComputeTrafficLightState(0);
}
uint8_t Hook_LightForCars2Vis() {
    if (g_tlMode.load() == TL_MODE_DEFAULT) return s_origLightForCars2Vis();
    return ComputeTrafficLightState(1);
}
uint8_t Hook_LightForPeds() {
    if (g_tlMode.load() == TL_MODE_DEFAULT) return s_origLightForPeds();
    return ComputeTrafficLightState(2);
}

bool JsonExtractInt(const std::string& json, const char* key, int& out) {
    std::string needle = std::string("\"") + key + "\"";
    size_t pos = json.find(needle);
    if (pos == std::string::npos) return false;
    pos = json.find(':', pos + needle.size());
    if (pos == std::string::npos) return false;
    pos++;
    while (pos < json.size() && (json[pos] == ' ' || json[pos] == '\t')) pos++;
    if (pos >= json.size()) return false;
    char* end = nullptr;
    long v = strtol(json.c_str() + pos, &end, 10);
    if (end == json.c_str() + pos) return false;
    out = static_cast<int>(v);
    return true;
}

bool JsonExtractFloat(const std::string& json, const char* key, float& out) {
    std::string needle = std::string("\"") + key + "\"";
    size_t pos = json.find(needle);
    if (pos == std::string::npos) return false;
    pos = json.find(':', pos + needle.size());
    if (pos == std::string::npos) return false;
    pos++;
    while (pos < json.size() && (json[pos] == ' ' || json[pos] == '\t')) pos++;
    if (pos >= json.size()) return false;
    char* end = nullptr;
    float v = strtof(json.c_str() + pos, &end);
    if (end == json.c_str() + pos) return false;
    out = v;
    return true;
}

bool JsonExtractStr(const std::string& json, const char* key, std::string& out) {
    std::string needle = std::string("\"") + key + "\"";
    size_t pos = json.find(needle);
    if (pos == std::string::npos) return false;
    pos = json.find(':', pos + needle.size());
    if (pos == std::string::npos) return false;
    pos = json.find('"', pos + 1);
    if (pos == std::string::npos) return false;
    size_t end = json.find('"', pos + 1);
    if (end == std::string::npos) return false;
    out = json.substr(pos + 1, end - pos - 1);
    return true;
}

} // namespace

void QueueSkyboxImage(int slot, int width, int height, const uint8_t* rgba, size_t byteLen) {
    if (slot < 0 || slot >= kSkySlots || width <= 0 || height <= 0 || !rgba) return;
    size_t expected = static_cast<size_t>(width) * static_cast<size_t>(height) * 4u;
    if (byteLen < expected) return;

    std::lock_guard<std::mutex> lock(s_skyMtx);
    s_pending[slot].width = width;
    s_pending[slot].height = height;
    s_pending[slot].rgba.assign(rgba, rgba + expected);
    s_pending[slot].ready = true;
}

void ApplyPresetSettings() {
    s_desiredAniso = ComputeTargetAniso();
    FLog("GraphicsTweaks: preset=%d -> targetAniso=%.0fx", GetGfxPreset(), s_desiredAniso);
}

void SetTrafficLightsFromJson(const std::string& json) {
    std::string mode;
    if (JsonExtractStr(json, "mode", mode)) {
        if (mode == "manual") g_tlMode.store(TL_MODE_MANUAL);
        else if (mode == "blink") g_tlMode.store(TL_MODE_BLINK);
        else if (mode == "default") g_tlMode.store(TL_MODE_DEFAULT);
        else g_tlMode.store(TL_MODE_AUTO);
    }
    int v = 0;
    if (JsonExtractInt(json, "cars1", v)) g_tlCars1.store(ClampLight(v));
    if (JsonExtractInt(json, "cars2", v)) g_tlCars2.store(ClampLight(v));
    if (JsonExtractInt(json, "peds", v))  g_tlPeds.store(ClampLight(v));
    if (JsonExtractInt(json, "cycleMs", v)) {
        if (v >= 6000 && v <= 120000) g_tlCycleMs.store(v);
    }
    if (JsonExtractInt(json, "phaseOffsetMs", v)) g_tlPhaseOffsetMs.store(v);
    float b = 1.0f;
    if (JsonExtractFloat(json, "bright", b) && std::isfinite(b)) {
        g_tlBright.store(ClampF(b, 0.2f, 2.0f));
    }
}

void RenderSvetoforCorona(CEntityGTA* pEntity) {
#if !VER_x32
    if (!pEntity || pEntity->GetModelId() != kSvetoforModelId) return;
    uintptr_t camMatPtr = *reinterpret_cast<uintptr_t*>(g_libGTASA + 0xBBA8D0 + 0x18);
    if (!camMatPtr) return;

    CVector pos = pEntity->GetPosition();
    const float* camPos = reinterpret_cast<const float*>(camMatPtr + 0x30);
    float dx = pos.x - camPos[0];
    float dy = pos.y - camPos[1];
    float dz = pos.z - camPos[2];
    if (dx * dx + dy * dy + dz * dz > 115.0f * 115.0f) return;

    // Extract entity local-to-world basis (handles both allocated m_matrix and static m_placement)
    CVector right{1.0f, 0.0f, 0.0f}, fwd{0.0f, 1.0f, 0.0f}, up{0.0f, 0.0f, 1.0f};
    if (pEntity->m_matrix) {
        right = pEntity->m_matrix->GetRight();
        fwd   = pEntity->m_matrix->GetForward();
        up    = pEntity->m_matrix->GetUp();
        pos   = pEntity->m_matrix->GetPosition();
    } else {
        float h = pEntity->m_placement.m_fHeading;
        float cs = cosf(h), sn = sinf(h);
        right = CVector(cs, sn, 0.0f);
        fwd   = CVector(-sn, cs, 0.0f);
    }

    // Perpendicular intersections show opposite lights (0=cars1, 1=cars2)
    int group = (fabsf(fwd.x) > fabsf(fwd.y)) ? 1 : 0;
    uint8_t state = ComputeTrafficLightState(group);
    if (state == 3u) return; // off

    // Exact bulb RGB & local Z heights extracted from svetofor.dff (18227)
    uint8_t r = 0, g = 0, b = 0;
    float zOff = 0.0f;
    if (state == 0u) { // GREEN (bottom lens)
        r = 36; g = 255; b = 110; zOff = 0.0f;
    } else if (state == 1u) { // YELLOW (middle lens)
        r = 255; g = 196; b = 30; zOff = 0.30f;
    } else { // RED (top lens)
        r = 255; g = 34; b = 34; zOff = 0.60f;
    }

    uint8_t hr = 12, mn = 0;
    GetCurrentWorldHourMin(hr, mn);
    bool isNight = (hr >= 20 || hr < 6);
    float bright = g_tlBright.load();
    uint8_t alpha = static_cast<uint8_t>(ClampF((isNight ? 240.0f : 195.0f) * bright, 0.0f, 255.0f));
    float radOver = ClampF((isNight ? 0.56f : 0.44f) * bright, 0.2f, 1.1f);
    float radPole = ClampF((isNight ? 0.46f : 0.36f) * bright, 0.2f, 0.9f);

    // 4 double-sided heads measured from svetofor.dff:
    //   Overhead arm: X=-4.03, Y=-0.24 / +0.46, Z_green=5.33 (+0.30 yellow, +0.60 red)
    //   Pole lower:   X= 0.00, Y=-0.24 / +0.46, Z_green=3.33 (+0.30 yellow, +0.60 red)
    struct Bulb { float lx, ly, lz, rad; };
    const Bulb bulbs[4] = {
        { -4.03f, -0.24f, 5.33f + zOff, radOver },
        { -4.03f,  0.46f, 5.33f + zOff, radOver },
        {  0.00f, -0.24f, 3.33f + zOff, radPole },
        {  0.00f,  0.46f, 3.33f + zOff, radPole },
    };

    uint32_t baseId = 0x7A000000u ^ (static_cast<uint32_t>(reinterpret_cast<uintptr_t>(pEntity) >> 3) * 13u);
    for (uint32_t i = 0; i < 4u; i++) {
        CVector wp{
            pos.x + right.x * bulbs[i].lx + fwd.x * bulbs[i].ly + up.x * bulbs[i].lz,
            pos.y + right.y * bulbs[i].lx + fwd.y * bulbs[i].ly + up.y * bulbs[i].lz,
            pos.z + right.z * bulbs[i].lx + fwd.z * bulbs[i].ly + up.z * bulbs[i].lz
        };
        CCoronas::RegisterCorona(
            baseId + i,
            nullptr,
            r, g, b, alpha,
            &wp,
            bulbs[i].rad,
            115.0f,
            eCoronaType::CORONATYPE_HEADLIGHT,
            eCoronaFlareType::FLARETYPE_NONE,
            isNight,
            false,
            0,
            0.0f,
            false,
            1.2f,
            255,
            15.0f,
            false,
            false
        );
    }
#else
    (void)pEntity;
#endif
}

bool IsStreetLampModel(int modelId) {
    switch (modelId) {
        case 4100: // fonar_lamp (295x, 5-head road row)
        case 4102: // fonar_lamp_2 (336x, 2-head road row)
        case 4117: // lamp2 (14x)
        case 4119: // lamppark (93x)
        case 4155: // stolbakk (24x bollard)
        case 4161: // rom_lampb (471x main streetlamp)
        case 4458: // ul_fonar (148x courtyard/street)
            return true;
        default:
            return false;
    }
}

void RenderStreetLampCorona(CEntityGTA* pEntity) {
#if !VER_x32
    if (!pEntity || !g_libGTASA) return;
    if (GetGfxPreset() <= 0) return;

    const int modelId = pEntity->GetModelId();
    if (!IsStreetLampModel(modelId)) return;

    // Smooth dusk/night fade-in: 0.0 by day, ramps 18:30->20:00, full 20:00..05:30, fades 05:30->07:00
    uint8_t hr = 12, mn = 0;
    GetCurrentWorldHourMin(hr, mn);
    const float t = static_cast<float>(hr % 24) + static_cast<float>(mn % 60) / 60.0f;
    float nightMul = 0.0f;
    if (t >= 20.0f || t < 5.5f) nightMul = 1.0f;
    else if (t >= 18.5f) nightMul = (t - 18.5f) / 1.5f;
    else if (t < 7.0f) nightMul = 1.0f - (t - 5.5f) / 1.5f;
    if (nightMul <= 0.02f) return;

    if (!CHook::CallFunction<bool>("_ZN5CGame25CanSeeOutSideFromCurrAreaEv")) return;

    uintptr_t camMatPtr = *reinterpret_cast<uintptr_t*>(g_libGTASA + 0xBBA8D0 + 0x18);
    if (!camMatPtr) return;

    // Per-frame safety caps (well below GTA SA corona=64 & pointlight=32 limits -> zero crash/overflow)
    static uint32_t s_lastFrame = 0;
    static int s_coronasUsed = 0;
    static int s_lightsUsed = 0;
    const uint32_t curFrame = CTimer::GetFrameCounter();
    if (curFrame != s_lastFrame) {
        s_lastFrame = curFrame;
        s_coronasUsed = 0;
        s_lightsUsed = 0;
    }
    if (s_coronasUsed >= 46) return;

    // Resolve CPointLights::AddLight safely once via dlsym (optional dynamic ground light pools)
    using AddLightFn = void (*)(uint8_t, CVector, CVector, float, float, float, float, uint8_t, bool, CEntityGTA*);
    static bool s_lightSymChecked = false;
    static AddLightFn s_fnAddLight = nullptr;
    if (!s_lightSymChecked) {
        s_lightSymChecked = true;
        s_fnAddLight = reinterpret_cast<AddLightFn>(dlsym(CHook::lib, "_ZN12CPointLights8AddLightEh7CVectorS0_ffffhbP7CEntity"));
        FLog("GraphicsTweaks: CPointLights::AddLight=%p", s_fnAddLight);
    }

    CVector right{1.0f, 0.0f, 0.0f}, fwd{0.0f, 1.0f, 0.0f}, up{0.0f, 0.0f, 1.0f}, pos{};
    if (pEntity->m_matrix) {
        right = pEntity->m_matrix->GetRight();
        fwd   = pEntity->m_matrix->GetForward();
        up    = pEntity->m_matrix->GetUp();
        pos   = pEntity->m_matrix->GetPosition();
    } else {
        pos = pEntity->GetPosition();
        float h = pEntity->m_placement.m_fHeading;
        float cs = cosf(h), sn = sinf(h);
        right = CVector(cs, sn, 0.0f);
        fwd   = CVector(-sn, cs, 0.0f);
    }

    const float* camPos = reinterpret_cast<const float*>(camMatPtr + 0x30);
    const float edx = pos.x - camPos[0];
    const float edy = pos.y - camPos[1];
    const float edz = pos.z - camPos[2];
    const float maxEntityDist = (modelId == 4100 || modelId == 4102) ? 140.0f : 105.0f;
    if (edx * edx + edy * edy + edz * edz > maxEntityDist * maxEntityDist) return;

    // Exact luminaire offsets measured from Atrium misc.img DFF tips, dropped slightly below the shade
    // so coronas sit tightly under the actual lamp lens with zero floating offset.
    struct Bulb { float lx, ly, lz, rad, poolRad; };
    static const Bulb kFonar5[5] = {
        { -39.86f, -1.72f, 5.74f, 0.46f, 10.5f },
        { -20.67f, -1.72f, 5.74f, 0.46f, 10.5f },
        {   0.00f, -1.72f, 5.74f, 0.46f, 10.5f },
        {  19.64f, -1.72f, 5.74f, 0.46f, 10.5f },
        {  41.49f, -1.70f, 5.72f, 0.46f, 10.5f },
    };
    static const Bulb kFonar2[2] = {
        {  0.00f, -1.70f, 5.74f, 0.46f, 10.5f },
        { 19.64f, -1.70f, 5.74f, 0.46f, 10.5f },
    };
    static const Bulb kRomLamp  = {  0.86f, -0.09f, 3.78f, 0.42f, 9.0f };
    static const Bulb kLampPark = {  0.82f,  0.01f, 4.62f, 0.40f, 9.0f };
    static const Bulb kLamp2    = { -1.68f,  0.15f, 3.38f, 0.40f, 8.5f };
    static const Bulb kStolb    = {  0.00f, -0.56f, 2.04f, 0.28f, 6.0f };
    static const Bulb kUlFonar  = {  0.00f,  0.52f, 2.24f, 0.30f, 6.5f };

    const Bulb* bulbs = &kRomLamp;
    uint32_t count = 1u;
    uint8_t r = 255, g = 216, b = 158;
    float lr = 1.0f, lg = 0.80f, lb = 0.52f;

    switch (modelId) {
        case 4100: bulbs = kFonar5; count = 5u; r = 255; g = 198; b = 118; lr = 1.0f; lg = 0.72f; lb = 0.38f; break;
        case 4102: bulbs = kFonar2; count = 2u; r = 255; g = 198; b = 118; lr = 1.0f; lg = 0.72f; lb = 0.38f; break;
        case 4161: bulbs = &kRomLamp; count = 1u; r = 255; g = 224; b = 172; lr = 1.0f; lg = 0.84f; lb = 0.58f; break;
        case 4119: bulbs = &kLampPark; count = 1u; r = 255; g = 208; b = 136; lr = 1.0f; lg = 0.77f; lb = 0.44f; break;
        case 4117: bulbs = &kLamp2; count = 1u; r = 255; g = 202; b = 128; lr = 1.0f; lg = 0.74f; lb = 0.42f; break;
        case 4155: bulbs = &kStolb; count = 1u; r = 255; g = 214; b = 148; lr = 1.0f; lg = 0.80f; lb = 0.48f; break;
        case 4458: bulbs = &kUlFonar; count = 1u; r = 255; g = 228; b = 186; lr = 1.0f; lg = 0.86f; lb = 0.64f; break;
        default: return;
    }

    const uint8_t alpha = static_cast<uint8_t>(ClampF(190.0f * nightMul, 0.0f, 215.0f));
    const float poolStrength = 0.56f * nightMul;
    const uint32_t baseId = 0x7B000000u ^ (static_cast<uint32_t>(reinterpret_cast<uintptr_t>(pEntity) >> 3) * 17u);

    for (uint32_t i = 0; i < count; i++) {
        if (s_coronasUsed >= 46) break;
        CVector wp{
            pos.x + right.x * bulbs[i].lx + fwd.x * bulbs[i].ly + up.x * bulbs[i].lz,
            pos.y + right.y * bulbs[i].lx + fwd.y * bulbs[i].ly + up.y * bulbs[i].lz,
            pos.z + right.z * bulbs[i].lx + fwd.z * bulbs[i].ly + up.z * bulbs[i].lz
        };
        const float dx = wp.x - camPos[0];
        const float dy = wp.y - camPos[1];
        const float dz = wp.z - camPos[2];
        const float distSq = dx * dx + dy * dy + dz * dz;
        if (distSq > 95.0f * 95.0f) continue;

        CCoronas::RegisterCorona(
            baseId + i,
            nullptr,
            r, g, b, alpha,
            &wp,
            bulbs[i].rad * (0.85f + 0.15f * nightMul),
            95.0f,
            eCoronaType::CORONATYPE_SHINYSTAR,
            eCoronaFlareType::FLARETYPE_NONE,
            false,
            true,
            0,
            0.0f,
            false,
            0.35f,
            255,
            15.0f,
            false,
            false
        );
        s_coronasUsed++;

        if (s_fnAddLight && s_lightsUsed < 16 && distSq <= 48.0f * 48.0f) {
            const float lightZ = pos.z + 1.15f;
            CVector groundPos{ wp.x, wp.y, lightZ };
            CVector zeroDir{ 0.0f, 0.0f, 0.0f };
            s_fnAddLight(
                0u, // PLTYPE_POINTLIGHT
                groundPos,
                zeroDir,
                bulbs[i].poolRad * 1.25f,
                lr * poolStrength,
                lg * poolStrength,
                lb * poolStrength,
                0u,
                false,
                nullptr
            );
            s_lightsUsed++;
        }
    }
#else
    (void)pEntity;
#endif
}

void InstallHooks() {
#if !VER_x32
    s_desiredAniso = ComputeTargetAniso();
    CHook::InstallPLT(g_libGTASA + 0x845AC8, &Hook_glTexParameteri, &s_origGlTexParameteri);
    CHook::InlineHook("_ZN8RQShader11BuildSourceEjPPKcS2_", &Hook_BuildSource, &s_origBuildSource);
    CHook::InlineHook("_ZN7CClouds14RenderSkyPolysEv", &Hook_RenderSkyPolys, &s_origRenderSkyPolys);

    CHook::InlineHook("_ZN14CTrafficLights13LightForCars1Ev", &Hook_LightForCars1, &s_origLightForCars1);
    CHook::InlineHook("_ZN14CTrafficLights13LightForCars2Ev", &Hook_LightForCars2, &s_origLightForCars2);
    CHook::InlineHook("_ZN14CTrafficLights20LightForCars1_VisualEv", &Hook_LightForCars1Vis, &s_origLightForCars1Vis);
    CHook::InlineHook("_ZN14CTrafficLights20LightForCars2_VisualEv", &Hook_LightForCars2Vis, &s_origLightForCars2Vis);
    CHook::InlineHook("_ZN14CTrafficLights12LightForPedsEv", &Hook_LightForPeds, &s_origLightForPeds);

    FLog("GraphicsTweaks: hooks installed (SkyBox v2 + Aniso + RQShader 3D-only + TrafficLights)");
#endif
}

} // namespace GraphicsTweaks
