package me.cortex.vulkanite.mixin.iris;

import me.cortex.vulkanite.client.Vulkanite;
import me.cortex.vulkanite.compat.IRenderTargetVkGetter;
import me.cortex.vulkanite.lib.base.VRef;
import me.cortex.vulkanite.lib.memory.VGImage;
import me.cortex.vulkanite.lib.other.FormatConverter;
import net.irisshaders.iris.gl.texture.InternalTextureFormat;
import net.irisshaders.iris.gl.texture.PixelFormat;
import net.irisshaders.iris.targets.RenderTarget;
import org.spongepowered.asm.mixin.*;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import static org.lwjgl.opengl.GL11C.*;
import static org.lwjgl.vulkan.VK10.*;

@Mixin(value = RenderTarget.class, remap = false)
public abstract class MixinRenderTarget implements IRenderTargetVkGetter {
    @Shadow @Final private PixelFormat format;
    @Shadow @Final private InternalTextureFormat internalFormat;

    @Shadow protected abstract void setupTexture(int i, int i1, int i2, boolean b, boolean alt);

    @Unique private VRef<VGImage> vgMainTexture;
    @Unique private VRef<VGImage> vgAltTexture;

    @Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/opengl/GlStateManager;_genTexture()I"))
    private int redirectGen() {
        return 0;
    }

    @Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/irisshaders/iris/targets/RenderTarget;setupTexture(IIIZZ)V", ordinal = 0))
    private void redirectMain(RenderTarget instance, int texture, int width, int height, boolean allowsLinear, boolean alt) {
        setupTextures(width, height, allowsLinear);
    }

    @Redirect(method = "<init>", at = @At(value = "INVOKE", target = "Lnet/irisshaders/iris/targets/RenderTarget;setupTexture(IIIZZ)V", ordinal = 1))
    private void redirectAlt(RenderTarget instance, int texture, int width, int height, boolean allowsLinear, boolean alt) {}

    @Redirect(method = "setupTexture", at = @At(value = "INVOKE",target = "Lnet/irisshaders/iris/targets/RenderTarget;resizeTexture(IIIZ)V"))
    private void redirectResize(RenderTarget instance, int texture, int width, int height, boolean alt) {}

    @Overwrite
    public int getMainTexture() {
        return vgMainTexture.get().glId;
    }

    @Overwrite
    public int getAltTexture() {
        return vgAltTexture.get().glId;
    }

    @Overwrite
    public void resize(int width, int height) {
        glFinish();
        setupTextures(width, height, !internalFormat.getPixelFormat().isInteger());
    }

    private void setupTextures(int width, int height, boolean allowsLinear) {
        var ctx = Vulkanite.INSTANCE.getCtx();

        int glfmt = internalFormat.getGlFormat();
        glfmt = (glfmt == GL_RGBA) ? GL_RGBA8 : glfmt;

        int vkfmt = FormatConverter.getVkFormatFromGl(internalFormat);

        vgMainTexture = ctx.memory.createSharedImage(width, height, 1, vkfmt, glfmt, VK_IMAGE_USAGE_STORAGE_BIT , VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        vgAltTexture = ctx.memory.createSharedImage(width, height, 1, vkfmt, glfmt, VK_IMAGE_USAGE_STORAGE_BIT , VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        vgMainTexture.get().setDebugUtilsObjectName("RenderTarget Main");
        vgAltTexture.get().setDebugUtilsObjectName("RenderTarget Alt");
        Vulkanite.INSTANCE.getCtx().cmd.executeWait(cmdbuf -> {
            cmdbuf.encodeImageTransition(new VRef<>(vgMainTexture.get()), VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_ASPECT_COLOR_BIT, VK_REMAINING_MIP_LEVELS);
            cmdbuf.encodeImageTransition(new VRef<>(vgAltTexture.get()), VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_GENERAL, VK_IMAGE_ASPECT_COLOR_BIT, VK_REMAINING_MIP_LEVELS);
        });

        setupTexture(getMainTexture(), width, height, allowsLinear, false);
        setupTexture(getAltTexture(), width, height, allowsLinear, true);
    }

    @Redirect(method = "destroy", at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/opengl/GlStateManager;_deleteTexture(I)V"))
    private void redirectResize(int texture) {
//        glFinish();
        //TODO: block the gpu fully before deleting and resizing the textures
        vgMainTexture = null;
        vgAltTexture = null;
    }

    public VRef<VGImage> getMain() {
        return vgMainTexture.addRef();
    }

    public VRef<VGImage> getAlt() {
        return vgAltTexture.addRef();
    }
}
