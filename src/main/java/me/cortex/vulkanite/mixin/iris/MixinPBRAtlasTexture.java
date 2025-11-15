package me.cortex.vulkanite.mixin.iris;

import com.mojang.blaze3d.opengl.GlStateManager;
import com.mojang.blaze3d.opengl.GlTexture;
import com.mojang.blaze3d.systems.GpuDevice;
import com.mojang.blaze3d.textures.GpuTexture;
import com.mojang.blaze3d.textures.TextureFormat;
import me.cortex.vulkanite.client.Vulkanite;
import me.cortex.vulkanite.compat.IVGImage;
import me.cortex.vulkanite.lib.base.VRef;
import net.irisshaders.aperture.pbr.texture.PBRAtlasTexture;
import net.minecraft.client.renderer.texture.AbstractTexture;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import static org.lwjgl.opengl.GL11C.GL_RGBA8;
import static org.lwjgl.opengl.GL11C.glDeleteTextures;
import static org.lwjgl.vulkan.VK10.*;

@Mixin(PBRAtlasTexture.class)
public abstract class MixinPBRAtlasTexture extends AbstractTexture implements IVGImage  {
    @Redirect(method = "upload", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/systems/GpuDevice;createTexture(Ljava/lang/String;ILcom/mojang/blaze3d/textures/TextureFormat;IIII)Lcom/mojang/blaze3d/textures/GpuTexture;"))
    private GpuTexture redirect(GpuDevice instance, String string, int usage, TextureFormat textureFormat, int width, int height, int depth, int maxLevel) {
        if (getVGImage() != null) {
            System.err.println("Vulkan image already allocated, releasing");
            setVGImage(null);
        }
        var img = Vulkanite.INSTANCE.getCtx().memory.createSharedImage(
                width,
                height,
                maxLevel,
                VK_FORMAT_R8G8B8A8_UNORM,
                GL_RGBA8,
                VK_IMAGE_USAGE_TRANSFER_DST_BIT | VK_IMAGE_USAGE_SAMPLED_BIT,
                VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        img.get().setDebugUtilsObjectName("PBRAtlasTexture");
        setVGImage(img);

        Vulkanite.INSTANCE.getCtx().cmd.executeWait(cmdbuf -> {
            cmdbuf.encodeImageTransition(new VRef<>(img.get()), VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_ASPECT_COLOR_BIT, VK_REMAINING_MIP_LEVELS);
        });

        return new GlTexture(usage, string, textureFormat, width, height, depth, maxLevel, img.get().glId);
    }
}
