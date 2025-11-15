package me.cortex.vulkanite.mixin.iris;

import me.cortex.vulkanite.client.Vulkanite;
import me.cortex.vulkanite.compat.IRenderTargetVkGetter;
import me.cortex.vulkanite.lib.base.VRef;
import me.cortex.vulkanite.lib.memory.VGImage;
import me.cortex.vulkanite.lib.other.FormatConverter;
import net.irisshaders.aperture.MathHelpers;
import net.irisshaders.aperture.opengl.texture.InternalTextureFormat;
import net.irisshaders.aperture.pack.texture.storage.RenderTexture;
import org.lwjgl.opengl.GL46C;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.vulkan.VK10.*;

@Mixin(value = RenderTexture.class, remap = false)
public abstract class MixinRenderTarget implements IRenderTargetVkGetter {
    @Shadow
    @Final
    private int depth;

    @Shadow
    @Final
    private int dimensions;

    @Shadow
    @Final
    private String samplerName;
    @Unique
    private VRef<VGImage> vkImage;

    /**
     * @author IMS
     * @reason fuck
     */
    @Overwrite
    private int createTex(int dimensions, boolean mipmap, InternalTextureFormat format, int width, int height, int depth) {
        int texture = 0;
        var ctx = Vulkanite.INSTANCE.getCtx();

        int mipLevels = 1;
        if (mipmap) {
            if (dimensions == 1) {
                mipLevels = 1 + MathHelpers.log2(width);
            } else if (dimensions == 2) {
                mipLevels = 1 + MathHelpers.log2(Math.max(width, height));
            } else if (dimensions == 3) {
                mipLevels = 1 + MathHelpers.log2(Math.max(width, Math.max(height, depth)));
            }
        }

        vkImage = ctx.memory.createSharedImage(dimensions, width, height, depth, mipLevels, FormatConverter.getVkFormatFromGl(format), format.getGlFormat(), VK_IMAGE_USAGE_STORAGE_BIT | VK_IMAGE_USAGE_SAMPLED_BIT , VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        vkImage.get().setDebugUtilsObjectName(this.samplerName);

        texture = vkImage.get().glId;
        Vulkanite.INSTANCE.getCtx().cmd.executeWait(cmdbuf -> {
            cmdbuf.encodeImageTransition(new VRef<>(vkImage.get()), VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_ASPECT_COLOR_BIT, VK_REMAINING_MIP_LEVELS);
        });

        return texture;
    }

    public VRef<VGImage> getMain() {
        return vkImage.addRef();
    }
}
