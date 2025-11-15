package me.cortex.vulkanite.mixin.iris;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.VertexFormat;
import com.mojang.blaze3d.vertex.VertexFormatElement;
import net.irisshaders.aperture.vertex.CustomVertexFormats;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CustomVertexFormats.class)
public abstract class MixinVertexFormat {
    @Shadow
    protected static void debug(VertexFormat format) {
    }

    @Shadow @Final public static VertexFormat ENTITY;

    @Redirect(method = "<clinit>", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/VertexFormatElement;register(IILcom/mojang/blaze3d/vertex/VertexFormatElement$Type;Lcom/mojang/blaze3d/vertex/VertexFormatElement$Usage;I)Lcom/mojang/blaze3d/vertex/VertexFormatElement;"))
    private static VertexFormatElement iris$pad(int i, int j, VertexFormatElement.Type type, VertexFormatElement.Usage usage, int k) {
        return VertexFormatElement.register(i, j, type, usage, k == 3 ? 4 : k);
    }

    @WrapOperation(method = "<clinit>", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/VertexFormat$Builder;build()Lcom/mojang/blaze3d/vertex/VertexFormat;", ordinal = 1))
    private static VertexFormat iris$bu(VertexFormat.Builder instance, Operation<VertexFormat> original) {

        return original.call(instance.padding(8));
    }
    @Inject(method = "<clinit>", at = @At("RETURN"))
    private static void iris$f(CallbackInfo ci) {
        debug(ENTITY);
    }
}
