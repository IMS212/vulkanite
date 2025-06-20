package me.cortex.vulkanite.mixin.iris;

import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import net.irisshaders.iris.vertices.IrisVertexFormats;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(IrisVertexFormats.class)
public abstract class MixinVertexFormat {
    @Shadow
    protected static void debug(VertexFormat format) {
    }

    @Shadow @Final public static VertexFormat ENTITY;

    @Redirect(method = "<clinit>", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/VertexFormatElement;register(IILcom/mojang/blaze3d/vertex/VertexFormatElement$Type;Lcom/mojang/blaze3d/vertex/VertexFormatElement$Usage;I)Lcom/mojang/blaze3d/vertex/VertexFormatElement;"))
    private static VertexFormatElement iris$a(int id, int index, VertexFormatElement.Type type, VertexFormatElement.Usage usage, int count) {
        if (usage == VertexFormatElement.Usage.UV && count == 3) count = 4;
        return VertexFormatElement.register(id, index, type, usage, count);
    }

    @Inject(method = "<clinit>", at = @At("RETURN"))
    private static void iris$f(CallbackInfo ci) {
        debug(ENTITY);
    }
}
