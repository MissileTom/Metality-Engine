package dev.metality.config;

import java.nio.file.Files;
import java.nio.file.Path;

/** Whether the selected shader pack can load, checked before a world opens so a missing pack is never silent. */
public enum ShaderPackSetup {
    READY,
    PACK_MISSING,
    SETTINGS_MISSING;

    public static ShaderPackSetup check(Path gameDir, MetalitySettingsConfig config) {
        String selected = config.getActiveShaderPack();
        if (!config.isShadersEnabled() || selected.isBlank()) {
            return READY;
        }
        Path pack = gameDir.resolve("shaderpacks").resolve(selected);
        if (!Files.exists(pack)) {
            return PACK_MISSING;
        }
        try {
            MetalitySettingsConfig.loadPackOverrides(gameDir, pack.getFileName().toString());
            return READY;
        } catch (IllegalArgumentException missingOrWrongVersion) {
            return SETTINGS_MISSING;
        }
    }
}
