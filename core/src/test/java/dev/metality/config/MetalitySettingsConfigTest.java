package dev.metality.config;

import dev.metality.api.shader.ShaderPackFormat;
import dev.metality.api.shader.ShaderPackOption;
import dev.metality.config.MetalitySettingsConfig.TelemetryHudMode;
import dev.metality.shader.ShaderPackScanner;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MetalitySettingsConfigTest {

    @Test
    void patchedPackUsesAdjacentIrisSettingsWithoutChangingThem(@TempDir Path game) throws IOException {
        String pack = "ComplementaryUnbound_r5.10.1 + EuphoriaPatches_1.11.8";
        Path dir = Files.createDirectories(game.resolve("shaderpacks").resolve(pack));
        Path sidecar = dir.resolveSibling(pack + ".txt");
        String settings = """
                AAA_THIS_IS_A_EUPHORIA_PATCHES_SETTINGS_FILE=true
                AAB_FOR_EUPHORIA_PATCHES_VERSION_1_11_8=true
                AURORA_PATTERN_WARP=1
                MOON_GLARE_AMOUNT=14
                SUN_MOON_HORIZON=false
                SUN_MOON_STYLE_DEFINE=2
                """;
        Files.writeString(sidecar, settings);
        var fromIris = MetalitySettingsConfig.loadPackOverrides(game, pack);
        assertEquals(6, fromIris.size());
        assertEquals("false", fromIris.get("SUN_MOON_HORIZON"));
        MetalitySettingsConfig.savePackOverrides(game, pack, Map.of("MOON_GLARE_AMOUNT", "12"));
        var edited = MetalitySettingsConfig.loadPackOverrides(game, pack);
        assertEquals("12", edited.get("MOON_GLARE_AMOUNT"));
        assertEquals("2", edited.get("SUN_MOON_STYLE_DEFINE"));
        assertEquals(settings, Files.readString(sidecar));
        Files.writeString(sidecar, settings.replace("1_11_8", "1_10_5"));
        org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
                () -> MetalitySettingsConfig.loadPackOverrides(game, pack));
    }

    /** The settings file copied from Iris says 14. Choosing the pack's own default of 10 has to outlive a restart. */
    @Test
    void returningAnImportedOptionToItsDefaultSurvivesARestart(@TempDir Path game) throws IOException {
        String pack = "ComplementaryUnbound_r5.10.1 + EuphoriaPatches_1.11.8";
        Files.createDirectories(game.resolve("shaderpacks").resolve(pack));
        Files.writeString(game.resolve("shaderpacks").resolve(pack + ".txt"), """
                AAA_THIS_IS_A_EUPHORIA_PATCHES_SETTINGS_FILE=true
                AAB_FOR_EUPHORIA_PATCHES_VERSION_1_11_8=true
                MOON_GLARE_AMOUNT=14
                """);
        MetalitySettingsConfig.savePackOptions(game, pack, List.of(
                new ShaderPackOption("MOON_GLARE_AMOUNT", "10", "10", List.of(), false, null),
                new ShaderPackOption("AURORA_PATTERN_WARP", "1", "0", List.of(), false, null),
                new ShaderPackOption("CLOUD_QUALITY", "2", "2", List.of(), false, null)));
        var reloaded = MetalitySettingsConfig.loadPackOverrides(game, pack);
        assertEquals("10", reloaded.get("MOON_GLARE_AMOUNT"));
        assertEquals("1", reloaded.get("AURORA_PATTERN_WARP"));
        assertFalse(reloaded.containsKey("CLOUD_QUALITY"));
    }

    /** The Performance pack ships one extra file. The game must read it, and a player's own changes must outlive it. */
    @Test
    void performancePresetIsReadAndThePlayersChangesOutliveIt(@TempDir Path game) throws IOException {
        String pack = "ComplementaryUnbound_r5.10.1 + EuphoriaPatches_1.11.8";
        Path packaging = Path.of(System.getProperty("user.dir")).resolveSibling("packaging").resolve("modrinth");
        Path shaders = Files.createDirectories(game.resolve("shaderpacks"));
        Files.copy(packaging.resolve("defaults/shaderpacks/" + pack + ".txt"), shaders.resolve(pack + ".txt"));
        Path installed = MetalitySettingsConfig.packOverridesFile(game, pack);
        Files.copy(packaging.resolve("presets/performance/shaderpacks").resolve(installed.getFileName()), installed);

        var first = MetalitySettingsConfig.loadPackOverrides(game, pack);
        assertEquals("128.0", first.get("shadowDistance"));
        assertEquals("1", first.get("LIGHTSHAFT_QUALI_DEFINE"));
        assertEquals("1", first.get("SHADOW_QUALITY"));
        assertEquals("1", first.get("BLOCK_REFLECT_QUALITY"));
        assertEquals("14", first.get("MOON_GLARE_AMOUNT"), "the preset must leave the other defaults alone");

        // The player puts shadow quality back to the pack's default and picks a longer shadow range.
        MetalitySettingsConfig.savePackOptions(game, pack, List.of(
                new ShaderPackOption("shadowDistance", "256.0", "192.0", List.of(), false, null),
                new ShaderPackOption("LIGHTSHAFT_QUALI_DEFINE", "1", "2", List.of(), false, null),
                new ShaderPackOption("SHADOW_QUALITY", "2", "2", List.of(), false, null),
                new ShaderPackOption("BLOCK_REFLECT_QUALITY", "1", "3", List.of(), false, null),
                new ShaderPackOption("MOON_GLARE_AMOUNT", "14", "10", List.of(), false, null)));
        assertTrue(Files.exists(installed), "if this file goes, the launcher pack would put the preset back");
        var second = MetalitySettingsConfig.loadPackOverrides(game, pack);
        assertEquals("256.0", second.get("shadowDistance"));
        assertFalse(second.containsKey("SHADOW_QUALITY"));
        assertEquals("1", second.get("BLOCK_REFLECT_QUALITY"));
    }

    /** Every option back at the pack's own default must still leave a file, or the preset would return on the next start. */
    @Test
    void resettingEverythingDoesNotBringThePresetBack(@TempDir Path game) throws IOException {
        String pack = "ComplementaryUnbound_r5.10.1 + EuphoriaPatches_1.11.8";
        Path packaging = Path.of(System.getProperty("user.dir")).resolveSibling("packaging").resolve("modrinth");
        Files.createDirectories(game.resolve("shaderpacks"));
        Files.copy(packaging.resolve("defaults/shaderpacks/" + pack + ".txt"), game.resolve("shaderpacks").resolve(pack + ".txt"));
        MetalitySettingsConfig.savePackOptions(game, pack, List.of(
                new ShaderPackOption("shadowDistance", "192.0", "192.0", List.of(), false, null),
                new ShaderPackOption("MOON_GLARE_AMOUNT", "10", "10", List.of(), false, null)));
        assertTrue(Files.exists(MetalitySettingsConfig.packOverridesFile(game, pack)));
    }

    @Test
    void configSaveAndLoadRoundtrip(@TempDir Path tempDir) {
        MetalitySettingsConfig cfg = MetalitySettingsConfig.load(tempDir);
        cfg.setShadersEnabled(false);
        cfg.setActiveShaderPack("meteor-shader");
        cfg.setHardwareRayTracing(false);
        cfg.setEnableEdr(false);
        cfg.setThermalAdaptiveScaling(false);
        cfg.setShaderRenderScale(0.67f);
        cfg.setMaxFramesInFlight(2);
        cfg.setSuppressVanillaWater(false);
        cfg.setConnectedGlass(false);
        cfg.setDynamicLightsEnabled(false);
        cfg.setInteractiveRipplesEnabled(false);
        cfg.setTelemetryHudMode(TelemetryHudMode.DETAILED);
        cfg.setLiveShaderPreviewBackdrop(false);
        cfg.save();

        MetalitySettingsConfig reloaded = MetalitySettingsConfig.load(tempDir);
        assertFalse(reloaded.isShadersEnabled());
        assertEquals("meteor-shader", reloaded.getActiveShaderPack());
        assertFalse(reloaded.isHardwareRayTracing());
        assertFalse(reloaded.isEnableEdr());
        assertFalse(reloaded.isThermalAdaptiveScaling());
        assertEquals(0.67f, reloaded.getShaderRenderScale(), 0.001f);
        assertEquals(2, reloaded.getMaxFramesInFlight());
        assertFalse(reloaded.isSuppressVanillaWater());
        assertFalse(reloaded.isConnectedGlass());
        assertFalse(reloaded.isDynamicLightsEnabled());
        assertFalse(reloaded.isInteractiveRipplesEnabled());
        assertEquals(TelemetryHudMode.DETAILED, reloaded.getTelemetryHudMode());
        assertFalse(reloaded.isLiveShaderPreviewBackdrop());
    }

    @Test
    void existingConfigWithoutConnectedGlassDefaultsToTrue(@TempDir Path tempDir) throws IOException {
        Path cfgFile = MetalitySettingsConfig.configFilePath(tempDir);
        Files.createDirectories(cfgFile.getParent());
        Files.writeString(cfgFile, "shadersEnabled=true\nsuppressVanillaWater=true\n", StandardCharsets.UTF_8);

        MetalitySettingsConfig loaded = MetalitySettingsConfig.load(tempDir);
        assertTrue(loaded.isConnectedGlass(), "Missing connectedGlass key must default to true");

        loaded.setConnectedGlass(false);
        loaded.resetEngineDefaults();
        assertTrue(loaded.isConnectedGlass(), "resetEngineDefaults must restore connectedGlass to true");
    }

    @Test
    void packOverridesSaveLoadAndDelete(@TempDir Path tempDir) {
        MetalitySettingsConfig.savePackOverrides(tempDir, "meteor-shader", Map.of(
                "EXPOSURE", "1.10",
                "BLOOM_STRENGTH", "0.5"
        ));
        Map<String, String> loaded = MetalitySettingsConfig.loadPackOverrides(tempDir, "meteor-shader");
        assertEquals("1.10", loaded.get("EXPOSURE"));
        assertEquals("0.5", loaded.get("BLOOM_STRENGTH"));

        MetalitySettingsConfig.savePackOverrides(tempDir, "meteor-shader", Map.of());
        assertFalse(Files.exists(MetalitySettingsConfig.packOverridesFile(tempDir, "meteor-shader")));
    }

    @Test
    void scannerFindsApertureLegacyZipAndExternalDedupe(@TempDir Path tempDir) throws IOException {
        Path packsDir = tempDir.resolve("shaderpacks");
        Path apertureDir = packsDir.resolve("meteor-shader");
        Files.createDirectories(apertureDir);
        Files.writeString(apertureDir.resolve("pack.ts"), "// pack", StandardCharsets.UTF_8);

        Path irisZip = packsDir.resolve("ComplementaryTest.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(irisZip))) {
            zos.putNextEntry(new ZipEntry("shaders/final.fsh"));
            zos.write("void main() {}".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        Files.writeString(packsDir.resolve("meteor-shader.properties"), "EXPOSURE=1.0\n", StandardCharsets.UTF_8);

        Path externalPack = tempDir.resolve("external-pack");
        Files.createDirectories(externalPack);
        Files.writeString(externalPack.resolve("pack.ts"), "// external", StandardCharsets.UTF_8);

        List<ShaderPackScanner.DiscoveredPack> packs = ShaderPackScanner.scan(packsDir, externalPack);
        assertEquals(3, packs.size());
        assertEquals(ShaderPackFormat.APERTURE_TS, packs.get(0).format());
        assertEquals(ShaderPackFormat.APERTURE_TS, packs.get(1).format());
        assertEquals(ShaderPackFormat.LEGACY_IRIS_GLSL, packs.get(2).format());
        assertTrue(packs.stream().anyMatch(ShaderPackScanner.DiscoveredPack::external));

        // Dedupe when extraActivePackPath points inside shaderpacksDir
        List<ShaderPackScanner.DiscoveredPack> deduped = ShaderPackScanner.scan(packsDir, apertureDir);
        assertEquals(2, deduped.size());
        assertFalse(deduped.get(0).external());

        // Dropped valid pack vs invalid file
        Path dropSource = tempDir.resolve("dropped-iris.zip");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(dropSource))) {
            zos.putNextEntry(new ZipEntry("shaders/composite.fsh"));
            zos.write("void main() {}".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }
        Path imported = ShaderPackScanner.importDroppedPack(dropSource, packsDir);
        assertTrue(Files.isRegularFile(imported));

        Path bogusFile = tempDir.resolve("notes.txt");
        Files.writeString(bogusFile, "hello");
        assertThrows(IOException.class, () -> ShaderPackScanner.importDroppedPack(bogusFile, packsDir));
    }
}
