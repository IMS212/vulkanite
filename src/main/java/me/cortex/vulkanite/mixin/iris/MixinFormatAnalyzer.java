package me.cortex.vulkanite.mixin.iris;

import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexType;
import net.irisshaders.iris.pipeline.programs.SodiumPrograms;
import net.irisshaders.iris.vertices.sodium.terrain.FormatAnalyzer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

@Mixin(SodiumPrograms.class)
public class MixinFormatAnalyzer {
    @Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/irisshaders/iris/vertices/sodium/terrain/FormatAnalyzer;createFormat(ZZZZ)Lnet/caffeinemc/mods/sodium/client/render/chunk/vertex/format/ChunkVertexType;"))
    private ChunkVertexType c(boolean blockIdOffset, boolean normalOffset, boolean midUvOffset, boolean midBlockOffset) {
        return FormatAnalyzer.createFormat(true, true, true, false);
    }
}
