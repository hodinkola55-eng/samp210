#include "GraphicsTweaks.h"

#include <GLES3/gl32.h>
#include <GLES3/gl3ext.h>
#include <cmath>
#include <cstring>
#include <ctime>
#include <mutex>
#include <string>
#include <vector>

#include "../main.h"
#include "../settings.h"
#include "../vendor/armhook/patch.h"
#include "TimeCycle.h"

extern CSettings* pSettings;

#ifndef GL_TEXTURE_MAX_ANISOTROPY_EXT
#define GL_TEXTURE_MAX_ANISOTROPY_EXT 0x84FE
#endif
#ifndef GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT
#define GL_MAX_TEXTURE_MAX_ANISOTROPY_EXT 0x84FF
#endif

namespace GraphicsTweaks {

namespace {

constexpr int kSkySlots = 3; // 0=day, 1=dusk, 2=night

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

// Anisotropic filtering state
bool s_anisoChecked = false;
bool s_anisoSupported = false;
float s_maxAniso = 1.0f;
float s_desiredAniso = 8.0f;

// Saved GL hooks
void (*s_origRenderSkyPolys)() = nullptr;
int (*s_origBuildSource)(uint32_t flags, const char** pxlsrc, const char** vtxsrc) = nullptr;
void (*s_origGlTexParameteri)(GLenum target, GLenum pname, GLint param) = nullptr;
bool s_isEs3 = false;
bool s_glVerChecked = false;

inline void CheckGlVersionOnce() {
    if (s_glVerChecked) return;
    s_glVerChecked = true;
    const char* ver = reinterpret_cast<const char*>(glGetString(GL_VERSION));
    if (ver && strstr(ver, "OpenGL ES 3")) {
        s_isEs3 = true;
    }
    FLog("GraphicsTweaks: GL_VERSION=%s (es3=%d)", ver ? ver : "null", s_isEs3 ? 1 : 0);
}

inline float ClampF(float v, float lo, float hi) {
    return (v < lo) ? lo : (v > hi) ? hi : v;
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

void QueryAnisotropyOnce() {
    if (s_anisoChecked) return;
    s_anisoChecked = true;
    const char* ext = reinterpret_cast<const char*>(glGetString(GL_EXTENSIONS));
    if (ext && strstr(ext, "GL_EXT_texture_filter_anisotropic")) {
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
int Hook_BuildSource(uint32_t flags, const char** pxlsrc, const char** vtxsrc) {
    int ret = s_origBuildSource(flags, pxlsrc, vtxsrc);
    if (!ret || !pxlsrc || !*pxlsrc) return ret;

    static thread_local std::string s_pxlMod;
    s_pxlMod.assign(*pxlsrc);

    bool changed = false;

    // 1. Sleek glossy vehicle/metal reflections (only present on EnvMap shaders, never on peds).
    if (ReplaceFirst(
            s_pxlMod,
            "fcolor.xyz = mix(fcolor.xyz,ReflTexture.xyz, EnvMapCoefficient);",
            "fcolor.xyz = mix(fcolor.xyz, ReflTexture.xyz, clamp(EnvMapCoefficient * 1.45 + 0.08, 0.0, 0.58));")) {
        changed = true;
    }
    if (ReplaceFirst(
            s_pxlMod,
            "fcolor.xyz = mix(fcolor.xyz, texture2D(EnvMap, Out_Tex1).xyz, EnvMapCoefficient);",
            "fcolor.xyz = mix(fcolor.xyz, texture2D(EnvMap, Out_Tex1).xyz, clamp(EnvMapCoefficient * 1.35 + 0.05, 0.0, 0.48));")) {
        changed = true;
    }

    // 2. Balanced filmic contrast + subtle color richness + anti-blowout highlight rolloff.
    //    Leaves fcolor.a / gl_FragColor.a / discard 100% untouched!
    if (ReplaceFirst(
            s_pxlMod,
            "gl_FragColor = fcolor;",
            "{ mediump float gcLum = dot(fcolor.rgb, vec3(0.299, 0.587, 0.114)); "
            "fcolor.rgb = mix(vec3(gcLum), fcolor.rgb, 1.12); "
            "fcolor.rgb = max(fcolor.rgb, vec3(0.0)); "
            "fcolor.rgb = fcolor.rgb / (fcolor.rgb * 0.16 + vec3(0.87)); } "
            "gl_FragColor = fcolor;")) {
        changed = true;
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

    // GLSL ES 1.00 works cleanly on both OpenGL ES 2.0 and ES 3.0 contexts.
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
        "uniform vec3 uWeights;\n"
        "uniform vec3 uFogColor;\n"
        "uniform float uBright;\n"
        "uniform sampler2D uTexDay;\n"
        "uniform sampler2D uTexDusk;\n"
        "uniform sampler2D uTexNight;\n"
        "void main() {\n"
        "  vec3 dir = normalize(uCamFwd + vNdc.x * uTanHalf.x * uCamRight + vNdc.y * uTanHalf.y * uCamUp);\n"
        "  float elev = asin(clamp(dir.z, 0.0, 1.0));\n"
        "  float rad = (1.0 - elev / 1.5707963) * 0.452;\n"
        "  float az = atan(dir.y, dir.x) + uRot;\n"
        "  vec2 uv = vec2(0.5 + cos(az) * rad, 0.5 + sin(az) * rad);\n"
        "  vec3 cDay = texture2D(uTexDay, uv).rgb;\n"
        "  vec3 cDusk = texture2D(uTexDusk, uv).rgb;\n"
        "  vec3 cNight = texture2D(uTexNight, uv).rgb;\n"
        "  vec3 sky = cDay * uWeights.x + cDusk * uWeights.y + cNight * uWeights.z;\n"
        "  sky *= uBright;\n"
        "  float hBlend = smoothstep(-0.02, 0.16, dir.z);\n"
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

void ComputeSkyWeights(float& wDay, float& wDusk, float& wNight, float& bright) {
#if !VER_x32
    uint8_t hr = *reinterpret_cast<uint8_t*>(g_libGTASA + 0xBBBC1A); // CClock::ms_nGameClockHours
    uint8_t mn = *reinterpret_cast<uint8_t*>(g_libGTASA + 0xBBBC1B); // CClock::ms_nGameClockMinutes
#else
    uint8_t hr = 12, mn = 0;
#endif
    float t = static_cast<float>(hr % 24) + static_cast<float>(mn % 60) / 60.0f;

    wDay = 0.0f;
    wDusk = 0.0f;
    wNight = 0.0f;
    bright = 1.0f;

    if (t >= 9.5f && t < 17.0f) {
        wDay = 1.0f;
        bright = 0.96f;
    } else if (t >= 17.0f && t < 19.5f) {
        float k = (t - 17.0f) / 2.5f;
        wDay = 1.0f - k;
        wDusk = k;
        bright = 0.94f;
    } else if (t >= 19.5f && t < 21.5f) {
        float k = (t - 19.5f) / 2.0f;
        wDusk = 1.0f - k;
        wNight = k;
        bright = 0.92f;
    } else if (t >= 5.0f && t < 7.0f) {
        float k = (t - 5.0f) / 2.0f;
        wNight = 1.0f - k;
        wDusk = k;
        bright = 0.92f;
    } else if (t >= 7.0f && t < 9.5f) {
        float k = (t - 7.0f) / 2.5f;
        wDusk = 1.0f - k;
        wDay = k;
        bright = 0.95f;
    } else {
        wNight = 1.0f;
        bright = 1.15f;
    }
}

void Hook_RenderSkyPolys() {
#if !VER_x32
    int preset = GetGfxPreset();
    if (preset <= 0) {
        s_origRenderSkyPolys();
        return;
    }

    // Never draw skybox inside interiors
    bool canSeeOutside = CHook::CallFunction<bool>("_ZN5CGame25CanSeeOutSideFromCurrAreaEv");
    if (!canSeeOutside) {
        s_origRenderSkyPolys();
        return;
    }

    FlushPendingSkyTextures();
    if (!s_skyUploaded[0] || !s_skyUploaded[1] || !s_skyUploaded[2]) {
        s_origRenderSkyPolys();
        return;
    }

    // Verify camera matrix directly from TheCamera + 0x18 (verified in RenderSceneb / RenderSkyPolys)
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

    // Save ALL GL states touched so RenderWare / peds / UI cannot be affected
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

    // Subtle animated cloud drift on High / Ultra presets
    float rot = 0.0f;
    if (preset >= 2) {
        static int64_t s_t0 = NowMonotonicMs();
        rot = static_cast<float>((NowMonotonicMs() - s_t0) % 6283185LL) * 0.000008f;
    }

    const CColourSet& c = CTimeCycle::m_CurrentColours;
    float fogR = ClampF(static_cast<float>(c.m_nSkyBottomRed) / 255.0f, 0.0f, 1.0f);
    float fogG = ClampF(static_cast<float>(c.m_nSkyBottomGreen) / 255.0f, 0.0f, 1.0f);
    float fogB = ClampF(static_cast<float>(c.m_nSkyBottomBlue) / 255.0f, 0.0f, 1.0f);

    glUseProgram(s_skyProg);
    glUniform3f(s_uCamRight, mRight[0], mRight[1], mRight[2]);
    glUniform3f(s_uCamFwd, mFwd[0], mFwd[1], mFwd[2]);
    glUniform3f(s_uCamUp, mUp[0], mUp[1], mUp[2]);
    glUniform2f(s_uTanHalf, tanHalfH, tanHalfV);
    glUniform1f(s_uRot, rot);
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

    // Restore EVERY GL state cleanly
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

void InstallHooks() {
#if !VER_x32
    s_desiredAniso = ComputeTargetAniso();
    CHook::InstallPLT(g_libGTASA + 0x845AC8, &Hook_glTexParameteri, &s_origGlTexParameteri);
    CHook::InlineHook("_ZN8RQShader11BuildSourceEjPPKcS2_", &Hook_BuildSource, &s_origBuildSource);
    CHook::InlineHook("_ZN7CClouds14RenderSkyPolysEv", &Hook_RenderSkyPolys, &s_origRenderSkyPolys);
    FLog("GraphicsTweaks: hooks installed (SkyBox + Aniso + RQShader pixel grade)");
#endif
}

} // namespace GraphicsTweaks
