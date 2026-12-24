#pragma once

#include <cstdint>
#include <cstddef>

namespace GraphicsTweaks {
    // Queue RGBA8888 sky dome texture from JNI/UI thread for lazy GL-thread upload.
    // slot: 0 = day (lkskybox), 1 = dusk (Twilight/modnight4), 2 = night (stars_1)
    void QueueSkyboxImage(int slot, int width, int height, const uint8_t* rgba, size_t byteLen);

    // Install GL/shader/skybox hooks (safe arm64-v8a implementation).
    void InstallHooks();

    // Update live anisotropy setting when user changes graphics preset.
    void ApplyPresetSettings();
}
