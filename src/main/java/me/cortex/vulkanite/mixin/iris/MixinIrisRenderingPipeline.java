package me.cortex.vulkanite.mixin.iris;

import it.unimi.dsi.fastutil.objects.Object2ObjectMap;
import it.unimi.dsi.fastutil.objects.Object2ObjectMap.Entry;
import me.cortex.vulkanite.aperture.AperturePipelineAccess;
import me.cortex.vulkanite.client.Vulkanite;
import me.cortex.vulkanite.client.rendering.VulkanPipeline;
import me.cortex.vulkanite.compat.*;
import me.cortex.vulkanite.lib.base.VContext;
import me.cortex.vulkanite.lib.base.VRef;
import me.cortex.vulkanite.lib.memory.VGImage;
import net.irisshaders.aperture.misc.NamespacedId;
import net.irisshaders.aperture.pack.AperturePack;
import net.irisshaders.aperture.pack.AperturePipeline;
import net.irisshaders.aperture.pack.uniform.WorldState;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.state.CameraRenderState;
import net.minecraft.util.profiling.Profiler;
import org.graalvm.polyglot.Source;
import org.joml.Vector4fc;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

@Mixin(value = AperturePipeline.class, remap = false)
public class MixinIrisRenderingPipeline implements AperturePipelineAccess {

    @Unique private RaytracingShaderSet[] rtShaderPasses = null;
    @Unique private VContext ctx;
    @Unique private VulkanPipeline pipeline;

    @Unique
    private List<VRef<VGImage>> getCustomTextures() {
        return List.of();
    }

    @Inject(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/minecraft/Util;getMillis()J"))
    private void injectRTShader(AperturePack pack, Path root, Source jsSource, NamespacedId dimension, CallbackInfo ci) {
        ctx = Vulkanite.INSTANCE.getCtx();

        pipeline = new VulkanPipeline(ctx, Vulkanite.INSTANCE.getAccelerationManager());
    }

    @Inject(method = "startFrame", at = @At("HEAD"))
    private void iris$start(WorldState state, Vector4fc fogColor, CallbackInfoReturnable<Boolean> cir) {
        pipeline.newFrame();
    }


    @Inject(method = "close", at = @At("TAIL"))
    private void destory(CallbackInfo ci) {
        if (ctx == null) return;

        ctx.cmd.waitQueueIdle(0);
        pipeline.destory();
        rtShaderPasses = null;
        pipeline = null;

        // Force a GC, collect all dangling resources
        System.gc();
    }

    @Override
    public VulkanPipeline getPipeline() {
        return pipeline;
    }
}
