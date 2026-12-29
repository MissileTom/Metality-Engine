package dev.metality.mc263.bench;

import dev.metality.config.ShaderPackSetup;
import dev.metality.mc263.renderpearl.MetalDeviceBackend;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/** {@code /metality check}: five minutes of ordinary play, then a small text file to send back. */
public final class MetalityCheck {
    private static final String FILE = "metality-check.txt";

    private record Step(String key, int seconds, CheckReport.Phase phase) {}

    private static List<Step> steps;
    private static int step;
    private static long stepStart;
    private static long lastFrame;
    private static long skippedFrames;
    private static long peakAllocated;
    private static long peakHeap;
    private static int hottest;
    private static float lowestScale;

    private MetalityCheck() {}

    public static void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, context) -> dispatcher.register(
                ClientCommands.literal("metality").then(ClientCommands.literal("check").executes(command -> {
                    start();
                    return 1;
                }))));
        ClientTickEvents.END_CLIENT_TICK.register(MetalityCheck::tick);
    }

    private static void start() {
        steps = List.of(
                new Step("settle", 60, null),
                new Step("still", 80, new CheckReport.Phase("still")),
                new Step("looking", 80, new CheckReport.Phase("looking")),
                new Step("moving", 80, new CheckReport.Phase("moving")));
        step = 0;
        skippedFrames = peakAllocated = peakHeap = lastFrame = 0;
        hottest = 0;
        lowestScale = 1;
        stepStart = System.nanoTime();
    }

    /** Called at the start of every frame. Costs one null check when no check is running. */
    public static void onFrame(Minecraft client) {
        if (steps == null) return;
        long now = System.nanoTime();
        // A menu or another window in front changes the frame rate, so those frames do not count.
        boolean playing = client.level != null && client.gui.screen() == null && client.isWindowActive();
        CheckReport.Phase phase = steps.get(step).phase();
        if (!playing) skippedFrames++;
        else if (lastFrame != 0 && phase != null) phase.add(now - lastFrame);
        lastFrame = playing ? now : 0;
    }

    private static void tick(Minecraft client) {
        if (steps == null) return;
        if (client.level == null) {
            finish(client, false);
            return;
        }
        MetalDeviceBackend.activeInstance().ifPresent(backend -> {
            var memory = backend.metalDevice().queryUmaPressure();
            peakAllocated = Math.max(peakAllocated, memory.currentAllocatedBytes());
            hottest = Math.max(hottest, memory.thermalStateLevel());
            lowestScale = Math.min(lowestScale, backend.metalDevice().shaderRenderScale());
        });
        Runtime java = Runtime.getRuntime();
        peakHeap = Math.max(peakHeap, java.totalMemory() - java.freeMemory());
        long left = steps.get(step).seconds() - (System.nanoTime() - stepStart) / 1_000_000_000L;
        if (left <= 0) {
            lastFrame = 0;
            stepStart = System.nanoTime();
            if (++step == steps.size()) {
                finish(client, true);
                return;
            }
        }
        client.gui.hud.setOverlayMessage(
                Component.translatable("metality.check." + steps.get(step).key(), Math.max(left, 0)), false);
    }

    private static void finish(Minecraft client, boolean complete) {
        List<Step> done = steps;
        steps = null;
        CheckReport report = describe(client, complete);
        List<CheckReport.Phase> phases = done.stream().map(Step::phase).filter(java.util.Objects::nonNull).toList();
        Thread.ofVirtual().start(() -> {
            // These macOS commands report hardware and power only. Nothing here identifies the Mac or its owner.
            report.put("macModel", run("sysctl", "-n", "hw.model"));
            report.put("memoryGiB", gib(run("sysctl", "-n", "hw.memsize")));
            report.put("power", run("pmset", "-g", "batt").contains("AC Power") ? "plugged in" : "battery");
            report.put("lowPowerMode", run("pmset", "-g").matches("(?s).*lowpowermode\\s+1.*"));
            String message;
            try {
                Files.writeString(FabricLoader.getInstance().getGameDir().resolve(FILE), report.text(phases), StandardCharsets.UTF_8);
                message = "metality.check.done";
            } catch (IOException failure) {
                message = "metality.check.failed";
            }
            String key = message;
            client.execute(() -> client.gui.hud.getChat().addClientSystemMessage(Component.translatable(key, FILE)));
        });
    }

    private static CheckReport describe(Minecraft client, boolean complete) {
        CheckReport report = new CheckReport();
        FabricLoader loader = FabricLoader.getInstance();
        report.put("complete", complete);
        report.put("metality", loader.getModContainer("metality").orElseThrow().getMetadata().getVersion().getFriendlyString());
        report.put("macOS", System.getProperty("os.version"));
        report.put("java", System.getProperty("java.version"));
        report.put("cpuCores", Runtime.getRuntime().availableProcessors());
        report.put("javaHeapLimitMiB", Runtime.getRuntime().maxMemory() >> 20);
        report.put("javaHeapPeakMiB", peakHeap >> 20);
        MetalDeviceBackend.activeInstance().ifPresentOrElse(backend -> {
            var gpu = backend.metalDevice().capabilities();
            report.put("gpu", gpu.deviceName());
            report.put("gpuFamily", "Apple" + gpu.appleGpuFamily());
            report.put("metal4", gpu.metal4CommandQueue());
            report.put("hardwareRayTracing", gpu.hardwareRayTracing());
            report.put("argumentBuffersTier2", gpu.argumentBuffersTier2());
            report.put("metalFXTemporal", gpu.metalFXTemporal());
            report.put("gpuMemoryAdvisedMiB", gpu.recommendedMaxWorkingSetBytes() >> 20);
            report.put("gpuMemoryPeakMiB", peakAllocated >> 20);
            report.put("hottestThermalState", hottest);
            report.put("lowestRenderScale", lowestScale);
            var shaders = backend.publicEngine().shaders();
            report.put("shaderSetup", ShaderPackSetup.check(loader.getGameDir(), backend.settingsConfig()));
            report.put("shaderPack", shaders.activePackInfo().map(info -> info.packName()).orElse("none"));
            report.put("shaderPasses", shaders.activePackInfo().map(info -> info.totalPasses()).orElse(0));
            report.put("changedShaderOptions", shaders.activePackOptions().stream()
                    .filter(option -> !option.currentValue().equals(option.defaultValue()))
                    .map(option -> option.name() + ":" + option.currentValue()).sorted().collect(Collectors.joining(" ")));
        }, () -> report.put("gpu", "Metality renderer not active"));
        var window = client.getWindow();
        var options = client.options;
        report.put("frameSize", window.getWidth() + "x" + window.getHeight());
        report.put("vsync", options.enableVsync().get());
        report.put("fpsCap", options.framerateLimit().get());
        report.put("renderDistance", options.renderDistance().get());
        report.put("simulationDistance", options.simulationDistance().get());
        report.put("gamma", options.gamma().get());
        report.put("fov", options.fov().get());
        report.put("singleplayer", client.hasSingleplayerServer());
        report.put("framesSkippedInMenus", skippedFrames);
        List<String> mods = new ArrayList<>();
        loader.getAllMods().stream().filter(mod -> mod.getContainingMod().isEmpty())
                .forEach(mod -> mods.add(mod.getMetadata().getId() + ":" + mod.getMetadata().getVersion().getFriendlyString()));
        mods.sort(null);
        report.put("mods", String.join(" ", mods));
        return report;
    }

    private static String gib(String bytes) {
        try {
            return String.format(Locale.ROOT, "%.0f", Long.parseLong(bytes) / (double) (1L << 30));
        } catch (NumberFormatException unreadable) {
            return "unknown";
        }
    }

    private static String run(String... command) {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            return new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
        } catch (IOException unavailable) {
            return "unknown";
        }
    }
}
