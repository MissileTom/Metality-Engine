package dev.metality.mc263.gui;

import dev.metality.config.MetalitySettingsConfig;
import dev.metality.config.ShaderPackSetup;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AlertScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Tells the player, once per launch, that the selected shader pack is absent and how to get it. */
public final class ShaderPackNotice {
    private static final Logger LOGGER = LoggerFactory.getLogger("Metality");
    private static boolean shown;

    private ShaderPackNotice() {}

    public static void register() {
        ScreenEvents.AFTER_INIT.register((client, screen, width, height) -> {
            if (!(screen instanceof TitleScreen) || shown) return;
            Component message = problem();
            if (message == null) return;
            shown = true;
            // Wait for this screen to finish opening before replacing it.
            client.schedule(() -> client.gui.setScreen(new AlertScreen(
                    () -> client.gui.setScreen(screen),
                    Component.translatable("metality.setup.title"), message)));
        });
        // Launching straight into a world or server skips the title screen.
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            if (shown) return;
            Component message = problem();
            if (message == null) return;
            shown = true;
            client.gui.hud.getChat().addClientSystemMessage(message);
        });
    }

    private static Component problem() {
        Path game = FabricLoader.getInstance().getGameDir();
        MetalitySettingsConfig config = MetalitySettingsConfig.load(game);
        ShaderPackSetup setup = ShaderPackSetup.check(game, config);
        String developer = System.getProperty("metality.shaderpack", "").trim();
        if (setup == ShaderPackSetup.READY || (!developer.isEmpty() && Files.exists(Path.of(developer)))) return null;
        LOGGER.warn("Selected shader pack '{}' cannot load: {}", config.getActiveShaderPack(), setup);
        return Component.translatable(setup == ShaderPackSetup.PACK_MISSING
                ? "metality.setup.pack_missing" : "metality.setup.settings_missing", config.getActiveShaderPack());
    }
}
