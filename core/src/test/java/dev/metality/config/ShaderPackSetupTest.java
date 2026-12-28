package dev.metality.config;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ShaderPackSetupTest {
    private static final String UNBOUND = "ComplementaryUnbound_r5.10.1 + EuphoriaPatches_1.11.8";

    private static MetalitySettingsConfig selecting(Path game, String pack) {
        MetalitySettingsConfig config = MetalitySettingsConfig.load(game);
        config.setActiveShaderPack(pack);
        return config;
    }

    @Test
    void reportsASelectedPackThatIsNotThere(@TempDir Path game) {
        assertEquals(ShaderPackSetup.PACK_MISSING, ShaderPackSetup.check(game, selecting(game, UNBOUND)));
    }

    @Test
    void reportsUnboundWithoutItsSettingsFile(@TempDir Path game) throws IOException {
        Path pack = Files.createDirectories(game.resolve("shaderpacks").resolve(UNBOUND));
        assertEquals(ShaderPackSetup.SETTINGS_MISSING, ShaderPackSetup.check(game, selecting(game, UNBOUND)));
        Files.writeString(pack.resolveSibling(UNBOUND + ".txt"), """
                AAA_THIS_IS_A_EUPHORIA_PATCHES_SETTINGS_FILE=true
                AAB_FOR_EUPHORIA_PATCHES_VERSION_1_11_8=true
                """);
        assertEquals(ShaderPackSetup.READY, ShaderPackSetup.check(game, selecting(game, UNBOUND)));
    }

    @Test
    void staysQuietWhenShadersAreOffOrNothingIsSelected(@TempDir Path game) {
        assertEquals(ShaderPackSetup.READY, ShaderPackSetup.check(game, selecting(game, "")));
        MetalitySettingsConfig off = selecting(game, UNBOUND);
        off.setShadersEnabled(false);
        assertEquals(ShaderPackSetup.READY, ShaderPackSetup.check(game, off));
    }

    @Test
    void acceptsOtherPacksWithoutASettingsFile(@TempDir Path game) throws IOException {
        Files.createDirectories(game.resolve("shaderpacks/other"));
        assertEquals(ShaderPackSetup.READY, ShaderPackSetup.check(game, selecting(game, "other")));
    }
}
