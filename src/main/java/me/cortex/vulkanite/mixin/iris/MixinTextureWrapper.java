package me.cortex.vulkanite.mixin.iris;

import me.cortex.vulkanite.compat.IRenderTargetVkGetter;
import me.cortex.vulkanite.compat.IVGImage;
import me.cortex.vulkanite.lib.base.VRef;
import me.cortex.vulkanite.lib.memory.VGImage;
import net.irisshaders.aperture.pack.AperturePipeline;
import net.minecraft.client.Minecraft;
import net.minecraft.data.AtlasIds;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(AperturePipeline.TextureWrapper.class)
public class MixinTextureWrapper implements IRenderTargetVkGetter {
    @Override
    public VRef<VGImage> getMain() {
        return ((IVGImage) Minecraft.getInstance().getAtlasManager().getAtlasOrThrow(AtlasIds.BLOCKS)).getVGImage();
    }
}
