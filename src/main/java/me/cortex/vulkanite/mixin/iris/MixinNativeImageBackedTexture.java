package me.cortex.vulkanite.mixin.iris;

import com.mojang.blaze3d.opengl.GlStateManager;
import com.mojang.blaze3d.platform.TextureUtil;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.TextureFormat;
import me.cortex.vulkanite.client.Vulkanite;
import me.cortex.vulkanite.compat.IVGImage;
import me.cortex.vulkanite.lib.base.VRef;
import net.irisshaders.iris.targets.backed.NativeImageBackedCustomTexture;
import net.minecraft.client.texture.AbstractTexture;
import net.minecraft.client.texture.GlTexture;
import net.minecraft.client.texture.NativeImageBackedTexture;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.function.Supplier;

import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.vulkan.VK10.*;

@Mixin(value = NativeImageBackedTexture.class, remap = false)
public abstract class MixinNativeImageBackedTexture extends AbstractTexture implements IVGImage {
    @Redirect(remap = true, method = "createTexture(Ljava/util/function/Supplier;)V", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/GpuDevice;createTexture(Ljava/util/function/Supplier;ILcom/mojang/blaze3d/textures/TextureFormat;IIII)Lcom/mojang/blaze3d/textures/GpuTexture;"))
    private GpuTexture redirectGen(GpuDevice instance, Supplier<String> stringSupplier, int usage, TextureFormat textureFormat, int width, int height, int depth, int mipLevel) {
        if(!((Object) this instanceof NativeImageBackedCustomTexture)) {
            return instance.createTexture(stringSupplier, usage, textureFormat, width, height, depth, mipLevel);
        }

        if (getVGImage() != null) {
            System.err.println("Vulkan image already allocated, releasing");
            setVGImage(null);
        }

        var img = Vulkanite.INSTANCE.getCtx().memory.createSharedImage(
                width,
                height,
                1,
                VK_FORMAT_R8G8B8A8_UNORM,
                GL_RGBA8,
                VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT,
                VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        img.get().setDebugUtilsObjectName("NativeImageBackedTexture");
        setVGImage(img);

        Vulkanite.INSTANCE.getCtx().cmd.executeWait(cmdbuf -> {
            cmdbuf.encodeImageTransition(new VRef<>(img.get()), VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_ASPECT_COLOR_BIT, VK_REMAINING_MIP_LEVELS);
        });

        GlStateManager._bindTexture(img.get().glId);
        return new GlTexture(usage, stringSupplier.get(), textureFormat, width, height, depth, mipLevel, img.get().glId);
    }
}
