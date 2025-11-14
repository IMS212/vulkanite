package me.cortex.vulkanite.mixin.minecraft;

import com.mojang.blaze3d.systems.RenderSystem;
import me.cortex.vulkanite.client.Vulkanite;
import net.minecraft.client.Minecraft;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Minecraft.class)
public class MixinMinecraftClient {
    @Inject(method = "runTick", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/GameRenderer;render(Lnet/minecraft/client/DeltaTracker;Z)V", shift = At.Shift.BEFORE))
    private void onRenderTick(boolean tick, CallbackInfo ci) {
        Vulkanite.INSTANCE.renderTick();
    }

    @Inject(method = "runTick", at = @At(value = "TAIL"))
    private void tickFences(boolean tick, CallbackInfo ci) {
        Vulkanite.INSTANCE.fenceTick();
    }
}
