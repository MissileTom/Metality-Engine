package dev.metality.mc263.shader;

import dev.metality.shader.legacy.IrisPropertiesAndOptionParser;
import dev.metality.shader.legacy.IrisPropertiesAndOptionParser.IrisPackConfig;
import dev.metality.shader.legacy.ShaderPackArchive;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IrisScreenOverlayTest {
    @TempDir
    Path dir;

    @Test
    void packCanTurnBothOff() throws Exception {
        var pack = config("vignette = false\nunderwaterOverlay = false\n");
        assertTrue(Mc263IrisBridge.hidesVignette(pack));
        assertTrue(Mc263IrisBridge.hidesUnderwaterOverlay(pack));
    }

    @Test
    void packCanAskForEither() throws Exception {
        var vignette = config("vignette = true\n");
        assertFalse(Mc263IrisBridge.hidesVignette(vignette));
        assertTrue(Mc263IrisBridge.hidesUnderwaterOverlay(vignette));
        var overlay = config("underwaterOverlay = true\n");
        assertTrue(Mc263IrisBridge.hidesVignette(overlay));
        assertFalse(Mc263IrisBridge.hidesUnderwaterOverlay(overlay));
    }

    @Test
    void bothAreOffWhenThePackSaysNothing() throws Exception {
        var pack = config("clouds = off\n");
        assertTrue(Mc263IrisBridge.hidesVignette(pack));
        assertTrue(Mc263IrisBridge.hidesUnderwaterOverlay(pack));
    }

    @Test
    void minecraftIsUnchangedWithoutAPack() {
        assertFalse(Mc263IrisBridge.hidesVignette(null));
        assertFalse(Mc263IrisBridge.hidesUnderwaterOverlay(null));
    }

    private IrisPackConfig config(String properties) throws Exception {
        Files.writeString(Files.createDirectories(dir.resolve("shaders")).resolve("shaders.properties"), properties);
        try (var archive = ShaderPackArchive.open(dir)) {
            return IrisPropertiesAndOptionParser.parse(archive, Map.of()).packConfig();
        }
    }
}
