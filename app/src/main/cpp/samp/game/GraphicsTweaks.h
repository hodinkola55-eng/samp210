#pragma once

#include <cstdint>
#include <cstddef>
#include <string>

class CEntityGTA;

namespace GraphicsTweaks {
    // Queue RGBA8888 sky dome texture from JNI/UI thread for lazy GL-thread upload.
    // slot: 0 = day, 1 = dusk (Twilight), 2 = night
    void QueueSkyboxImage(int slot, int width, int height, const uint8_t* rgba, size_t byteLen);

    // Install GL/shader/skybox/traffic-light hooks (safe arm64-v8a implementation).
    void InstallHooks();

    // Update live anisotropy setting when user changes graphics preset.
    void ApplyPresetSettings();

    // Server/JSON traffic light control (Packet ID 251, rpcId 242).
    // Modes: "auto" (default synchronized cycle), "manual", "blink", "default".
    // Light values: 0 = green, 1 = yellow, 2 = red, 3 = off.
    void SetTrafficLightsFromJson(const std::string& json);

    // Render glowing Red/Yellow/Green coronas for CRMP custom traffic light model 18227 (svetofor).
    void RenderSvetoforCorona(CEntityGTA* pEntity);

    // Fast inline/branch check for measured Atrium streetlamp model IDs.
    bool IsStreetLampModel(int modelId);

    // Render warm sodium/LED coronas & bounded dynamic ground light pools on Atrium streetlamps at dusk/night.
    void RenderStreetLampCorona(CEntityGTA* pEntity);
}
