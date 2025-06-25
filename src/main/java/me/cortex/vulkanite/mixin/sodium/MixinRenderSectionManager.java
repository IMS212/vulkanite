package me.cortex.vulkanite.mixin.sodium;

import it.unimi.dsi.fastutil.longs.Long2ReferenceMap;
import it.unimi.dsi.fastutil.objects.Reference2ReferenceLinkedOpenHashMap;
import me.cortex.vulkanite.compat.IAccelerationBuildResult;
import me.cortex.vulkanite.client.Vulkanite;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSection;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.BuilderTaskOutput;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.ChunkBuildOutput;
import net.caffeinemc.mods.sodium.client.util.NativeBuffer;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.ArrayList;

@Mixin(value = RenderSectionManager.class, remap = false)
public abstract class MixinRenderSectionManager {
    @Shadow @Final private Long2ReferenceMap<RenderSection> sectionByPosition;

    @Inject(method = "destroy", at = @At("HEAD"))
    private void onDestroy(CallbackInfo ci) {
        for (var section : sectionByPosition.values()) {
            Vulkanite.INSTANCE.sectionRemove(section);
        }
        Vulkanite.INSTANCE.destroy();
    }

    @Redirect(method = "destroy", at = @At(value = "INVOKE", target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/BuilderTaskOutput;destroy()V"))
    private void destroyAccelerationData(BuilderTaskOutput instance) {
        //var data = ((IAccelerationBuildResult)instance).getAccelerationGeometryData();
        instance.destroy();
        //TODO: need to ingest and cleanup all the blas builds and tlas updates
    }

    @Inject(method = "processChunkBuildResults", at = @At("HEAD"))
    private void processResults(ArrayList<BuilderTaskOutput> results, CallbackInfoReturnable<Boolean> cir) {
        Reference2ReferenceLinkedOpenHashMap<RenderSection, ChunkBuildOutput> map = new Reference2ReferenceLinkedOpenHashMap<>();
        for(BuilderTaskOutput o : results) {
            if (o instanceof ChunkBuildOutput output) {
                if (((IAccelerationBuildResult)output).getAccelerationGeometryData() == null)
                    continue;
                if (!output.render.isDisposed() && output.render.getLastSubmittedFrame() <= output.submitTime) {
                    RenderSection render = output.render;
                    ChunkBuildOutput previous = map.get(render);
                    if (previous == null || previous.submitTime < output.submitTime) {
                        var prev = map.put(render, output);
                    }
                }
            }
        }
        if (!map.values().isEmpty()) {
            Vulkanite.INSTANCE.upload(new ArrayList<>(map.values()));
        }
    }
}
