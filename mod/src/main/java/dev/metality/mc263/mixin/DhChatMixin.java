package dev.metality.mc263.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** DH 3.5 dispatches notices during LOD drawing. Glyph uploads need a closed render pass. */
@Pseudo
@Mixin(targets = "com.seibel.distanthorizons.common.wrappers.minecraft.MinecraftClientWrapper", remap = false)
abstract class DhChatMixin {
    @Redirect(method = "lambda$sendChatMessage$0", require = 0, at = @At(value = "INVOKE",
            target = "Lnet/minecraft/client/player/LocalPlayer;sendSystemMessage(Lnet/minecraft/network/chat/Component;)V"))
    private static void metality$queueNotice(LocalPlayer player, Component message) {
        Minecraft client = Minecraft.getInstance();
        client.schedule(() -> {
            if (player == client.player) player.sendSystemMessage(message);
        });
    }
}
