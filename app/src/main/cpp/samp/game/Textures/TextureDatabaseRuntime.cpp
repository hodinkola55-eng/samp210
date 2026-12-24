#include <unistd.h>
#include <cstdio>
#include "TextureDatabaseRuntime.h"
#include "../vendor/armhook/patch.h"
#include "../../main.h"

extern char* g_pszStorage;

TextureDatabaseRuntime* TextureDatabaseRuntime::Load(const char *withName, bool fullyLoad, TextureDatabaseFormat forcedFormat)
{
    if (withName && g_pszStorage) {
        char p[512];
        auto canRead = [&](const char* ext) {
            snprintf(p, sizeof(p), "%stexdb/%s/%s.%s.tmb", g_pszStorage, withName, withName, ext);
            FILE* f = fopen(p, "rb");
            if (!f) return false;
            fclose(f);
            return true;
        };
        auto fmtToExt = [](TextureDatabaseFormat f) -> const char* {
            switch (f) {
                case TextureDatabaseFormat::DF_UNC: return "unc";
                case TextureDatabaseFormat::DF_DXT: return "dxt";
                case TextureDatabaseFormat::DF_360: return "360";
                case TextureDatabaseFormat::DF_PS3: return "ps3";
                case TextureDatabaseFormat::DF_PVR: return "pvr";
                case TextureDatabaseFormat::DF_ETC: return "etc";
                default: return nullptr;
            }
        };

        const char* wantExt = fmtToExt(forcedFormat);
        if (!wantExt || !canRead(wantExt)) {
            if (canRead("etc")) forcedFormat = TextureDatabaseFormat::DF_ETC;
            else if (canRead("dxt")) forcedFormat = TextureDatabaseFormat::DF_DXT;
            else if (canRead("pvr")) forcedFormat = TextureDatabaseFormat::DF_PVR;
            else if (canRead("unc")) forcedFormat = TextureDatabaseFormat::DF_UNC;
            else {
                FLog("TextureDatabaseRuntime::Load: no readable .tmb found for '%s', skipping to avoid SortEntries crash", withName);
                return nullptr;
            }
        }
    }
    return CHook::CallFunction<TextureDatabaseRuntime*>(g_libGTASA + (VER_x32 ? 0x001EA864 + 1 : 0x28771C), withName, fullyLoad, forcedFormat);
}

void TextureDatabaseRuntime::Register(TextureDatabaseRuntime *toRegister) {
    CHook::CallFunction<void>(g_libGTASA + (VER_x32 ? 0x1E9B48 + 1 : 0x2865D8), toRegister);
}

void TextureDatabaseRuntime::Unregister(TextureDatabaseRuntime *toUnregister) {
    CHook::CallFunction<void>(g_libGTASA + (VER_x32 ? 0x1E9C00 + 1 : 0x2866A4), toUnregister);
}

RwTexture* TextureDatabaseRuntime::GetTexture(const char *name) {
    return ((RwTexture*(*)(const char*))(g_libGTASA + (VER_x32 ? 0x001E9C64 + 1 : 0x286718)))(name);
}

void TextureDatabaseRuntime::UpdateStreaming(float deltaTime, bool flush) {
    CHook::CallFunction<void>(g_libGTASA + (VER_x32 ? 0x1E9518 + 1 : 0x285DBC), deltaTime, flush);
}

TextureDatabaseRuntime* TextureDatabaseRuntime::GetDatabase(const char *dbName) {
    return CHook::CallFunction<TextureDatabaseRuntime*>(g_libGTASA + (VER_x32 ? 0x1EAC0C + 1 : 0x287AF4), dbName);
}

void TextureDatabaseRuntime::InjectHooks() {}

RwBool TextureAnnihilate(RwTexture *texture) {
    return CHook::CallFunction<RwBool>(g_libGTASA + (VER_x32 ? 0x1DB33C + 1 : 0x273A1C), texture);
}
