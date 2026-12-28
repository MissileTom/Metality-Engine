package dev.metality.mc263.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import java.util.WeakHashMap;
import org.spongepowered.asm.mixin.Unique;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.OptionInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Serialize the underlying slider value while leaving the renderer's live gamma untouched. */
@Mixin(targets = "net.minecraft.client.Options$3", remap = false)
abstract class OptionsWriterMixin {
    // Minecraft saves the loaded settings once before applying the in-game boost.
    // Keep the last valid slider per instance without retaining old clients.
    @Unique
    private static final WeakHashMap<OptionInstance<?>, Double> metality$gamma = new WeakHashMap<>();

    @ModifyExpressionValue(
            method = "process(Ljava/lang/String;Lnet/minecraft/client/OptionInstance;)V",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/client/OptionInstance;get()Ljava/lang/Object;"))
    private Object metality$persistSlider(Object live, String key, OptionInstance<?> option) {
        if (!"gamma".equals(key) || !(live instanceof Double current)
                || !FabricLoader.getInstance().isModLoaded("fullbright")) return live;
        if (current >= 0.0 && current <= 1.0) {
            metality$gamma.put(option, current);
        } else if (current > 1.0) {
            return metality$gamma.getOrDefault(option, current);
        }
        return live;
    }
}
